package copper.loader.mod;

import copper.loader.*;
import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.mod.meta.*;
import copper.loader.mod.mixin.*;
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
 * <p>Lifecycle:<br>
 * construction reads the meta file and creates the container;<br>
 * {@link #resolve()} wires dependencies, conflicts, export rules, and mixin configs
 * (called during {@link Mods#read});<br>
 * {@link #init()} initializes the container (classloader + mixin);<br>
 * {@link #bootstrap()} invokes the mod's static {@code bootstrap()} method;<br>
 * {@link #load()} instantiates the main class.</p>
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
    /** Declared language adapters ({@code adapterName → implementation class FQCN}). */
    public Map<String, String> languageAdapters;

    /** Declared dependency descriptors. */
    public List<RelationDescriptor> dependencies;
    /** Declared conflict descriptors. */
    public List<RelationDescriptor> conflicts;
    /** Mixin configuration descriptors. */
    public List<MixinDescriptor> mixins;
    /** Own-class export rules ({@code include/exclude <pattern>}). */
    public List<String> exportRules;
    /** Per-dependency import rules ({@code depId → ["include ...", ...]}). */
    public Map<String, List<String>> importRules;
    /** Extension package names loaded outside the mixin pipeline. */
    public List<String> extensions;

    /** The mod file on disk (jar or directory). */
    public File file;
    /** The class/resource container for this mod. */
    public MixinContainer container;
    /** The instantiated main class instance (set after {@link #load()}). */
    public Object instance;

    /**
     * Creates a mod by reading its jar/directory and parsing its meta file.
     *
     * @param baseFile the mod file (jar/zip or directory)
     */
    Mod(File baseFile) {
        id = author = name = description = main = repo = "";
        mainAdapter = EntrypointDescriptor.DEFAULT_ADAPTER;
        extraMeta = "{}";
        hidden = false;
        custom = new LinkedHashMap<>();
        entrypoints = new LinkedHashMap<>();
        languageAdapters = new LinkedHashMap<>();
        dependencies = new ArrayList<>();
        conflicts = new ArrayList<>();
        mixins = new ArrayList<>();
        exportRules = new ArrayList<>();
        importRules = new HashMap<>();
        extensions = new ArrayList<>();
        try {
            file = baseFile;
            container = Loader.platform.createModContainer(file);
            loadMeta();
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
    protected void loadMeta(){
        try {
            byte[] metaContent = container.resource.get("copper.mod.json");
            if (metaContent == null)
                metaContent = container.resource.get("copper.mod.hjson");
            if (metaContent == null)
                throw new RuntimeException("failed to find mod meta file in mod jar");
            String metaJson = new String(metaContent, StandardCharsets.UTF_8);
            Jval meta = Jval.read(metaJson);

            MetaReaders.read(this, meta);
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
                if (EntrypointDescriptor.DEFAULT_ADAPTER.equals(mainAdapter))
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

    /**
     * Instantiates the mod main class via its configured {@link LanguageAdapter}.
     */
    void load() {
        if (instance != null)
            return;
        try {
            String adapterName = (mainAdapter == null || mainAdapter.isEmpty())
                    ? EntrypointDescriptor.DEFAULT_ADAPTER
                    : mainAdapter;
            LanguageAdapter adapter = EntrypointDescriptor.DEFAULT_ADAPTER.equals(adapterName)
                    ? LanguageAdapter.getDefault()
                    : (Loader.mods != null ? Loader.mods.getLanguageAdapter(adapterName) : null);
            if (adapter == null)
                throw new RuntimeException("unknown language adapter for main class: " + adapterName);
            instance = adapter.create(this, this.main, Object.class);
            if (instance == null)
                throw new RuntimeException("language adapter '" + adapterName + "' returned null for main: " + this.main);
        } catch (Throwable e) {
            throw new RuntimeException("failed to load mod: " + id, e);
        }
    }

    /**
     * Validates dependencies and conflicts, wires export/import rules, and registers mixin configs.
     * The containers of core mod, game and loader are added in `Mods.resolveMod` before calling this.
     */
    void resolve() {
        for (String rule : exportRules)
            container.export.addRule(rule);
        for (String pkg : extensions)
            container.addExtension(pkg);

        for (RelationDescriptor dep : dependencies) {
            if (dep.id.equals("mindustry")) {
                if (!dep.version.check(Loader.game.version))
                    throw new RuntimeException("game version is rejected by " + id + " : " + Loader.game.version.toString());
            } else if (dep.id.equals("loader")) {
                if (!dep.version.check(Loader.version))
                    throw new RuntimeException("loader version is rejected by " + id + " : " + Loader.version.toString());
            } else {
                Mod o = Loader.mods.getModById(dep.id);
                if (o == null)
                    throw new RuntimeException("failed to find dependency for " + id + " : " + dep.id);
                if (!dep.version.check(o.version))
                    throw new RuntimeException("dependency is not supported by " + id + " : " + o.id + " " + o.version.toString());
                // The core mod is added separately in Mods.resolveMod.
                if (!o.id.equals("copper:core")) {
                    DependencyInfo info = new DependencyInfo(o.container);
                    if (importRules.containsKey(o.id)) {
                        for (String rule : importRules.get(o.id))
                            info.extraImport.addRule(rule);
                    }
                    container.dependencies.add(info);
                }
            }
        }

        // Auto-wire exported class visibility for optional entrypoint providers whose key
        // starts with an installed mod's id ("author:mod" or "author:mod:subkey").
        for (String key : entrypoints.keySet()) {
            String ownerId = extractNamespaceModId(key);
            if (ownerId == null || ownerId.equals(id) || ownerId.equals("copper:core"))
                continue;
            Mod owner = Loader.mods.getModById(ownerId);
            if (owner != null && owner.container != null && !hasContainerDependency(owner.container))
                container.dependencies.add(new DependencyInfo(owner.container));
        }

        for (RelationDescriptor con : conflicts) {
            if (con.id.equals("mindustry")) {
                if (con.version.check(Loader.game.version))
                    throw new RuntimeException("game version is rejected by " + id + " : " + Loader.game.version.toString());
            } else if (con.id.equals("loader")) {
                if (con.version.check(Loader.version))
                    throw new RuntimeException("loader version is rejected by " + id + " : " + Loader.version.toString());
            } else {
                Mod o = Loader.mods.getModById(con.id);
                if (o == null)
                    continue;
                if (con.version.check(o.version))
                    throw new RuntimeException("mod is conflict with " + id + " : " + o.id + " " + o.version.toString());
            }
        }

        for (var mixin : mixins) {
            MixinContainer target = null;
            Version version = null;
            if (mixin.id.equals("mindustry")) {
                target = Loader.game.container;
                version = Loader.game.version;
            } else {
                var mod = Loader.mods.getModById(mixin.id);
                if (mod != null) {
                    target = mod.container;
                    version = mod.version;
                }
            }
            if (target == null) {
                Log.warn("Failed to find mixin target for " + id + " : " + mixin.id);
                continue;
            }

            byte[] txtBytes = container.resource.get("assets/copper/" + mixin.configPath);
            if (txtBytes == null)
                throw new RuntimeException("failed to find mixin config in copper assets of mod " + id + " : " + mixin.configPath);
            try {
                Jval config = Jval.read(new String(txtBytes, StandardCharsets.UTF_8));
                MixinInfo info = MixinConfigReaders.read(container, version, config);
                target.mixins.add(info);
            } catch (Throwable e) {
                throw new RuntimeException("failed to read mixin config in mod " + id + " : " + mixin.configPath, e);
            }
        }
    }

    private boolean hasContainerDependency(Container target) {
        for (DependencyInfo info : container.dependencies) {
            if (info.container == target)
                return true;
        }
        return false;
    }

    private static String extractNamespaceModId(String key) {
        if (key == null)
            return null;
        String[] parts = key.split(":", -1);
        if (parts.length < 2)
            return null;
        String candidate = parts[0] + ":" + parts[1];
        return MetaReaderV1.isValidModId(candidate) ? candidate : null;
    }
}
