package copper.loader.mod.adapter;

/**
 * Thrown by a {@link LanguageAdapter} when resolving or instantiating a mod main class or entrypoint fails.
 */
public class LanguageAdapterException extends RuntimeException {
    public LanguageAdapterException(String message) {
        super(message);
    }

    public LanguageAdapterException(String message, Throwable cause) {
        super(message, cause);
    }
}
