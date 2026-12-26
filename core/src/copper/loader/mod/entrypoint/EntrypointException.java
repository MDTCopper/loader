package copper.loader.mod.entrypoint;

/**
 * Thrown when loading, instantiating, or invoking a mod entrypoint fails.
 */
public class EntrypointException extends RuntimeException {
    private final String key;
    private final String providerId;

    public EntrypointException(String key, String providerId, String message) {
        super("Entrypoint '" + key + "' from mod '" + providerId + "': " + message);
        this.key = key;
        this.providerId = providerId;
    }

    public EntrypointException(String key, String providerId, String message, Throwable cause) {
        super("Entrypoint '" + key + "' from mod '" + providerId + "': " + message, cause);
        this.key = key;
        this.providerId = providerId;
    }

    /** Returns the entrypoint key that failed. */
    public String getKey() {
        return key;
    }

    /** Returns the id of the mod that declared the failing entrypoint, or {@code null} if unknown. */
    public String getProviderId() {
        return providerId;
    }
}
