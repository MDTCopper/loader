package copper.loader.container;

import copper.loader.*;
import copper.loader.container.info.*;
import copper.loader.mixin.*;
import copper.loader.util.*;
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
 * targeting itself. During {@link #init()}, both {@link ContainerClassLoader} and
 * {@link ExtensionClassLoader} are created and any mixin configs are registered with
 * the shared global {@link MixinEngine} scoped to this container. Classes inside
 * declared {@link #extensions} packages bypass Mixin transformation and are defined
 * exclusively by {@link ExtensionClassLoader}.</p>
 *
 * <p>{@link #getAccessibleClass(String)} and {@link #getAccessibleBytecode(String, boolean)}
 * extend the parent search order: mixin source containers are searched first,
 * then falls back to dependency containers.</p>
 */
public class MixinContainer extends Container {
    /** Mixin configurations targeting this container. */
    public List<MixinInfo> mixins;

    protected ContainerClassLoader loader;
    protected ExtensionClassLoader extLoader;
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
     * Creates the isolated classloaders, registers this container's mixin configs with the
     * shared global mixin engine, and delegates to the parent init.
     */
    @Override
    public void init() {
        loader = new ContainerClassLoader();
        extLoader = new ExtensionClassLoader();
        mixinScope = new ContainerScope(this);
        if (!mixins.isEmpty()) {
            List<MixinConfigEntry> entries = new ArrayList<>(mixins.size());
            for (MixinInfo info : mixins)
                entries.add(new MixinConfigEntry(ContainerScope.of(info.container), info.config));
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
    public Class<?> loadOwnExtension(String name) {
        if (extLoader == null || !isExtension(name))
            return null;
        try {
            return extLoader.loadOwnExtension(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    @Override
    public ClassLoader getClassLoader() {
        return loader;
    }

    /** Returns the dedicated non-mixin classloader for this container's extension packages. */
    public ClassLoader getExtensionClassLoader() {
        return extLoader;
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
     * Returns own bytecode for {@code name}. When {@code transform} is {@code false} or
     * {@code name} falls in a declared extension package, raw bytecode is returned directly
     * without consulting the transformed cache or {@link MixinEngine}.
     *
     * <p>When raw bytecode is {@code null} (no {@code .class} file in this container's resources),
     * only synthetic classes generated at runtime by Mixin ({@code ArgsClassGenerator} and
     * {@code InnerClassGenerator}, whose names always contain {@code '$'}) can be synthesized;
     * all other missing classes short-circuit immediately without acquiring the global engine lock.</p>
     */
    @Override
    public byte[] getOwnBytecode(String name, boolean transform) {
        if (!transform || isExtension(name))
            return super.getOwnBytecode(name, false);
        byte[] code = transformedBytecodes.get(name);
        if (code != null)
            return code;
        long gen = cacheGeneration.get();
        code = super.getOwnBytecode(name, false);
        if (mixinScope == null || !MixinEngine.getInstance().hasMixins(mixinScope))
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
     *   <li>For {@code java.*}/{@code javax.*} classes: delegate to platform system classloader</li>
     *   <li>For own extension packages: delegate to {@link ExtensionClassLoader}</li>
     *   <li>Find in this container's own resources (atomic per-class lock, with mixin transformation)</li>
     *   <li>Find in accessible dependency/mixin containers</li>
     * </ol>
     */
    public class ContainerClassLoader extends ClassLoader {
        static {
            ClassLoader.registerAsParallelCapable();
        }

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
            Class<?> c = null;
            // java classes from the platform system classloader.
            if (name.startsWith("java.") || name.startsWith("javax.")) {
                if (onlyOwnClass)
                    throw new ClassNotFoundException(name);
                try {
                    c = Object.class.getClassLoader().loadClass(name);
                } catch (Throwable ignored) {}
            }
            if (c == null) {
                if (MixinContainer.this.isExtension(name)) {
                    c = MixinContainer.this.loadOwnExtension(name);
                } else {
                    synchronized (getClassLoadingLock(name)) {
                        c = findLoadedClass(name);
                        if (c == null) {
                            byte[] ownCode = MixinContainer.this.getOwnBytecode(name);
                            if (ownCode != null) {
                                try {
                                    c = defineClass(name, ownCode, 0, ownCode.length);
                                } catch (Throwable e) {
                                    throw new RuntimeException("failed to define class in container " + MixinContainer.this.id + " : " + name, e);
                                }
                            }
                        }
                    }
                }
            }
            if (c == null && !onlyOwnClass)
                c = getAccessibleClass(name);
            if (c == null)
                throw new ClassNotFoundException(name);
            if (resolve)
                resolveClass(c);
            return c;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (MixinContainer.this.isExtension(name)) {
                Class<?> c = MixinContainer.this.loadOwnExtension(name);
                if (c == null)
                    throw new ClassNotFoundException(name);
                return c;
            }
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
     * Dedicated non-mixin classloader for a container's declared {@link #extensions} packages.
     *
     * <p>Loading order:
     * <ol>
     *   <li>Already-loaded classes in this loader</li>
     *   <li>Parent classloader ({@link MixinEngine}'s loader: JDK, loader, Mixin, ASM)</li>
     *   <li>This container's own extension packages (raw bytecode, never transformed)</li>
     *   <li>Exported/imported extension packages of direct dependencies</li>
     * </ol>
     * Non-extension classes of any container are never accessible from this loader.</p>
     */
    public class ExtensionClassLoader extends ClassLoader {
        static {
            ClassLoader.registerAsParallelCapable();
        }

        public ExtensionClassLoader() {
            super(MixinContainer.this.id + "-ext", MixinEngine.class.getClassLoader());
        }

        public Class<?> loadOwnExtension(String name) throws ClassNotFoundException {
            if (!MixinContainer.this.isExtension(name))
                throw new ClassNotFoundException(name);
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    byte[] code = MixinContainer.this.getOwnBytecode(name, false);
                    if (code == null)
                        throw new ClassNotFoundException(name);
                    try {
                        c = defineClass(name, code, 0, code.length);
                    } catch (Throwable e) {
                        throw new RuntimeException("failed to define extension class in container " + MixinContainer.this.id + " : " + name, e);
                    }
                }
                return c;
            }
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                ClassLoader parent = getParent();
                if (parent != null) {
                    try {
                        c = parent.loadClass(name);
                    } catch (ClassNotFoundException ignored) {}
                }
            }
            if (c == null && MixinContainer.this.isExtension(name)) {
                try {
                    c = loadOwnExtension(name);
                } catch (ClassNotFoundException ignored) {}
            }
            if (c == null)
                c = MixinContainer.this.getAccessibleExtension(name);
            if (c == null)
                throw new ClassNotFoundException(name);
            if (resolve)
                resolveClass(c);
            return c;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            return loadOwnExtension(name);
        }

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
        public Class<?> findPluginClass(String name) {
            if (container instanceof MixinContainer mc) {
                for (MixinInfo info : mc.mixins) {
                    Class<?> c = info.container.loadOwnExtension(name);
                    if (c != null)
                        return c;
                }
                for (MixinInfo info : mc.mixins) {
                    Class<?> c = info.container.getAccessibleExtension(name);
                    if (c != null)
                        return c;
                }
            }
            Class<?> c = container.loadOwnExtension(name);
            return c != null ? c : container.getAccessibleExtension(name);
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
