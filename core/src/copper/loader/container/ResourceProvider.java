package copper.loader.container;

import copper.loader.container.resource.*;
import java.util.*;

/**
 * Chains multiple {@link IResource} providers, returning data from the first one that succeeds.
 */
public class ResourceProvider {
    /** Ordered list of resource backends. */
    public List<IResource> resources;

    public ResourceProvider() {
        resources = new ArrayList<>();
    }

    /**
     * Reads a file from this provider's resource chain.
     *
     * @param path the resource path (backslashes normalized to forward slashes,
     *             leading slash stripped)
     * @return the raw bytes, or {@code null} if not found
     */
    public byte[] get(String path) {
        path = normalize(path);
        for (IResource resource : resources) {
            try {
                byte[] data = resource.read(path);
                if (data != null)
                    return data;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /**
     * Checks whether a file exists in this provider's resource chain without reading its contents.
     */
    public boolean has(String path) {
        path = normalize(path);
        for (IResource resource : resources) {
            try {
                if (resource.exists(path))
                    return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static String normalize(String path) {
        path = path.replace('\\', '/');
        return path.startsWith("/") ? path.substring(1) : path;
    }
}
