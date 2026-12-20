package copper.loader.version;

/**
 * Utility methods for constructing {@link IVersionFilter} instances.
 */
public class VersionFilters {
    /**
     * Parses a mod or loader version filter expression, preferring {@link SemanticVersionFilter}
     * and falling back to {@link StringVersionFilter} if the expression is not a valid semver filter.
     */
    public static IVersionFilter parseMod(String expr) {
        try {
            return new SemanticVersionFilter(expr);
        } catch (Throwable e) {
            return new StringVersionFilter(expr);
        }
    }

    /**
     * Parses a Mindustry game version filter expression using {@link GameVersionFilter},
     * falling back to {@link StringVersionFilter} if parsing fails.
     */
    public static IVersionFilter parseGame(String expr) {
        try {
            return new GameVersionFilter(expr);
        } catch (Throwable e) {
            return new StringVersionFilter(expr);
        }
    }
}
