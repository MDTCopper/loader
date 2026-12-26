package copper.loader.mod.entrypoint;

import copper.loader.mod.*;
import copper.loader.mod.adapter.*;

/**
 * Holds an entrypoint definition together with the {@link Mod} that declared it.
 *
 * <p>The underlying entrypoint instance is created lazily on the first call to
 * {@link #getEntrypoint()} and cached thereafter.</p>
 *
 * @param <T> the expected entrypoint type
 */
public interface EntrypointContainer<T> {
    /**
     * Returns the entrypoint instance, instantiating and caching it on first access.
     *
     * @throws EntrypointException if loading, instantiation, or type checking fails
     */
    T getEntrypoint();

    /**
     * Returns the mod that declared this entrypoint.
     */
    Mod getProvider();

    /**
     * Returns the raw definition string from {@code copper.mod.json}
     * (e.g. {@code "author.mod.Compat"} or {@code "author.mod.Compat::INSTANCE"}).
     */
    String getDefinition();

    /**
     * Returns the language adapter name used to instantiate this entrypoint
     * (defaults to {@code "default"}).
     */
    default String getAdapter() {
        return LanguageAdapter.DEFAULT;
    }
}
