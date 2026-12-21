package copper.loader.mixin;

import copper.loader.*;
import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.container.resource.*;
import copper.loader.func.*;
import copper.loader.mod.*;
import copper.loader.util.*;
import org.spongepowered.asm.service.*;
import java.io.*;
import java.lang.instrument.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Bridge to the SpongePowered Mixin hot swap agent, managing per-container
 * redefine/remixin policies and mod debug attachment on the shared global engine.
 */
public class MixinAgent {
    private static class AgentPolicy {
        MixinContainer container;
        boolean allowRedefine;
        boolean allowRemixin;

        AgentPolicy(MixinContainer container, boolean allowRedefine, boolean allowRemixin) {
            this.container = container;
            this.allowRedefine = allowRedefine;
            this.allowRemixin = allowRemixin;
        }
    }

    private static Map<ClassLoader, AgentPolicy> policies = new ConcurrentHashMap<>();
    private static boolean setup = false;
    private static Instrumentation instrumentation;
    private static Mod debugMod;

    private MixinAgent() {}

    /** Stores the JVM {@link Instrumentation} handle supplied by the host agent entry point. */
    public static void init(Instrumentation instrumentation) {
        MixinAgent.instrumentation = instrumentation;
    }

    /**
     * Puts the classpath of a debugged mod in front of its jar and asks Mixin for hot swap.
     *
     * <p>Runs before the game starts: the injected classes must win before the mod is loaded,
     * and the mixin transformer decides whether it gets a hot swap agent while it is created,
     * which only reads the option from the system properties.</p>
     */
    public static void attachDebug(Mod mod, File classpath) {
        if (instrumentation == null) {
            Log.warn("the launcher agent is not running, ignoring mod debug request");
            return;
        }
        try {
            Resource res = classpath.isDirectory() ? new FolderResource(classpath) : new JarResource(classpath);
            mod.container.resource.resources.add(0, res);
        } catch (Throwable e) {
            throw new RuntimeException("failed to inject classpath into the mod to debug", e);
        }

        System.setProperty("mixin.hotSwap", "true");
        debugMod = mod;
    }

    /**
     * Hands the instrumentation to the mixin agent for every container that can be redefined.
     *
     * <p>Runs after {@code Loader.launch()}: containers register with the mixin engine there, and
     * there is nothing to set up on a container before that.</p>
     */
    public static void launchDebug() {
        if (instrumentation == null || debugMod == null)
            return;
        Mod mod = debugMod;
        debugMod = null;

        MixinEngine engine = MixinEngine.getInstance();
        Set<String> processed = new HashSet<>();
        processed.add(mod.id);
        register(instrumentation, mod.container, true, true);
        for (var mixin : mod.mixins) {
            if (!processed.add(mixin.id))
                continue;
            MixinContainer target = findContainer(mixin.id);
            if (target != null)
                register(instrumentation, target, false, true);
        }

        if (!processed.contains("mindustry") && engine.isRegistered(Loader.game.container.getMixinScope()))
            register(instrumentation, Loader.game.container, false, false);
        Loader.mods.eachMod(m -> {
            if (processed.contains(m.id))
                return;
            if (engine.isRegistered(m.container.getMixinScope()))
                register(instrumentation, m.container, false, false);
        });

        instrumentation.addTransformer(new RedefineFilter());
    }

    /** Releases stored instrumentation and pending debug state. */
    public static void dispose() {
        instrumentation = null;
        debugMod = null;
    }

    /** Returns whether a mod debug session is armed and ready for {@link #launchDebug()}. */
    public static boolean isAttached() {
        return instrumentation != null && debugMod != null;
    }

    private static MixinContainer findContainer(String id) {
        if ("mindustry".equals(id))
            return Loader.game.container;
        Mod mod = Loader.mods.getModById(id);
        return mod != null ? mod.container : null;
    }

