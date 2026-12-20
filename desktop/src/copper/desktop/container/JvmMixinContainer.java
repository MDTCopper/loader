package copper.desktop.container;

import copper.loader.*;
import copper.loader.container.*;
import copper.loader.util.*;
import org.objectweb.asm.*;
import java.net.*;
import java.util.*;

/**
 * A JVM container backed by a custom {@link ContainerClassLoader} with optional
 * bytecode transformation via the Mixin framework.
 *
 * <p>This is the primary container implementation for the JVM desktop platform.
 * Mixin transformation, in-memory resource URLs, and native library extraction
 * are handled here; see individual methods for specifics.</p>
 */
public class JvmMixinContainer extends MixinContainer {
    protected ContainerClassLoader loader;

    @Override
    public void init() {
        loader = new ContainerClassLoader();
        super.init();
    }

    @Override
    public Class<?> loadOwnClass(String name) {
        if (loader == null)
            return null;
        try {
            return loader.loadOwnClass(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    @Override
    public ClassLoader getClassLoader() {
        return loader;
    }

    /**
     * Custom classloader for a {@link JvmMixinContainer}.
     *
     * <p>Class loading order:
     * <ol>
     *   <li>Check already-loaded classes</li>
     *   <li>For {@code java.*}/{@code javax.*} classes: delegate to platform system classloader</li>
     *   <li>Find in this container's own resources (with mixin transformation)</li>
     *   <li>Find in accessible dependency/mixin containers</li>
     * </ol>
     */
    public class ContainerClassLoader extends ClassLoader {
        static {
            ClassLoader.registerAsParallelCapable();
        }

        private ThreadLocal<Set<String>> preloading = new ThreadLocal<>();

        public ContainerClassLoader() {
            super(JvmMixinContainer.this.id, null);
        }

        public Class<?> loadOwnClass(String name) throws ClassNotFoundException {
            return loadClass(name, false, true);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            return loadClass(name, resolve, false);
        }

        /**
         * @param name         fully qualified class name
         * @param resolve      whether to resolve the class after loading
         * @param onlyOwnClass if {@code true}, skip the dependency/mixin fallback
         */
        protected Class<?> loadClass(String name, boolean resolve, boolean onlyOwnClass) throws ClassNotFoundException {
            // Fast path: already loaded.
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c != null) {
                    if (resolve)
                        resolveClass(c);
                    return c;
                }
            }

            // java classes from the platform system classloader.
            if (name.startsWith("java.") || name.startsWith("javax.")) {
                if (onlyOwnClass)
                    throw new ClassNotFoundException(name);
                Class<?> c = null;
                try {
                    c = Object.class.getClassLoader().loadClass(name);
                } catch (Throwable ignored) {}
                if (c != null) {
                    if (resolve)
                        resolveClass(c);
                    return c;
                }
            }

            // Transform own bytecode OUTSIDE getClassLoadingLock(name) so holding the classloading lock
            // can never form an AB-BA deadlock with MixinEngine.transformerLock.
            byte[] ownCode = JvmMixinContainer.this.getOwnBytecode(name);
            if (ownCode != null) {
                preloadSupertypes(name, ownCode);
                synchronized (getClassLoadingLock(name)) {
                    Class<?> c = findLoadedClass(name);
                    if (c == null) {
                        try {
                            c = defineClass(name, ownCode, 0, ownCode.length);
                        } catch (Throwable e) {
                            throw new RuntimeException("failed to define class in container " + JvmMixinContainer.this.id + " : " + name, e);
                        }
                    }
                    if (resolve)
                        resolveClass(c);
                    return c;
                }
            }

            // Fall back to accessible classes from dependencies/mixins.
            if (!onlyOwnClass) {
                Class<?> c = getAccessibleClass(name);
                if (c != null) {
                    if (resolve)
                        resolveClass(c);
                    return c;
                }
            }

            throw new ClassNotFoundException(name);
        }

        /**
         * Pre-loads the direct superclass and interfaces outside {@link #getClassLoadingLock(String)}
         * so {@link #defineClass} hits already-loaded supertypes instead of triggering a recursive
         * {@link copper.loader.mixin.MixinEngine#transform} while holding this class's loading lock.
         */
        private void preloadSupertypes(String selfName, byte[] bytecode) {
            ClassReader reader;
            try {
                reader = new ClassReader(bytecode);
            } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) {
                return;
            }

            Set<String> active = preloading.get();
            boolean root = (active == null);
            if (root) {
                active = new HashSet<>();
                preloading.set(active);
            }
            if (!active.add(selfName))
                return;

            try {
                String superName = reader.getSuperName();
                if (superName != null && !"java/lang/Object".equals(superName)) {
                    String dotSuper = superName.replace('/', '.');
                    if (!active.contains(dotSuper)) {
                        try {
                            loadClass(dotSuper, false, false);
                        } catch (ClassNotFoundException ignored) {}
                    }
                }
                for (String iface : reader.getInterfaces()) {
                    String dotIface = iface.replace('/', '.');
                    if (!active.contains(dotIface)) {
                        try {
                            loadClass(dotIface, false, false);
                        } catch (ClassNotFoundException ignored) {}
                    }
                }
            } finally {
                active.remove(selfName);
                if (root)
                    preloading.remove();
            }
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] code = JvmMixinContainer.this.getOwnBytecode(name);
            if (code == null)
                throw new ClassNotFoundException(name);
            return defineClass(name, code, 0, code.length);
        }

        /**
         * Finds and extracts a native library from this container's resources.
         *
         * @return the absolute path to the extracted library, or {@code null}
         */
        @Override
        protected String findLibrary(String libname) {
            byte[] lib = JvmMixinContainer.this.resource.get(libname);
            // also try the platform-mapped file name (e.g. libfoo.so)
            if (lib == null)
                lib = JvmMixinContainer.this.resource.get(System.mapLibraryName(libname));
            if (lib == null)
                return null;
            return Loader.platform.extractLibrary(lib, libname);
        }

        /**
         * Creates a {@code copper-memory:} URL for an in-memory resource.
         */
        @Override
        protected URL findResource(String name) {
            byte[] resource = JvmMixinContainer.this.resource.get(name);
            if (resource == null)
                return null;
            try {
                return new URL("copper-memory", null, -1, name, new MemoryURLStreamHandler(resource));
            } catch (Throwable e) {
                return null;
            }
        }

        @Override
        protected Enumeration<URL> findResources(String name) {
            URL url = findResource(name);
            if (url == null)
                return Collections.emptyEnumeration();
            return Collections.enumeration(List.of(url));
        }
    }
}
