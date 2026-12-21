package copper.loader.mixin;

import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.util.*;
import org.spongepowered.asm.launch.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.extensibility.*;
import org.spongepowered.asm.mixin.transformer.*;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.util.*;
import java.util.*;
import java.util.concurrent.*;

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
    static final Object transformerLock = new Object();
    static Set<MixinContainer> registeredContainers = ConcurrentHashMap.newKeySet();
    static volatile boolean started = false;

    private static Set<String> pendingFlags = ConcurrentHashMap.newKeySet();
    private static MixinEngine instance = new MixinEngine();

    private MixinEngine() {}

    public static MixinEngine getInstance() {
        return instance;
    }

    public boolean isRegistered(MixinContainer container) {
        return container != null && registeredContainers.contains(container);
    }

    private void ensureBootstrapped() {
        if (started)
            return;
        synchronized (transformerLock) {
            if (started)
                return;
            MixinBootstrap.init();
            phaseConsumer.accept(MixinEnvironment.Phase.INIT);
            phaseConsumer.accept(MixinEnvironment.Phase.DEFAULT);
            MixinEnvironment.getCurrentEnvironment().registerTokenProviderClass(CopperTokenProvider.class.getName());
            for (String flag : pendingFlags)
                applyFlag(flag);
            pendingFlags.clear();
            started = true;
        }
    }

    public void registerContainer(MixinContainer container) {
        synchronized (transformerLock) {
            ensureBootstrapped();
            registeredContainers.add(container);
            Object prev = MixinScope.push(container);
            try {
                for (MixinInfo info : container.mixins) {
                    if (info.container instanceof MixinContainer source)
                        registeredContainers.add(source);
                    String key = container.id.replace(':', '-') + "/" + info.container.id.replace(':', '-');
                    configs.put(key, info.config);
                    try {
                        final String sourceId = info.container.id;
                        IMixinConfigSource source = new IMixinConfigSource() {
                            @Override
                            public String getId() {
                                return sourceId;
                            }

                            @Override
                            public String getDescription() {
                                return sourceId;
                            }
                        };
                        Mixins.addConfiguration("copper://" + key + ".json", source, container);
                    } finally {
                        configs.remove(key);
                    }
                }
            } finally {
                MixinScope.pop(prev);
            }
        }
    }

    public byte[] transform(MixinContainer container, String name, byte[] code) {
        if (transformer == null) {
            Log.warn("mixin:" + container.id, "try to transform class when transformer is not available: " + name);
            return null;
        }
        synchronized (transformerLock) {
            Object prev = MixinScope.push(container);
            try {
                byte[] transformed = transformer.transformClassBytes(name, name, code);
                return transformed == code ? null : transformed;
            } finally {
                MixinScope.pop(prev);
            }
        }
    }

    public void audit() {
        synchronized (transformerLock) {
            ensureBootstrapped();
            for (MixinContainer container : registeredContainers) {
                if (container.mixins == null || container.mixins.isEmpty())
                    continue;
                Log.info("mixin", "Auditing mixins for container: " + container.id);
                Object prev = MixinScope.push(container);
                try {
                    MixinEnvironment.getCurrentEnvironment().audit();
                } finally {
                    MixinScope.pop(prev);
                }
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
}
