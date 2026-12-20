package copper.loader.mixin;

import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.func.*;
import java.lang.instrument.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Bridge to the SpongePowered Mixin hot swap agent, managing per-container
 * redefine/remixin policies on the shared global engine.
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

    private MixinAgent() {}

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
        if (!container.hasMixinEngine() || cl == null)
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
                        Container prev = MixinEngine.pushActiveScope(policy.container);
                        try {
                            return target.transform(loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                        } finally {
                            MixinEngine.popActiveScope(prev);
                        }
                    } else if (loader == getStubLoader()) {
                        String dotName = className.replace('/', '.');
                        List<AgentPolicy> matched = new ArrayList<>();
                        for (AgentPolicy p : policies.values()) {
                            for (MixinInfo info : p.container.mixins) {
                                if (info.container.getOwnBytecode(dotName, false) != null) {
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
                            Container prev = MixinEngine.pushActiveScope(p.container);
                            try {
                                byte[] res = target.transform(loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                                if (res == org.spongepowered.tools.agent.MixinAgent.ERROR_BYTECODE
                                        || Arrays.equals(res, org.spongepowered.tools.agent.MixinAgent.ERROR_BYTECODE)) {
                                    failed = true;
                                } else if (res != null) {
                                    result = res;
                                }
                            } finally {
                                MixinEngine.popActiveScope(prev);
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
        if (setup || !MixinEngine.isStarted())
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
}
