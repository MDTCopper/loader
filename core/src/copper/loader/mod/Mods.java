package copper.loader.mod;

import copper.loader.*;
import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.func.*;
import copper.loader.mod.adapter.*;
import copper.loader.mod.entrypoint.*;
import copper.loader.mod.meta.*;
import copper.loader.mod.mixin.*;
import copper.loader.util.*;
import copper.loader.version.*;
import java.io.*;
import java.nio.charset.*;
import java.util.*;

/**
 * Manages mod discovery, topological ordering, dependency resolution,
 * and the mod lifecycle (read → init → bootstrap → load).
 *
 * <p>Mods are scanned from two directories (Copper-native and standard Mindustry)
 * and sorted so that dependencies load before dependents. The Copper core mod is
 * always placed first. Language adapters and entrypoints are exposed directly via
 * {@link #adapters} and {@link #entrypoints}.</p>
 */
public class Mods {
    private static final EnumMap<Mod.Type, ModHandler> HANDLERS = new EnumMap<>(Mod.Type.class);

    static {
        HANDLERS.put(Mod.Type.COPPER, CopperModHandler.INSTANCE);
        HANDLERS.put(Mod.Type.MINDUSTRY, MindustryModHandler.INSTANCE);
    }

    private static ModHandler handlerOf(Mod mod) {
        return HANDLERS.get(mod.type);
    }

    /** Registered language adapters available to loaded mods. */
    public final LanguageAdapters adapters;
    /** Entrypoint lookup, lazy instantiation, and invocation manager. */
    public final Entrypoints entrypoints;

    private final Map<String, Mod> mods;
    private final List<Mod> orderedMods;
    private final Map<String, Mod> pathMap;
    private final Map<ClassLoader, Mod> clMap;
    private Map<Mod, ModLoadMeta> loadMetas;
    private State state;

    public Mods() {
        mods = new HashMap<>();
        orderedMods = new ArrayList<>();
        pathMap = new HashMap<>();
        clMap = new HashMap<>();
        loadMetas = new HashMap<>();
        adapters = new LanguageAdapters();
        entrypoints = new Entrypoints(Collections.unmodifiableList(orderedMods), adapters);
        state = State.None;
    }

    /**
     * Looks up a mod by its string id (e.g., {@code "copper:core"}).
     */
    public Mod getModById(String id) {
        return mods.get(id);
    }

    /**
     * Looks up a mod by its file path on disk.
     */
    public Mod getModByFile(File file) {
        return pathMap.get(file.getAbsolutePath());
    }

    /**
     * Looks up a mod by its classloader.
     */
    public Mod getModByClassLoader(ClassLoader cl) {
        return clMap.get(cl);
    }

    /**
     * Iterates over all mods in load order.
     */
    public void eachMod(Cons<Mod> cons) {
        for (Mod m : orderedMods)
            cons.get(m);
    }

    /**
     * Returns the mod list in load order.
     */
    public List<Mod> getMods() {
        return orderedMods;
    }

    /**
     * Scans a folder for mod files and reads their metadata.
     *
     * @param folder  the folder to scan
     * @param handler the {@link ModHandler} for the mod format in {@code folder}
     */
    private void readMod(File folder, ModHandler handler) {
        File[] files = folder.listFiles();
        if (files != null) {
            for (File file : files) {
                String fileName = file.getName();
                if (!fileName.endsWith(".jar") && !fileName.endsWith(".zip"))
                    continue;
                try {
                    ModLoadMeta loadMeta = new ModLoadMeta();
                    Mod m = handler.read(file, loadMeta);
                    if (mods.containsKey(m.id))
                        throw new RuntimeException("found duplicated mod: " + m.id);
                    // In vanilla mode only the hidden copper mods and vanilla Mindustry mods are loaded.
                    if (Loader.vars.vanillaMode) {
                        if (!m.isVanilla() && !m.hidden && !m.id.equals("copper:core"))
                            continue;
                    }
                    // Skip non-java mods
                    if (m.main.isEmpty())
                        continue;
                    mods.put(m.id, m);
                    pathMap.put(file.getAbsolutePath(), m);
                    if (!m.isVanilla())
                        loadMetas.put(m, loadMeta);
                } catch (Throwable e) {
                    Log.error("failed to read mod: " + file.getAbsolutePath());
                    Log.error(e);
                }
            }
        }
    }

