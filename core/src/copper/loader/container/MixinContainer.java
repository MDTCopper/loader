package copper.loader.container;

import copper.loader.*;
import copper.loader.container.info.*;
import copper.loader.mixin.*;
import copper.loader.util.*;
import org.objectweb.asm.*;
import org.spongepowered.asm.service.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * A {@link Container} backed by an isolated {@link ContainerClassLoader} and extended
 * with mixin-based bytecode transformation.
 *
 * <p>In addition to the dependency traversal and resource access inherited from
 * {@link Container}, a {@code MixinContainer} holds {@link MixinInfo mixin configs}
 * targeting itself. During {@link #init()}, the classloader is created and any mixin
 * configs are registered with the shared global {@link MixinEngine} scoped to this
 * container. When {@link #getOwnBytecode(String)} is called, raw bytecode is
 * transparently transformed through the mixin pipeline and cached.</p>
 *
 * <p>{@link #getAccessibleClass(String)} and {@link #getAccessibleBytecode(String, boolean)}
 * extend the parent search order: mixin source containers are searched first,
 * then falls back to dependency containers.</p>
 */
public class MixinContainer extends Container {
    /** Mixin configurations targeting this container. */
    public List<MixinInfo> mixins;

    protected ContainerClassLoader loader;
    protected IMixinScope mixinScope;
    /** Must stay concurrent: the redefine path clears it while class loading reads it on other threads. */
    protected Map<String, byte[]> transformedBytecodes;
    private final Object cacheLock = new Object();
    private AtomicLong cacheGeneration = new AtomicLong();

    public MixinContainer() {
        mixins = new ArrayList<>();
        transformedBytecodes = new ConcurrentHashMap<>();
    }

    /**
     * Creates the isolated classloader, registers this container's mixin configs with the
     * shared global mixin engine, and delegates to the parent init.
     */
    @Override
    public void init() {
        loader = new ContainerClassLoader();
        mixinScope = new ContainerScope(this);
        if (!mixins.isEmpty()) {
            List<MixinEngine.ConfigEntry> entries = new ArrayList<>(mixins.size());
            for (MixinInfo info : mixins)
                entries.add(new MixinEngine.ConfigEntry(ContainerScope.of(info.container), info.config));
            MixinEngine.getInstance().registerScope(mixinScope, entries);
        }
        super.init();
    }

    /** Returns the {@link IMixinScope} wrapper created for this container during {@link #init()}. */
    public IMixinScope getMixinScope() {
        return mixinScope;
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
     * Searches mixin source containers first, then falls back to dependency containers.
     */
    @Override
    public Class<?> getAccessibleClass(String name) {
        Class<?> c = null;
        // Search mixin source containers first.
        for (MixinInfo info : mixins) {
            c = info.container.loadPublicOwnClass(name);
            if (c != null)
                break;
        }
        // Fall back to dependency containers.
        if (c == null)
            c = super.getAccessibleClass(name);
        return c;
    }

    /**
     * Searches mixin source containers first, then falls back to dependency containers.
     */
    @Override
    public AccessibleBytecode getAccessibleBytecode(String name, boolean transform) {
        for (MixinInfo info : mixins) {
            byte[] code = info.container.getPublicOwnBytecode(name, transform);
            if (code != null)
                return new AccessibleBytecode(info.container, code);
        }
        return super.getAccessibleBytecode(name, transform);
    }

    /**
     * Returns own bytecode for {@code name}. Already-transformed bytecode is returned from
     * cache when available; if {@code transform} is {@code true} and this container is registered
     * with {@link MixinEngine}, raw bytecode is passed through the shared mixin pipeline and cached.
     *
     * <p>When raw bytecode is {@code null} (no {@code .class} file in this container's resources),
     * only synthetic classes generated at runtime by Mixin ({@code ArgsClassGenerator} and
     * {@code InnerClassGenerator}, whose names always contain {@code '$'}) can be synthesized;
     * all other missing classes short-circuit immediately without acquiring the global engine lock.</p>
     */
    @Override
    public byte[] getOwnBytecode(String name, boolean transform) {
        byte[] code = transformedBytecodes.get(name);
        if (code != null)
            return code;
        long gen = cacheGeneration.get();
        code = super.getOwnBytecode(name, false);
        if (!transform || mixinScope == null || !MixinEngine.getInstance().hasMixins(mixinScope))
            return code;
        // Normal classes and normal inner classes have non-null raw bytecode and always proceed to MixinEngine.
        // Only Mixin-synthesized classes (Args$*, mixin inner/anonymous classes) can be generated from null,
        // and their names always contain '$'; skip the global engine lock for all other missing classes.
        if (code == null && name.indexOf('$') < 0)
            return null;
        byte[] transformed = MixinEngine.getInstance().transform(mixinScope, name, code);
        if (transformed == null)
            return code;
        synchronized (cacheLock) {
            if (cacheGeneration.get() != gen)
                return transformed;
            byte[] existing = transformedBytecodes.putIfAbsent(name, transformed);
            return existing != null ? existing : transformed;
        }
    }

    /** Drops cached transformed bytecode so subsequent lookups re-run the mixin pipeline. */
    public void clearTransformedBytecodes() {
        synchronized (cacheLock) {
            cacheGeneration.incrementAndGet();
            transformedBytecodes.clear();
        }
    }

    /**
     * Custom classloader for a {@link MixinContainer}.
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
            super(MixinContainer.this.id, null);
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
            byte[] ownCode = MixinContainer.this.getOwnBytecode(name);
            if (ownCode != null) {
                preloadSupertypes(name, ownCode);
                synchronized (getClassLoadingLock(name)) {
                    Class<?> c = findLoadedClass(name);
                    if (c == null) {
                        try {
                            c = defineClass(name, ownCode, 0, ownCode.length);
                        } catch (Throwable e) {
                            throw new RuntimeException("failed to define class in container " + MixinContainer.this.id + " : " + name, e);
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
         * {@link MixinEngine#transform} while holding this class's loading lock.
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
            byte[] code = MixinContainer.this.getOwnBytecode(name);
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
            byte[] lib = MixinContainer.this.resource.get(libname);
            // also try the platform-mapped file name (e.g. libfoo.so)
            if (lib == null)
                lib = MixinContainer.this.resource.get(System.mapLibraryName(libname));
            if (lib == null)
                return null;
            return Loader.platform.extractLibrary(lib, libname);
        }

        /**
         * Creates a {@code copper-memory:} URL for an in-memory resource.
         */
        @Override
        protected URL findResource(String name) {
            byte[] resource = MixinContainer.this.resource.get(name);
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

    /**
     * Private {@link IMixinScope} wrapper over a {@link Container}, keeping {@link Container}'s
     * public API free of Mixin-specific methods. Equality is defined by underlying container identity
     * so cache keys deduplicate across wrappers for the same container.
     */
    private static final class ContainerScope implements IMixinScope {
        private final Container container;

        ContainerScope(Container container) {
            this.container = container;
        }

        static IMixinScope of(Container container) {
            if (container instanceof MixinContainer mc && mc.mixinScope != null)
                return mc.mixinScope;
            return new ContainerScope(container);
        }

        @Override
        public String getName() {
            return container.id;
        }

        @Override
        public ScopedBytecode resolveBytecode(String name) {
            byte[] own = container.getOwnBytecode(name, false);
            if (own != null)
                return new ScopedBytecode(own, this);
            AccessibleBytecode resolved = container.getAccessibleBytecode(name, false);
            if (resolved == null || resolved.bytecode == null)
                return null;
            return new ScopedBytecode(resolved.bytecode, of(resolved.container));
        }

        @Override
        public Class<?> findClass(String name) {
            Class<?> clazz = container.loadOwnClass(name);
            return clazz != null ? clazz : container.getAccessibleClass(name);
        }

        @Override
        public Class<?> findOwnClass(String name) {
            return container.loadOwnClass(name);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof ContainerScope other && this.container == other.container;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(container);
        }
    }
}