    /**
     * Registers hot swap policy for a container and installs the shared mixin agent wrapper once.
     *
     * @param instrumentation JVM instrumentation handle
     * @param container       the container whose classloader should be governed by this policy
     * @param allowRedefine   whether the agent may transform a redefined class of this container;
     *                        {@code false} re-reads the class and applies this container's mixins instead
     * @param allowRemixin    whether a reloaded mixin may be re-applied, dropping this container's
     *                        cached transformed bytecode
     */
    public static void register(Instrumentation instrumentation, MixinContainer container, boolean allowRedefine, boolean allowRemixin) {
        ClassLoader cl = container.getClassLoader();
        if (!MixinEngine.getInstance().isRegistered(container.getMixinScope()) || cl == null)
            return;
        policies.put(cl, new AgentPolicy(container, allowRedefine, allowRemixin));
        try {
            setup(instrumentation, target -> new ClassFileTransformer() {
                @Override
                public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined, ProtectionDomain protectionDomain, byte[] classfileBuffer) throws IllegalClassFormatException {
                    if (loader == null || className == null)
                        return classfileBuffer;
                    if (org.spongepowered.tools.agent.MixinAgent.isReApplying())
                        return classfileBuffer;
                    AgentPolicy policy = policies.get(loader);
                    if (policy != null) {
                        if (!policy.allowRedefine)
                            return policy.container.getOwnBytecode(className.replace('/', '.'));
                        IMixinScope prev = MixinScope.push(policy.container.getMixinScope());
                        try {
                            return target.transform(loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                        } finally {
                            MixinScope.pop(prev);
                        }
                    } else if (loader == getStubLoader()) {
                        String dotName = className.replace('/', '.');
                        List<AgentPolicy> matched = new ArrayList<>();
                        for (AgentPolicy p : policies.values()) {
                            for (MixinInfo info : p.container.mixins) {
                                if (info.container.hasOwnClass(dotName)) {
                                    matched.add(p);
                                    break;
                                }
                            }
                        }
                        if (matched.isEmpty())
                            return getStubClassBytecode(classBeingRedefined);
                        byte[] result = null;
                        boolean failed = false;
                        for (AgentPolicy p : matched) {
                            if (!p.allowRemixin)
                                continue;
                            p.container.clearTransformedBytecodes();
                            IMixinScope prev = MixinScope.push(p.container.getMixinScope());
                            try {
                                byte[] res = target.transform(loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                                if (res == org.spongepowered.tools.agent.MixinAgent.ERROR_BYTECODE
                                        || Arrays.equals(res, org.spongepowered.tools.agent.MixinAgent.ERROR_BYTECODE)) {
                                    failed = true;
                                } else if (res != null) {
                                    result = res;
                                }
                            } finally {
                                MixinScope.pop(prev);
                            }
                        }
                        if (failed)
                            return org.spongepowered.tools.agent.MixinAgent.ERROR_BYTECODE;
                        return result != null ? result : getStubClassBytecode(classBeingRedefined);
                    } else {
                        return classfileBuffer;
                    }
                }
            });
        } catch (Throwable e) {
            throw new RuntimeException("failed to setup agent for mixin engine: " + container.id, e);
        }
    }

    /**
     * Registers the framework's hot swap agent on the JVM instrumentation, once per engine.
     *
     * <p>Must run after the engine bootstrapped: the framework creates its agent instance while it
     * builds the mixin transformer, so an earlier call would leave that instance to register its
     * transformer directly, bypassing the wrapper. A second call would register the wrapper twice and
     * re-apply mixins to every class the JVM redefines.</p>
     */
    static synchronized void setup(Instrumentation instrumentation, Func<ClassFileTransformer, ClassFileTransformer> wrapper) {
        if (setup || !MixinEngine.started)
            return;
        var wrapped = new MixinInstrumentation(instrumentation, wrapper);
        org.spongepowered.tools.agent.MixinAgent.init(wrapped);
        setup = true;
    }

    /** Bytecode of the stub the framework defines for a mixin class; {@code null} when the class is not a mixin. */
    public static byte[] getStubClassBytecode(Class<?> clazz) {
        return org.spongepowered.tools.agent.MixinAgent.getStubClassBytecode(clazz);
    }

    /** The loader the framework defines its stub mixin classes in. */
    public static ClassLoader getStubLoader() {
        return org.spongepowered.tools.agent.MixinAgent.getClassLoader();
    }

    /**
     * Serves bytecode for a redefined class that no container wrapper covers: a class of a container
     * without mixin engine registration is re-read from the container, a loader class from disk, so a class
     * recompiled while debugging replaces what the JVM holds. Containers registered with the mixin engine
     * keep the bytecode their wrapper produced.
     */
    private static class RedefineFilter implements ClassFileTransformer {
        @Override
        public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined, ProtectionDomain protectionDomain, byte[] classfileBuffer) {
            if (className == null)
                return classfileBuffer;
            MixinContainer container = null;
            if (loader == Loader.game.container.getClassLoader()) {
                container = Loader.game.container;
            } else {
                var mod = Loader.mods.getModByClassLoader(loader);
                if (mod != null)
                    container = mod.container;
            }

            if (container != null) {
                return MixinEngine.getInstance().isRegistered(container.getMixinScope()) ? classfileBuffer :
                        container.getOwnBytecode(className.replace('/', '.'));
            }

            if (loader != Loader.class.getClassLoader())
                return classfileBuffer;
            // classes the JVM generates itself, such as proxies, have no class file to re-read
            InputStream stream = Loader.class.getClassLoader().getResourceAsStream(className + ".class");
            return stream == null ? classfileBuffer : Streams.readAllBytes(stream);
        }
    }
}