    /**
     * Topologically sorts mods by their dependency and mixin dependency graphs,
     * reporting cycles as errors.
     */
    private void sortMod() {
        orderedMods.clear();

        var mods = this.mods.values().toArray(Mod[]::new);
        for (Mod m : mods)
            if (m.isVanilla())
                orderedMods.add(m);
        int mdtModCnt = orderedMods.size();

        Map<Mod, Integer> inDegCnt = new HashMap<>();
        Map<Mod, List<Mod>> outDeg = new HashMap<>();
        Cons2<List<Mod>, String> sort = (list, type) -> {
            int base = list.size();
            int lastSorted = 0, sorted = 0;
            while (true) {
                for (var entry : inDegCnt.entrySet()) {
                    if (entry.getValue() == 0) {
                        list.add(entry.getKey());
                        sorted ++;
                        entry.setValue(-1);
                    }
                }
                if (lastSorted == sorted)
                    break;
                for (int i = lastSorted; i < sorted; i++) {
                    var l = outDeg.get(list.get(base + i));
                    if (l != null) {
                        for (Mod j : l)
                            inDegCnt.computeIfPresent(j, (k, v) -> v - 1);
                    }
                }
                lastSorted = sorted;
            }
            if (lastSorted != inDegCnt.size()) {
                StringBuilder msg = new StringBuilder("one or more rings were found in " + type + ", related mods:");
                for (var entry : inDegCnt.entrySet())
                    if (entry.getValue() > 0)
                        msg.append(" ").append(entry.getKey().id);
                throw new RuntimeException(msg.toString());
            }
        };

        for (Mod m : mods) {
            if (m.isVanilla())
                continue;
            inDegCnt.put(m, m.dependencies.size());
            for (var info : m.dependencies) {
                if (!info.id.equals("mindustry") && !info.id.equals("loader") && !info.id.startsWith("mindustry:")) {
                    Mod dep = this.mods.get(info.id);
                    if (dep == null)
                        throw new RuntimeException("missing dependency " + info.id + " for mod " + m.id);
                    outDeg.computeIfAbsent(dep, k -> new ArrayList<>()).add(m);
                } else {
                    inDegCnt.computeIfPresent(m, (k, v) -> v - 1);
                }
            }
        }
        sort.get(orderedMods, "mod dependency path");

        // The core mod must load first so it can register all Copper mods into Mindustry.
        Structs.swap(orderedMods, mdtModCnt, orderedMods.indexOf(this.mods.get("copper:core")));

        inDegCnt.clear();
        outDeg.clear();
        for (Mod m : mods) {
            if (m.isVanilla())
                continue;
            List<MixinDescriptor> mixins = loadMetas.get(m).mixins;
            inDegCnt.put(m, mixins.size());
            for (var mixin : mixins) {
                if (!mixin.id.equals("mindustry") && !mixin.id.equals("loader") && !mixin.id.startsWith("mindustry:")) {
                    Mod target = this.mods.get(mixin.id);
                    if (target != null)
                        outDeg.computeIfAbsent(target, k -> new ArrayList<>()).add(m);
                    else
                        inDegCnt.computeIfPresent(m, (k, v) -> v - 1);
                } else {
                    inDegCnt.computeIfPresent(m, (k, v) -> v - 1);
                }
            }
        }
        sort.get(new ArrayList<>(), "mod mixin path");
    }

