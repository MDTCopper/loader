package copper.loader.container;

import copper.loader.container.info.*;
import copper.loader.mixin.*;
import java.util.*;
import java.util.concurrent.*;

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
 * <p>{@link #getAccessibleClass(String)} and {@link #getAccessibleBytecode(String)}
 * extend the parent search order: mixin source containers are searched first,
 * then falls back to dependency containers.</p>
 */
public abstract class MixinContainer extends Container {
    /** Mixin configurations targeting this container. */
    public List<MixinInfo> mixins;

    protected MixinEngine mixinEngine;
    protected boolean mixinLogEnabled;
    /** Must stay concurrent: the redefine path clears it while class loading reads it on other threads. */
    protected Map<String, byte[]> transformedBytecodes;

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
    public OwnedBytecode getAccessibleBytecodeWithOwner(String name) {
        for (MixinInfo info : mixins) {
            byte[] code = info.container.getPublicOwnBytecodeRaw(name);
            if (code != null)
                return new OwnedBytecode(info.container, code);
        }
        return super.getAccessibleBytecodeWithOwner(name);
    }

    @Override
    public byte[] getOwnBytecodeRaw(String name) {
        byte[] code = transformedBytecodes.get(name);
        return code != null ? code : super.getOwnBytecode(name);
    }

    /**
     * Returns mixin-transformed bytecode. Raw bytecode is fetched from the parent,
     * transformed through the shared mixin pipeline for this container scope, and cached.
     */
    @Override
    public byte[] getOwnBytecode(String name) {
        byte[] code = transformedBytecodes.get(name);
        if (code == null) {
            code = super.getOwnBytecode(name);
            // if container is ready, try transform
            // or just return raw byte code
            if (mixinEngine != null) {
                byte[] transformed = mixinEngine.transform(this, name, code);
                if (transformed != null) {
                    transformedBytecodes.put(name, transformed);
                    code = transformed;
                }
            }
        }
        return code;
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
        transformedBytecodes.clear();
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
