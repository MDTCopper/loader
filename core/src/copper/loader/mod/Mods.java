package copper.loader.mod;

import copper.loader.*;
import copper.loader.container.info.*;
import copper.loader.func.*;
import copper.loader.util.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Manages mod discovery, topological ordering, dependency resolution,
 * and the mod lifecycle (read → init → bootstrap → load).
 *
 * <p>Mods are scanned from two directories (Copper-native and standard Mindustry)
 * and sorted so that dependencies load before dependents. The Copper core mod is
 * always placed first.</p>
 */
public class Mods {
    private Map<String, Mod> mods;
    private List<Mod> orderedMods;
    private Map<String, Mod> pathMap;
    private Map<ClassLoader, Mod> clMap;
    private Map<String, LanguageAdapter> languageAdapters;
    private EntrypointManager entrypointManager;
    private State state;

    public Mods() {
        mods = new HashMap<>();
        orderedMods = new ArrayList<>();
        pathMap = new HashMap<>();
        clMap = new HashMap<>();
        languageAdapters = new LinkedHashMap<>();
        languageAdapters.put(EntrypointDescriptor.DEFAULT_ADAPTER, LanguageAdapter.getDefault());
        entrypointManager = new EntrypointManager(this::getLanguageAdapter);
        state = State.None;
    }

    /**
     * Package-private helper for unit tests to register synthetic mods in load order.
     */
    void registerForTest(Mod mod) {
        mods.put(mod.id, mod);
        orderedMods.add(mod);
    }

    /**
     * Looks up a registered {@link LanguageAdapter} by name (e.g. {@code "default"}, {@code "kotlin"}).
     */
    public LanguageAdapter getLanguageAdapter(String name) {
        if (name == null || name.isEmpty())
            return LanguageAdapter.getDefault();
        return languageAdapters.get(name);
    }

    /**
     * Returns an unmodifiable view of all registered language adapters.
     */
    public Map<String, LanguageAdapter> getLanguageAdapters() {
        return Collections.unmodifiableMap(languageAdapters);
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
     * Returns whether any loaded mod declares an entrypoint under {@code key},
     * without loading or instantiating any entrypoint classes.
     */
    public boolean hasEntrypoints(String key) {
        return entrypointManager.hasEntrypoints(orderedMods, key);
    }

    /**
     * Returns all entrypoint containers declared under {@code key} in mod load order.
     * Entrypoint instances are created lazily on {@link EntrypointContainer#getEntrypoint()}.
     */
    public <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
        return entrypointManager.getEntrypointContainers(orderedMods, key, type);
    }

    /**
     * Returns all instantiated entrypoints declared under {@code key} in mod load order.
     */
    public <T> List<T> getEntrypoints(String key, Class<T> type) {
        return entrypointManager.getEntrypoints(orderedMods, key, type);
    }

    /**
     * Invokes {@code invoker} for every entrypoint declared under {@code key} in mod load order.
     */
    public <T> void invokeEntrypoints(String key, Class<T> type, Cons<T> invoker) {
        entrypointManager.invokeEntrypoints(orderedMods, key, type, invoker);
    }

