package copper.loader.mod.meta;

import copper.loader.mod.*;
import copper.loader.util.*;

/**
 * Registry and dispatcher for {@link IMetaReader} implementations.
 *
 * <p>Selects the reader matching the {@code "version"} field of a parsed
 * {@code copper.mod.json} / {@code copper.mod.hjson} document and populates
 * the target {@link Mod}.</p>
 */
public class MetaReaders {
    /** Registered meta readers, indexed by version number minus 1. */
    private static IMetaReader[] readers = new IMetaReader[] {new MetaReaderV1()};

    /**
     * Reads mod metadata from the root JSON object into {@code mod}.
     *
     * @param mod  the mod to populate
     * @param root the root JSON object containing {@code "version"} and {@code "meta"}
     */
    public static void read(Mod mod, Jval root) {
        int ver = root.getInt("version", 0);
        if (ver <= 0 || ver > readers.length)
            throw new RuntimeException("meta version is not supported: " + ver);
        readers[ver - 1].read(mod, root.get("meta"));
    }
}
