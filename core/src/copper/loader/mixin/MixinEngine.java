package copper.loader.mixin;

import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.util.*;
import org.spongepowered.asm.launch.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.*;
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
public class MixinEngine implements IMixinEngine {
    static final Map<String, String> configs = new ConcurrentHashMap<>();
    static final Map<String, Object> properties = new ConcurrentHashMap<>();
    static IMixinTransformer transformer;
    static IConsumer<MixinEnvironment.Phase> phaseConsumer;
    static final Object transformerLock = new Object();

    private static final ThreadLocal<Container> activeScope = new ThreadLocal<>();
    private static final Set<MixinContainer> registeredContainers = ConcurrentHashMap.newKeySet();
    private static final Set<String> pendingFlags = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger configCounter = new AtomicInteger();

    private static final MixinEngine instance = new MixinEngine();
    private static volatile boolean started = false;

    private MixinEngine() {}

    public static MixinEngine getInstance() {
        return instance;
    }

    public static Container getActiveScope() {
        return activeScope.get();
    }

    public static Container pushActiveScope(Container scope) {
        Container prev = activeScope.get();
        activeScope.set(scope);
        return prev;
    }

    public static void popActiveScope(Container previous) {
        if (previous == null) {
            activeScope.remove();
        } else {
            activeScope.set(previous);
        }
    }

    static Set<MixinContainer> getRegisteredContainers() {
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

    @Override
    public void registerContainer(MixinContainer container) {
        synchronized (transformerLock) {
            ensureBootstrapped();
            registeredContainers.add(container);
            for (String flag : container.getMixinFlags())
                applyFlag(flag);
            Container prev = pushActiveScope(container);
            try {
                for (MixinInfo info : container.mixins) {
                    if (info.container instanceof MixinContainer source) {
                        source.attachMixinEngine(this);
                        registeredContainers.add(source);
                    }
                    String key = configCounter.incrementAndGet() + "-"
                            + container.id.replace(':', '-') + "-"
                            + info.container.id.replace(':', '-');
                    configs.put(key, info.config);
                    Mixins.addConfiguration("copper://" + key + ".json", container);
                }
            } finally {
                popActiveScope(prev);
            }
        }
    }

    @Override
    public byte[] transform(MixinContainer container, String name, byte[] code) {
        if (transformer == null) {
            Log.warn("mixin:" + container.id, "try to transform class when transformer is not available: " + name);
            return null;
        }
        synchronized (transformerLock) {
            Container prev = pushActiveScope(container);
            try {
                byte[] transformed = transformer.transformClassBytes(name, name, code);
                if (transformed == code)
                    return null;
                return transformed;
            } finally {
                popActiveScope(prev);
            }
        }
    }

    @Override
    public void setFlag(String flag) {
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
