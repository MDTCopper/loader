package copper.loader.container.resource;

/**
 * Wraps another {@link Resource} and prepends a fixed path prefix to every lookup.
 *
 * <p>For example, {@code new PrefixedResource(resource, "assets")} turns a read of
 * {@code "sprites/logo.png"} into {@code "assets/sprites/logo.png"}.</p>
 */
public class PrefixedResource implements Resource {
    /** The wrapped resource to read from. */
    public Resource target;
    /** The path prefix (always ends with {@code "/"}). */
    public String prefix;

    /**
     * @param target the wrapped resource
     * @param prefix the path prefix to prepend
     */
    public PrefixedResource(Resource target, String prefix) {
        if (!prefix.endsWith("/"))
            prefix += "/";
        this.target = target;
        this.prefix = prefix;
    }

    @Override
    public byte[] read(String path) {
        return target.read(this.prefix + path);
    }

    @Override
    public boolean exists(String path) {
        return target.exists(this.prefix + path);
    }
}
