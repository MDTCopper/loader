package copper.loader.mod.meta;

import copper.loader.mod.*;
import copper.loader.util.*;

/**
 * Reads Copper mod metadata from a parsed JSON/HJSON value into a {@link Mod} object
 * and its transient loading-phase {@link ModLoadMeta}.
 */
public interface MetaReader {
    /**
     * @param mod      the mod to populate with runtime metadata
     * @param loadMeta transient loading-phase cache for rules, conflicts, mixins, and adapters
     * @param obj      the parsed {@code "meta"} JSON object
     */
    void read(Mod mod, ModLoadMeta loadMeta, Jval obj);
}
