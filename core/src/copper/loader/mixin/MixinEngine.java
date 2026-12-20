package copper.loader.mixin;

import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.util.*;
import org.spongepowered.asm.launch.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.*;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.util.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Global singleton mixin engine wrapping the SpongePowered Mixin framework.
 *
 * <p>A single engine instance serves all {@link MixinContainer}s, isolating mixin configs,
 * coprocessors, and {@link ClassInfo} caches by container scope while sharing parsed
 * metadata for common dependencies.</p>
 */
public class MixinEngine {
    static Map<String, String> configs = new ConcurrentHashMap<>();
    static Map<String, Object> properties = new ConcurrentHashMap<>();
    static IMixinTransformer transformer;
    static IConsumer<MixinEnvironment.Phase> phaseConsumer;
    static Object transformerLock = new Object();

    private static List<MixinContainer> registeredContainers = new CopyOnWriteArrayList<>();
    private static Set<String> pendingFlags = ConcurrentHashMap.newKeySet();
    private static AtomicInteger configCounter = new AtomicInteger();

    private static MixinEngine instance = new MixinEngine();
    private static volatile boolean started = false;

    private MixinEngine() {}

    public static MixinEngine getInstance() {
        return instance;
    }

    public static Container getActiveScope() {
        return MixinScope.get() instanceof Container c ? c : null;
    }

    public static Container pushActiveScope(Container scope) {
        return MixinScope.push(scope) instanceof Container prev ? prev : null;
    }

    public static void popActiveScope(Container previous) {
        MixinScope.pop(previous);
    }

    static List<MixinContainer> getRegisteredContainers() {
        return registeredContainers;
    }

    private void ensureBootstrapped() {
        if (started)
            return;
        synchronized (transformerLock) {
            if (started)
                return;
            Constants.DEBUG_OUTPUT_DIR = new File(Constants.DEBUG_OUTPUT_PATH);
            MixinBootstrap.init();
            phaseConsumer.accept(MixinEnvironment.Phase.INIT);
            phaseConsumer.accept(MixinEnvironment.Phase.DEFAULT);
            for (String flag : pendingFlags)
                applyFlag(flag);
            pendingFlags.clear();
            started = true;
        }
    }

    public void registerContainer(MixinContainer container) {
        synchronized (transformerLock) {
            ensureBootstrapped();
            if (!registeredContainers.contains(container))
                registeredContainers.add(container);
            Container prev = pushActiveScope(container);
            try {
                for (MixinInfo info : container.mixins) {
                    if (info.container instanceof MixinContainer source) {
                        source.attachMixinEngine(this);
                        if (!registeredContainers.contains(source))
                            registeredContainers.add(source);
                    }
                    String key = configCounter.incrementAndGet() + "-"
                            + container.id.replace(':', '-') + "-"
                            + info.container.id.replace(':', '-');
                    configs.put(key, info.config);
                    try {
                        Mixins.addConfiguration("copper://" + key + ".json", container);
                    } finally {
                        configs.remove(key);
                    }
                }
            } finally {
                popActiveScope(prev);
            }
        }
    }

    public byte[] transform(MixinContainer container, String name, byte[] code) {
        return transform(container, name, code, container.getCacheGeneration());
    }

    public byte[] transform(MixinContainer container, String name, byte[] code, long expectedGen) {
        if (transformer == null) {
            Log.warn("mixin:" + container.id, "try to transform class when transformer is not available: " + name);
            return null;
        }
        synchronized (transformerLock) {
            byte[] cached = container.getCachedTransformedBytecode(name);
            if (cached != null)
                return cached;
            Container prev = pushActiveScope(container);
            try {
                byte[] transformed = transformer.transformClassBytes(name, name, code);
                if (transformed == code)
                    return null;
                return container.cacheTransformedBytecode(name, transformed, expectedGen);
            } finally {
                popActiveScope(prev);
            }
        }
    }

    public void setFlag(String flag) {
        // Validate eagerly so an invalid flag cannot abort bootstrap midway.
        MixinEnvironment.Option.valueOf(flag);
        synchronized (transformerLock) {
            if (!started) {
                pendingFlags.add(flag);
            } else {
                applyFlag(flag);
            }
        }
    }

    private static void applyFlag(String flag) {
        MixinEnvironment.Option option = MixinEnvironment.Option.valueOf(flag);
        MixinEnvironment.getCurrentEnvironment().setOption(option, true);
    }

    static boolean isStarted() {
        return started;
    }
}
