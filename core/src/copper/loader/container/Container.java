package copper.loader.container;

import copper.loader.container.info.*;
import java.util.*;

/**
 * A pluggable classpath container providing class loading, resource access,
 * and dependency traversal between containers.
 *
 * <p>Each container owns a set of {@link copper.loader.container.info.DependencyInfo dependencies}
 * (other containers it can search for classes), a {@link ResourceProvider}, and a
 * {@link ClassFilter} controlling export visibility.</p>
 */
public abstract class Container {
    /**
     * Pairs resolved class bytecode with the container that defines it.
     */
    public static final class OwnedBytecode {
        public final Container owner;
        public final byte[] bytecode;

        public OwnedBytecode(Container owner, byte[] bytecode) {
            this.owner = owner;
            this.bytecode = bytecode;
        }
    }

    /** Container identifier (e.g. mod id). */
    public String id;
    /** Dependencies of this container. */
    public List<DependencyInfo> dependencies;
    /** Resource provider for reading files. */
    public ResourceProvider resource;
    /** Filter controlling public visibility of this container's own classes. */
    public ClassFilter export;

    public Container() {
        id = "unnamed";
        dependencies = new ArrayList<>();
        resource = new ResourceProvider();
        export = new ClassFilter();
    }

    /** Called after all runtime required info is resolved. */
    public void init() {}

    /**
     * Finds bytecode accessible from this container by searching dependency containers.
     *
     * @param name fully qualified class name (dots or slashes)
     * @return the bytecode, or {@code null} if not found
     */
    public byte[] getAccessibleBytecode(String name) {
        OwnedBytecode res = getAccessibleBytecodeWithOwner(name);
        return res != null ? res.bytecode : null;
    }

    /**
     * Finds bytecode accessible from this container along with its defining container,
     * without triggering nested mixin transformation.
     */
    /**
     * Resolves bytecode within this container scope, returning both the bytecode and its defining container,
     * without triggering nested mixin transformations.
     */
    public OwnedBytecode resolveScopedBytecode(String name) {
        if (name.startsWith("/"))
            name = name.substring(1);
        name = name.replace('/', '.');

        byte[] own = getOwnBytecodeRaw(name);
        if (own != null)
            return new OwnedBytecode(this, own);
        return getAccessibleBytecodeWithOwner(name);
    }

    public OwnedBytecode getAccessibleBytecodeWithOwner(String name) {
        for (DependencyInfo info : dependencies) {
            byte[] code = info.extraImport.check(name)
                    ? info.container.getOwnBytecodeRaw(name)
                    : info.container.getPublicOwnBytecodeRaw(name);
            if (code != null)
                return new OwnedBytecode(info.container, code);
        }
        return null;
    }

    /**
     * Reads raw bytecode from this container's own resources.
     *
     * @param name fully qualified class name (dots or slashes)
     * @return the bytecode, or {@code null} if not found
     */
    public byte[] getOwnBytecode(String name) {
        return resource.get(name.replace('.', '/') + ".class");
    }

    /**
     * Reads already-transformed or raw bytecode from this container without triggering transformation.
     */
    public byte[] getOwnBytecodeRaw(String name) {
        return getOwnBytecode(name);
    }

    /**
     * Reads bytecode from this container's own resources, but only if the class passes the export filter.
     */
    public byte[] getPublicOwnBytecode(String name) {
        if (export.check(name))
            return getOwnBytecode(name);
        return null;
    }

    /**
     * Reads already-transformed or raw bytecode without triggering transformation,
     * if the class passes the export filter.
     */
    public byte[] getPublicOwnBytecodeRaw(String name) {
        if (export.check(name))
            return getOwnBytecodeRaw(name);
        return null;
    }

    /**
     * Finds a class accessible from this container by searching dependency containers.
     *
     * @param name fully qualified class name
     * @return the class, or {@code null} if not found
     */
    public Class<?> getAccessibleClass(String name) {
        Class<?> c = null;
        for (DependencyInfo info : dependencies) {
            if (info.extraImport.check(name))
                c = info.container.loadOwnClass(name);
            else
                c = info.container.loadPublicOwnClass(name);
            if (c != null)
                break;
        }
        return c;
    }

    /**
     * Loads a class from this container's own resources.
     *
     * @param name fully qualified class name
     * @return the class, or {@code null} if not found
     */
    public abstract Class<?> loadOwnClass(String name);

    /**
     * Loads a class from this container's own resources, but only if it passes the export filter.
     */
    public Class<?> loadPublicOwnClass(String name) {
        if (export.check(name))
            return loadOwnClass(name);
        return null;
    }

    /**
     * Returns the raw classloader for this container.
     */
    public abstract ClassLoader getClassLoader();

    /**
     * Returns a classloader that only exposes publicly-exported classes.
     */
    public ClassLoader getPublicClassLoader() {
        return new ClassLoader() {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                Class<?> c = loadPublicOwnClass(name);
                if (c == null)
                    throw new ClassNotFoundException(name);
                return c;
            }
        };
    }
}