    /**
     * Wires up container dependencies, conflicts, export/import rules, extensions, and mixin configs.
     * Every mod receives the Copper core mod, the game, and the loader as base dependencies.
     */
    private void resolveMod() {
        DependencyInfo coreInfo = new DependencyInfo(mods.get("copper:core").container);
        DependencyInfo gameInfo = new DependencyInfo(Loader.game.container);
        DependencyInfo loaderInfo = new DependencyInfo(Loader.container);
        Map<String, DependencyInfo> mdtDepCache = new HashMap<>();

        for (Mod m : orderedMods) {
            if (!m.id.equals("copper:core"))
                m.container.dependencies.add(coreInfo);
            m.container.dependencies.add(gameInfo);
            m.container.dependencies.add(loaderInfo);
        }

        for (Mod m : orderedMods) {
            if (m.isVanilla()) {
                resolveMindustryMod(m, mdtDepCache);
            } else {
                resolveCopperMod(m, loadMetas.get(m));
            }
        }
    }

    /**
     * Makes every other Mindustry mod visible to {@code mod}, replicating
     * {@code mindustry.mod.ModClassLoader}.
     */
    private void resolveMindustryMod(Mod mod, Map<String, DependencyInfo> cache) {
        for (Mod other : orderedMods) {
            if (!other.isVanilla() || other == mod)
                continue;
            DependencyInfo info = cache.computeIfAbsent(other.id, k -> {
                DependencyInfo dep = new DependencyInfo(other.container);
                dep.extraImport.addRule("include *");
                return dep;
            });
            mod.container.dependencies.add(info);
        }
    }

    /**
     * Validates dependencies and conflicts, wires export/import rules and extensions,
     * and attaches resolved mixin configs for a Copper-native mod.
     */
    private void resolveCopperMod(Mod mod, ModLoadMeta loadMeta) {
        for (String rule : loadMeta.exportRules)
            mod.container.export.addRule(rule);
        for (String pkg : loadMeta.extensions)
            mod.container.addExtension(pkg);

        for (RelationDescriptor dep : mod.dependencies) {
            if (dep.id.equals("mindustry")) {
                if (!dep.version.check(Loader.game.version))
                    throw new RuntimeException("game version is rejected by " + mod.id + " : " + Loader.game.version.toString());
            } else if (dep.id.equals("loader")) {
                if (!dep.version.check(Loader.version))
                    throw new RuntimeException("loader version is rejected by " + mod.id + " : " + Loader.version.toString());
            } else {
                Mod o = mods.get(dep.id);
                if (o == null)
                    throw new RuntimeException("failed to find dependency for " + mod.id + " : " + dep.id);
                if (!dep.version.check(o.version))
                    throw new RuntimeException("dependency is not supported by " + mod.id + " : " + o.id + " " + o.version.toString());
                // The core mod is added separately in resolveMod.
                if (!o.id.equals("copper:core")) {
                    DependencyInfo info = new DependencyInfo(o.container);
                    List<String> rules = loadMeta.importRules.get(o.id);
                    if (rules != null) {
                        for (String rule : rules)
                            info.extraImport.addRule(rule);
                    }
                    mod.container.dependencies.add(info);
                }
            }
        }

        // Auto-wire exported class visibility for optional entrypoint providers whose key
        // starts with an installed mod's id ("author:mod" or "author:mod:subkey").
        for (String key : mod.entrypoints.keySet()) {
            String ownerId = extractNamespaceModId(key);
            if (ownerId == null || ownerId.equals(mod.id) || ownerId.equals("copper:core"))
                continue;
            Mod owner = mods.get(ownerId);
            if (owner != null && owner.container != null && !hasContainerDependency(mod.container, owner.container))
                mod.container.dependencies.add(new DependencyInfo(owner.container));
        }

        for (RelationDescriptor con : loadMeta.conflicts) {
            if (con.id.equals("mindustry")) {
                if (con.version.check(Loader.game.version))
                    throw new RuntimeException("game version is rejected by " + mod.id + " : " + Loader.game.version.toString());
            } else if (con.id.equals("loader")) {
                if (con.version.check(Loader.version))
                    throw new RuntimeException("loader version is rejected by " + mod.id + " : " + Loader.version.toString());
            } else {
                Mod o = mods.get(con.id);
                if (o == null)
                    continue;
                if (con.version.check(o.version))
                    throw new RuntimeException("mod is conflict with " + mod.id + " : " + o.id + " " + o.version.toString());
            }
        }

        for (var mixin : loadMeta.mixins) {
            MixinContainer target = null;
            Version version = null;
            if (mixin.id.equals("mindustry")) {
                target = Loader.game.container;
                version = Loader.game.version;
            } else {
                Mod targetMod = mods.get(mixin.id);
                if (targetMod != null) {
                    target = targetMod.container;
                    version = targetMod.version;
                }
            }
            if (target == null) {
                Log.warn("Failed to find mixin target for " + mod.id + " : " + mixin.id);
                continue;
            }

            byte[] txtBytes = mod.container.resource.get("assets/copper/" + mixin.configPath);
            if (txtBytes == null)
                throw new RuntimeException("failed to find mixin config in copper assets of mod " + mod.id + " : " + mixin.configPath);
            try {
                Jval config = Jval.read(new String(txtBytes, StandardCharsets.UTF_8));
                MixinInfo info = MixinConfigReaders.read(mod.container, version, config);
                target.mixins.add(info);
            } catch (Throwable e) {
                throw new RuntimeException("failed to read mixin config in mod " + mod.id + " : " + mixin.configPath, e);
            }
        }
    }

