package copper.loader.mixin;

import org.spongepowered.asm.mixin.extensibility.*;
import org.spongepowered.asm.service.*;

/**
 * Loader-side scope contract bridging {@link IMixinScope} (identity token inside Mixin)
 * and {@link IMixinConfigSource} with bytecode/class lookup on the owning container.
 */
public interface MixinScopeProvider extends IMixinScope, IMixinConfigSource {
    /** Raw bytecode paired with the scope that owns the resolved class. */
    record ScopedBytecode(byte[] bytecode, IMixinScope scope) {}

    /** Resolves raw (untransformed) bytecode for {@code name} within this scope or its dependencies. */
    ScopedBytecode resolveBytecode(String name);

    /** Loads a class from this scope or its accessible dependencies. */
    Class<?> findClass(String name);

    /** Loads a class strictly from this scope's own resources. */
    Class<?> findOwnClass(String name);

    /** Loads a Mixin plugin/extension class from this scope's extension classloader hierarchy. */
    Class<?> findPluginClass(String name);

    @Override
    default String getId() {
        return getName();
    }

    @Override
    default String getDescription() {
        return getName();
    }
}
