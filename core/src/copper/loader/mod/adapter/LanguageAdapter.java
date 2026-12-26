package copper.loader.mod.adapter;

import copper.loader.mod.*;

/**
 * Instantiates or resolves mod entrypoints and main classes from custom string declarations,
 * enabling support for alternative JVM languages (such as Kotlin, Scala, or Groovy).
 *
 * <p>A language library mod registers adapters in its {@code copper.mod.json}:</p>
 * <pre>{@code
 * "languageAdapters": {
 *   "kotlin": "example.kotlin.KotlinAdapter"
 * }
 * }</pre>
 *
 * <p>Implementations must provide a public zero-argument constructor and load target classes
 * through {@code mod.container.loadOwnClass(className)} to preserve Copper's container isolation.</p>
 */
public interface LanguageAdapter {
    /** Reserved name for the built-in Java language adapter. */
    String DEFAULT = "default";

    /**
     * Returns the built-in default Java language adapter.
     */
    static LanguageAdapter getDefault() {
        return DefaultLanguageAdapter.INSTANCE;
    }

    /**
     * Resolves an object assignable to {@code type} from {@code value} inside {@code mod}'s container.
     *
     * @param mod   the mod declaring the target
     * @param value the raw string declaration (e.g. class name or custom notation)
     * @param type  the required target type
     * @param <T>   the target type parameter
     * @return the resolved non-null instance
     * @throws LanguageAdapterException if loading, instantiation, or type checking fails
     */
    <T> T create(Mod mod, String value, Class<T> type) throws LanguageAdapterException;
}