    private static boolean hasContainerDependency(Container container, Container target) {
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
        return MetaReaders.isValidModId(candidate) ? candidate : null;
    }

    /**
     * Discovers all mods, sorts them by dependency order, and resolves dependencies.
     */
    public void read() {
        if (state != State.None)
            return;
        if (Loader.vars.vanillaMode)
            Log.info("Running under vanilla mode.");

        Loader.platform.extractCoreMod();
        readMod(Loader.vars.copperModFolder, CopperModHandler.INSTANCE);
        readMod(Loader.vars.gameModFolder, MindustryModHandler.INSTANCE);

        Mod core = mods.get("copper:core");
        if (core == null)
            throw new RuntimeException("core mod is not found");
        core.version = Loader.version;
        // Keep the core mod loaded but hidden from the vanilla game.
        if (Loader.vars.vanillaMode)
            core.hidden = true;

        sortMod();
        resolveMod();

        Log.info("Found " + mods.size() + " mods.");
        if (Log.getLevel().ordinal() >= Log.Level.DEBUG.ordinal()) {
            Log.debug("Mods list: ");
            eachMod(mod -> Log.debug("  -> " + mod.id + " " + mod.version.toString()));
        }
        state = State.Read;
    }

    /**
     * Initializes every mod container in load order, builds the classloader map,
     * initializes all declared {@link LanguageAdapter}s, and discards transient loading metadata.
     */
    public void init() {
        if (state != State.Read)
            return;
        eachMod(m -> handlerOf(m).init(m));
        eachMod(m -> clMap.put(m.container.getClassLoader(), m));
        for (Mod mod : orderedMods) {
            ModLoadMeta meta = loadMetas.get(mod);
            if (meta == null || meta.languageAdapters.isEmpty())
                continue;
            for (var entry : meta.languageAdapters.entrySet())
                adapters.register(mod, entry.getKey(), entry.getValue());
        }
        loadMetas.clear();
        loadMetas = null;
        state = State.Initialised;
    }

    /**
     * Invokes pre-launch bootstrap hooks on every mod in load order.
     */
    public void bootstrap() {
        if (state != State.Initialised)
            return;
        eachMod(m -> handlerOf(m).bootstrap(m));
        state = State.Bootstrapped;
    }

    /**
     * Instantiates each Copper mod's main class via its configured {@link LanguageAdapter}.
     */
    public void load() {
        if (state != State.Bootstrapped)
            return;
        eachMod(m -> handlerOf(m).load(m, adapters));
        state = State.Loaded;
    }

    private enum State {
        None,
        Read,
        Initialised,
        Bootstrapped,
        Loaded
    }
}
