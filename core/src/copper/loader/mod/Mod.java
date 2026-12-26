package copper.loader.mod;

import copper.loader.*;
import copper.loader.container.*;
import copper.loader.mod.adapter.*;
import copper.loader.mod.entrypoint.*;
import copper.loader.mod.meta.*;
import copper.loader.util.*;
import copper.loader.version.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.*;
import java.util.*;

/**
 * A Copper-native mod, backed by a {@link MixinContainer} and described by a
 * {@code copper.mod.json} (or {@code .hjson}) meta file.
 *
 * <p>Holds runtime metadata and container/instance state; dependency resolution,
 * container wiring, and main-class instantiation are orchestrated by {@link Mods}.</p>
 */
public class Mod {
    /** Unique mod identifier ({@code author:name}). */
    public String id;
    /** Author name displayed in game */
    public String author;
    /** Mod name displayed in game */
    public String name;
    /** Mod description displayed in game */
    public String description;
    /** Whether this mod is hidden (server/client-side only, no new content). Passed through to the game's mod meta. */
    public boolean hidden;
    /** The mod's semantic version. */
    public Version version;
    /** Fully qualified main class name (or custom adapter declaration). */
    public String main;
    /** Language adapter name used to instantiate {@link #main} (defaults to {@code "default"}). */
    public String mainAdapter;
    /** URL to the mod's repository or homepage. */
    public String repo;
    /** Additional ModMeta fields (e.g. subtitle), stored as a plain JSON string. */
    public String extraMeta;
    /** Namespaced custom metadata ({@code author:modname → arbitrary JSON value}). */
    public Map<String, Jval> custom;
    /** Declared entrypoints ({@code entrypointKey → list of adapter-paired definitions}). */
    public Map<String, List<EntrypointDescriptor>> entrypoints;
    /** Declared dependency descriptors. */
    public List<RelationDescriptor> dependencies;

    /** The mod file on disk (jar or directory). */
    public File file;
    /** The class/resource container for this mod. */
    public MixinContainer container;
    /** The instantiated main class instance (set during {@link Mods#load()}). */
    public Object instance;

    /**
     * Creates a mod by reading its jar/directory and parsing its meta file.
     *
     * @param baseFile the mod file (jar/zip or directory)
     * @param loadMeta transient loading-phase cache populated during meta parsing
     */
    Mod(File baseFile, ModLoadMeta loadMeta) {
        id = author = name = description = main = repo = "";
        mainAdapter = LanguageAdapter.DEFAULT;
        extraMeta = "{}";
        hidden = false;
        custom = new LinkedHashMap<>();
        entrypoints = new LinkedHashMap<>();
        dependencies = new ArrayList<>();
        try {
            file = baseFile;
            container = Loader.platform.createModContainer(file);
            loadMeta(loadMeta);
            container.id = id;
        } catch (Throwable e) {
            throw new RuntimeException("failed to read mod: " + baseFile.getName(), e);
        }
    }

    /**
     * Returns whether this mod declares custom metadata under the given mod id namespace
     * (e.g. {@code "author:modname"}).
     */
    public boolean hasCustom(String namespace) {
        return custom.containsKey(namespace);
    }

    /**
     * Returns the custom metadata value under the given mod id namespace, or {@code null} if absent.
     */
    public Jval getCustom(String namespace) {
        return custom.get(namespace);
    }

    /**
     * Returns an unmodifiable view of all namespaced custom metadata entries.
     */
    public Map<String, Jval> getCustomValues() {
        return Collections.unmodifiableMap(custom);
    }

    /**
     * Loads and parses the mod's meta file ({@code copper.mod.json} or {@code copper.mod.hjson}).
     *
     * <p>The meta file must have a {@code "version"} field and a {@code "meta"} object.
     * The version number selects the appropriate {@link MetaReader}.</p>
     */
    protected void loadMeta(ModLoadMeta loadMeta) {
        try {
            byte[] metaContent = container.resource.get("copper.mod.json");
            if (metaContent == null)
                metaContent = container.resource.get("copper.mod.hjson");
            if (metaContent == null)
                throw new RuntimeException("failed to find mod meta file in mod jar");
            String metaJson = new String(metaContent, StandardCharsets.UTF_8);
            Jval meta = Jval.read(metaJson);

            MetaReaders.read(this, loadMeta, meta);
        } catch (Throwable e) {
            throw new RuntimeException("failed to load mod meta: " + file.getName(), e);
        }
    }

    /**
     * Initializes the mod container (classloader, mixin engine).
     */
    void init() {
        try {
            container.init();
        } catch (Exception e) {
            throw new RuntimeException("failed to init mod: " + id, e);
        }
    }

    /**
     * Invokes the mod main class's static {@code bootstrap()} method, if present.
     */
    void bootstrap() {
        try {
            int sep = this.main.indexOf("::");
            String className = sep < 0 ? this.main : this.main.substring(0, sep);
            Class<?> mainClass = container.loadPublicOwnClass(className);
            if (mainClass == null) {
                if (LanguageAdapter.DEFAULT.equals(mainAdapter))
                    throw new RuntimeException("main class is not found: " + className);
                return;
            }
            Method init = mainClass.getMethod("bootstrap");
            int modifiers = init.getModifiers();
            if (Modifier.isStatic(modifiers) && Modifier.isPublic(modifiers))
                init.invoke(null);
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable e) {
            throw new RuntimeException("failed to bootstrap mod: " + id, e);
        }
    }
}
