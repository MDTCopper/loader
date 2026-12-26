package copper.loader.mod;

import copper.loader.container.*;
import copper.loader.mod.adapter.*;
import copper.loader.mod.entrypoint.*;
import copper.loader.util.*;
import copper.loader.version.*;
import java.io.*;
import java.util.*;

/**
 * Pure data descriptor and runtime state for a loaded mod (either a Copper-native mod
 * or a standard Mindustry Java mod).
 *
 * <p>Mod reading, container initialization, bootstrapping, and main-class instantiation
 * are handled externally by {@link ModHandler} and orchestrated by {@link Mods}.</p>
 */
public class Mod {
    /** Distinguishes Copper-native mods from standard Mindustry mods. */
    public enum Type {
        /** A Copper-native mod described by {@code copper.mod.json} or {@code copper.mod.hjson}. */
        COPPER,
        /** A standard Mindustry Java mod described by {@code mod/plugin.json} or {@code .hjson}. */
        MINDUSTRY
    }

    /** Mod kind ({@link Type#COPPER} or {@link Type#MINDUSTRY}). */
    public final Type type;
    /** Unique mod identifier ({@code author:name} or {@code mindustry:<name>}). */
    public String id;
    /** Author name displayed in game. */
    public String author;
    /** Mod name displayed in game. */
    public String name;
    /** Mod description displayed in game. */
    public String description;
    /** Whether this mod is hidden (server/client-side only, no new content). Passed through to the game's mod meta. */
    public boolean hidden;
    /** The mod's semantic or string version. */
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
    /** The instantiated main class instance (set during {@link Mods#load()} for Copper mods). */
    public Object instance;

    Mod(Type type) {
        this.type = Objects.requireNonNull(type, "type");
        id = author = name = description = main = repo = "";
        mainAdapter = LanguageAdapter.DEFAULT;
        extraMeta = "{}";
        hidden = false;
        custom = new LinkedHashMap<>();
        entrypoints = new LinkedHashMap<>();
        dependencies = new ArrayList<>();
    }

    /**
     * Returns whether this mod is a standard Mindustry (vanilla) mod rather than a Copper-native mod.
     */
    public boolean isVanilla() {
        return type == Type.MINDUSTRY;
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
}