    /**
     * Instantiates and registers all {@link LanguageAdapter}s declared by loaded mods.
     */
    void initLanguageAdapters() {
        Map<String, String> ownerMap = new HashMap<>();
        ownerMap.put(EntrypointDescriptor.DEFAULT_ADAPTER, "loader");

        for (Mod mod : orderedMods) {
            if (mod.languageAdapters == null || mod.languageAdapters.isEmpty())
                continue;
            for (var entry : mod.languageAdapters.entrySet()) {
                String name = entry.getKey();
                String className = entry.getValue();
                if (languageAdapters.containsKey(name)) {
                    throw new RuntimeException("duplicate language adapter '" + name
                            + "' declared by mod " + mod.id + " (already provided by " + ownerMap.get(name) + ")");
                }
                try {
                    Class<?> clazz = mod.container.loadOwnClass(className);
                    if (clazz == null)
                        throw new RuntimeException("language adapter class not found: " + className);
                    if (!LanguageAdapter.class.isAssignableFrom(clazz)) {
                        throw new RuntimeException("language adapter class " + className
                                + " does not implement " + LanguageAdapter.class.getName());
                    }
                    Constructor<?> ctor = clazz.getDeclaredConstructor();
                    if (!Modifier.isPublic(ctor.getModifiers()) || !Modifier.isPublic(clazz.getModifiers()))
                        ctor.setAccessible(true);
                    LanguageAdapter adapter = (LanguageAdapter) ctor.newInstance();
                    languageAdapters.put(name, adapter);
                    ownerMap.put(name, mod.id);
                } catch (Throwable e) {
                    throw new RuntimeException("failed to initialize language adapter '" + name
                            + "' from mod " + mod.id, e);
                }
            }
        }
    }

    /**
     * Scans a folder for mod files and reads their metadata.
     *
     * @param folder      the folder to scan
     * @param constructor factory that creates a {@link Mod} from a {@link File}
     */
    private void readMod(File folder, Func<File, Mod> constructor) {
        File[] files = folder.listFiles();
        if (files != null) {
            for (File file : files) {
                String fileName = file.getName();
                if (!fileName.endsWith(".jar") && !fileName.endsWith(".zip"))
                    continue;
                try {
                    Mod m = constructor.get(file);
                    if (mods.containsKey(m.id))
                        throw new RuntimeException("found duplicated mod: " + m.id);
                    // In vanilla mode only the hidden copper mods and vanilla Mindustry mods are loaded.
                    if (Loader.vars.vanillaMode) {
                        if (!(m instanceof MindustryMod) && !m.hidden && !m.id.equals("copper:core"))
                            continue;
                    }
                    // Skip non-java mods
                    if (m.main.isEmpty())
                        continue;
                    mods.put(m.id, m);
                    pathMap.put(file.getAbsolutePath(), m);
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
            if (m instanceof MindustryMod)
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
            if (m instanceof MindustryMod)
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
            if (m instanceof MindustryMod)
                continue;
            inDegCnt.put(m, m.mixins.size());
            for (var mixin : m.mixins) {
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
     * Wires up container dependencies: every mod gets the Copper core mod,
     * the game, and the loader as dependencies.
     */
    private void resolveMod() {
        DependencyInfo coreInfo = new DependencyInfo(mods.get("copper:core").container);
        DependencyInfo gameInfo = new DependencyInfo(Loader.game.container);
        DependencyInfo loaderInfo = new DependencyInfo(Loader.container);
        eachMod(m -> {
            if (!m.id.equals("copper:core"))
                m.container.dependencies.add(coreInfo);
            m.container.dependencies.add(gameInfo);
            m.container.dependencies.add(loaderInfo);
        });
        eachMod(Mod::resolve);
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
        readMod(Loader.vars.copperModFolder, Mod::new);
        readMod(Loader.vars.gameModFolder, MindustryMod::new);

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
     * Calls {@link Mod#init()} on every mod in load order, builds the classloader map,
     * and initializes all declared {@link LanguageAdapter}s.
     */
    public void init() {
        if (state != State.Read)
            return;
        eachMod(Mod::init);
        eachMod(m -> clMap.put(m.container.getClassLoader(), m));
        initLanguageAdapters();
        state = State.Initialised;
    }

    /**
     * Calls {@link Mod#bootstrap()} on every mod in load order.
     */
    public void bootstrap() {
        if (state != State.Initialised)
            return;
        eachMod(Mod::bootstrap);
        state = State.Bootstrapped;
    }

    /**
     * Calls {@link Mod#load()} on every mod in load order.
     */
    public void load() {
        if (state != State.Bootstrapped)
            return;
        eachMod(Mod::load);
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
