package copper.loader.version;

/**
 * Utility methods for constructing {@link IVersionFilter} instances.
 */
public class VersionFilters {
    /**
     * Parses a version filter expression, preferring {@link SemanticVersionFilter}
     * and falling back to {@link StringVersionFilter} if the expression is not a valid semver filter.
     */
    public static IVersionFilter parse(String expr) {
        try {
            return new SemanticVersionFilter(expr);
        } catch (Throwable e) {
            return new StringVersionFilter(expr);
        }
    }
}
