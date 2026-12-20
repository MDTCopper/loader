package copper.loader.mixin;

import copper.loader.container.*;

/**
 * The shared global mixin engine interface.
 *
 * <p>Provides container-scoped bytecode transformation via a single SpongePowered Mixin
 * framework instance shared across all {@link MixinContainer}s.</p>
 */
public interface IMixinEngine {
    /**
     * Registers a {@link MixinContainer} and all of its mixin configs with the global engine.
     * Bootstraps the engine lazily on first registration.
     */
    void registerContainer(MixinContainer container);

    /**
     * Transforms a class bytecode through all mixins targeting {@code container}.
     *
     * @param container the target container scope
     * @param name      the fully qualified class name
     * @param code      the original bytecode, or {@code null} for generated classes
     * @return the transformed bytecode, or {@code null} if no transformation was applied
     */
    byte[] transform(MixinContainer container, String name, byte[] code);

    /**
     * Sets a global Mixin environment option flag (e.g. {@code "EXPORT_FILTER"}).
     * All available flags can be found in {@link org.spongepowered.asm.mixin.MixinEnvironment.Option}.
     */
    void setFlag(String flag);
}
