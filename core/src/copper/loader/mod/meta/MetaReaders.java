package copper.loader.mod.meta;

import copper.loader.mod.*;
import copper.loader.util.*;

/**
 * Registry and dispatcher for {@link MetaReader} implementations,
 * plus shared mod metadata validation helpers.
 *
 * <p>Selects the reader matching the {@code "version"} field of a parsed
 * {@code copper.mod.json} / {@code copper.mod.hjson} document and populates
 * the target {@link Mod} and its transient {@link ModLoadMeta}.</p>
 */
public class MetaReaders {
    /** Registered meta readers, indexed by version number minus 1. */
    private static final MetaReader[] readers = new MetaReader[] {new MetaReaderV1()};

    /**
     * Validates that {@code id} is a legal Copper mod id ({@code author:modname}),
     * with exactly one colon, non-empty segments, no spaces/dots/hyphens/commas,
     * and not reserved by {@code mindustry} or {@code loader}.
     */
    public static boolean isValidModId(String id) {
        if (id == null || id.isEmpty())
            return false;
        String[] parts = id.split(":", -1);
        if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty())
            return false;
        if (id.contains(" ") || id.contains(".") || id.contains("-") || id.contains(","))
            return false;
        if (id.startsWith("mindustry:") || id.equals("mindustry") || id.startsWith("loader:") || id.equals("loader"))
            return false;
        return true;
    }

    /**
     * Reads mod metadata from the root JSON object into {@code mod} and {@code loadMeta}.
     *
     * @param mod      the mod to populate
     * @param loadMeta transient loading-phase cache for rules, conflicts, mixins, and adapters
     * @param root     the root JSON object containing {@code "version"} and {@code "meta"}
     */
    public static void read(Mod mod, ModLoadMeta loadMeta, Jval root) {
        int ver = root.getInt("version", 0);
        if (ver <= 0 || ver > readers.length)
            throw new RuntimeException("meta version is not supported: " + ver);
        readers[ver - 1].read(mod, loadMeta, root.get("meta"));
    }
}
