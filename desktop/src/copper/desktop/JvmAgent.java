package copper.desktop;

import copper.loader.*;
import copper.loader.container.*;
import copper.loader.mixin.*;
import copper.loader.mod.*;
import copper.loader.util.*;
import java.io.*;
import java.lang.instrument.*;
import java.security.*;
import java.util.*;

public class JvmAgent {
    private static Instrumentation instrumentation;
    private static Mod debugMod;

    public static void agentmain(String arg, Instrumentation instrumentation) {
        JvmAgent.instrumentation = instrumentation;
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
            mod.container.resource.resources.add(0, JvmPlatform.openResource(classpath));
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

        Set<String> processed = new HashSet<>();
        processed.add(mod.id);
        MixinAgent.register(instrumentation, mod.container, true, true);
        for (var mixin : mod.mixins) {
            if (!processed.add(mixin.id))
                continue;
            MixinAgent.register(instrumentation, JvmLauncher.findContainer(mixin.id), false, true);
        }

        if (!processed.contains("mindustry") && Loader.game.container.hasMixinEngine())
            MixinAgent.register(instrumentation, Loader.game.container, false, false);
        Loader.mods.eachMod(m -> {
            if (processed.contains(m.id))
                return;
            if (m.container.hasMixinEngine())
                MixinAgent.register(instrumentation, m.container, false, false);
        });

        instrumentation.addTransformer(new RedefineFilter());
    }

    public static void dispose() {
        instrumentation = null;
        debugMod = null;
    }

    public static boolean isAttached() {
        return instrumentation != null && debugMod != null;
    }

    /**
     * Serves bytecode for a redefined class that no container wrapper covers: a class of a container
     * without mixin engine attachment is re-read from the container, a loader class from disk, so a class
     * recompiled while debugging replaces what the JVM holds. Containers attached to the mixin engine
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
                return container.hasMixinEngine() ? classfileBuffer :
                        container.getOwnBytecode(className.replace('/', '.'));
            }

            if (loader != JvmLauncher.class.getClassLoader())
                return classfileBuffer;
            // classes the JVM generates itself, such as proxies, have no class file to re-read
            InputStream stream = JvmLauncher.class.getClassLoader().getResourceAsStream(className + ".class");
            return stream == null ? classfileBuffer : Streams.readAllBytes(stream);
        }
    }
}
