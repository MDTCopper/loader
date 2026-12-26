package copper.loader.mixin;

import copper.loader.util.*;
import org.spongepowered.asm.launch.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.*;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.util.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Global singleton mixin engine wrapping the SpongePowered Mixin framework.
 *
 * <p>A single engine instance serves all {@link IMixinScope}s, isolating mixin configs,
 * coprocessors, and {@link ClassInfo} caches by scope while sharing parsed metadata
 * for common dependencies.</p>
 */
public class MixinEngine {
    static Map<String, Object> properties = new ConcurrentHashMap<>();
    static IMixinTransformer transformer;
    static IConsumer<MixinEnvironment.Phase> phaseConsumer;
    static final Object transformerLock = new Object();
    static Set<IMixinScope> registeredScopes = ConcurrentHashMap.newKeySet();
    static Set<IMixinScope> targetScopes = ConcurrentHashMap.newKeySet();
    static volatile boolean started = false;

    private static Set<String> pendingFlags = ConcurrentHashMap.newKeySet();
    private static MixinEngine instance = new MixinEngine();

    private MixinEngine() {}

    public static MixinEngine getInstance() {
        return instance;
    }

    /** Returns whether the global mixin engine has completed bootstrap. */
    public static boolean isStarted() {
        return started;
    }

    /** Returns whether {@code scope} participates in the mixin engine (as a target or mixin source). */
    public boolean isRegistered(IMixinScope scope) {
        return scope != null && registeredScopes.contains(scope);
    }

    /** Returns whether {@code scope} has at least one mixin configuration targeting it. */
    public boolean hasMixins(IMixinScope scope) {
        return scope != null && targetScopes.contains(scope);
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
            MixinEnvironment.getCurrentEnvironment().registerTokenProviderClass(MixinTokenProvider.class.getName());
            for (String flag : pendingFlags)
                applyFlag(flag);
            pendingFlags.clear();
            started = true;
        }
    }

    public void registerScope(IMixinScope targetScope, Collection<MixinConfigEntry> mixinConfigs) {
        synchronized (transformerLock) {
            ensureBootstrapped();
            registeredScopes.add(targetScope);
            if (mixinConfigs == null || mixinConfigs.isEmpty())
                return;
            targetScopes.add(targetScope);
            IMixinScope prev = MixinScope.push(targetScope);
            try {
                for (MixinConfigEntry entry : mixinConfigs) {
                    if (entry.source != null)
                        registeredScopes.add(entry.source);
                    Mixins.addConfiguration(entry, targetScope);
                }
            } finally {
                MixinScope.pop(prev);
            }
        }
    }

    public byte[] transform(IMixinScope scope, String name, byte[] code) {
        if (transformer == null) {
            Log.warn("mixin:" + (scope != null ? scope.getName() : "unknown"),
                    "try to transform class when transformer is not available: " + name);
            return null;
        }
        synchronized (transformerLock) {
            IMixinScope prev = MixinScope.push(scope);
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
            for (IMixinScope scope : targetScopes) {
                Log.info("mixin", "Auditing mixins for container: " + scope.getName());
                IMixinScope prev = MixinScope.push(scope);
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
