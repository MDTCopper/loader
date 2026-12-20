package copper.loader.container;

import copper.loader.container.info.*;
import copper.loader.mixin.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * A {@link Container} extended with mixin-based bytecode transformation.
 *
 * <p>In addition to the dependency traversal and resource access inherited from
 * {@link Container}, a {@code MixinContainer} holds {@link copper.loader.container.info.MixinInfo mixin configs}
 * targeting itself. During {@link #init()}, those configs are registered with the
 * shared global {@link MixinEngine} scoped to this container. When {@link #getOwnBytecode(String)}
 * is called, raw bytecode is transparently transformed through the mixin pipeline
 * and cached.</p>
 *
 * <p>{@link #getAccessibleClass(String)} and {@link #getAccessibleBytecode(String, boolean)}
 * extend the parent search order: mixin source containers are searched first,
 * then falls back to dependency containers.</p>
 */
public abstract class MixinContainer extends Container {
    /** Mixin configurations targeting this container. */
    public List<MixinInfo> mixins;

    protected volatile MixinEngine mixinEngine;
    protected boolean mixinLogEnabled;
    /** Must stay concurrent: the redefine path clears it while class loading reads it on other threads. */
    protected Map<String, byte[]> transformedBytecodes;
    private Object cacheLock = new Object();
    private AtomicLong cacheGeneration = new AtomicLong();

    public MixinContainer() {
        mixins = new ArrayList<>();
        mixinEngine = null;
        mixinLogEnabled = false;
        transformedBytecodes = new ConcurrentHashMap<>();
    }

    /**
     * Registers this container's mixin configs with the shared global mixin engine, then delegates to the parent init.
     */
    @Override
    public void init() {
        if (!mixins.isEmpty()) {
            mixinEngine = MixinEngine.getInstance();
            mixinEngine.registerContainer(this);
        }
        super.init();
    }

    /**
     * Searches mixin source containers first, then falls back to dependency containers.
     */
    @Override
    public Class<?> getAccessibleClass(String name) {
        Class<?> c = null;
        // Search mixin source containers first.
        for (MixinInfo info : mixins) {
            c = info.container.loadPublicOwnClass(name);
            if (c != null)
                break;
        }
        // Fall back to dependency containers.
        if (c == null)
            c = super.getAccessibleClass(name);
        return c;
    }

    /**
     * Searches mixin source containers first, then falls back to dependency containers.
     */
    @Override
    public AccessibleBytecode getAccessibleBytecode(String name, boolean transform) {
        for (MixinInfo info : mixins) {
            byte[] code = info.container.getPublicOwnBytecode(name, transform);
            if (code != null)
                return new AccessibleBytecode(info.container, code);
        }
        return super.getAccessibleBytecode(name, transform);
    }

    /**
     * Returns own bytecode for {@code name}. Already-transformed bytecode is returned from
     * cache when available; if {@code transform} is {@code true} and this container is attached
     * to the mixin engine, raw bytecode is passed through the shared mixin pipeline and cached.
     */
    @Override
    public byte[] getOwnBytecode(String name, boolean transform) {
        byte[] code = transformedBytecodes.get(name);
        if (code != null)
            return code;
        long gen = cacheGeneration.get();
        code = super.getOwnBytecode(name, false);
        if (!transform)
            return code;
        MixinEngine engine = mixinEngine;
        if (engine != null) {
            byte[] transformed = engine.transform(this, name, code, gen);
            if (transformed != null)
                return transformed;
        }
        return code;
    }

    /** Returns cached transformed bytecode if already transformed, or {@code null}. */
    public byte[] getCachedTransformedBytecode(String name) {
        return transformedBytecodes.get(name);
    }

    /** Returns the current cache generation, incremented whenever {@link #clearTransformedBytecodes()} runs. */
    public long getCacheGeneration() {
        return cacheGeneration.get();
    }

    /** Caches transformed bytecode if the cache generation has not advanced since transformation started. */
    public byte[] cacheTransformedBytecode(String name, byte[] bytecode, long expectedGen) {
        synchronized (cacheLock) {
            if (cacheGeneration.get() != expectedGen)
                return bytecode;
            byte[] existing = transformedBytecodes.putIfAbsent(name, bytecode);
            return existing != null ? existing : bytecode;
        }
    }

    /**
     * Attaches the shared global mixin engine to this container (e.g. when this container
     * provides mixins targeting another container and needs coprocessor transforms such as
     * static accessors or synthetic inner classes).
     */
    public void attachMixinEngine(MixinEngine engine) {
        if (this.mixinEngine == null)
            this.mixinEngine = engine;
    }

    /** Returns whether this container is attached to the mixin engine. */
    public boolean hasMixinEngine() {
        return mixinEngine != null;
    }

    /** Drops cached transformed bytecode so subsequent lookups re-run the mixin pipeline. */
    public void clearTransformedBytecodes() {
        synchronized (cacheLock) {
            cacheGeneration.incrementAndGet();
            transformedBytecodes.clear();
        }
    }

    /** Returns whether mixin audit logging is enabled for this container. */
    public boolean isMixinLogEnabled() {
        return mixinLogEnabled;
    }

    /** Enables or disables mixin audit logging for this container. */
    public void setMixinLogEnabled(boolean v) {
        mixinLogEnabled = v;
    }
}
