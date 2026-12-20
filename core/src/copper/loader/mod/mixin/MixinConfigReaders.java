package copper.loader.mod.mixin;

import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.util.*;
import copper.loader.version.*;

/**
 * Registry and dispatcher for {@link IMixinConfigReader} implementations.
 *
 * <p>Selects the reader matching the {@code "version"} field of a parsed
 * Copper mixin config JSON document and produces a {@link MixinInfo}.</p>
 */
public class MixinConfigReaders {
    /** Registered mixin config readers, indexed by version number minus 1. */
    private static IMixinConfigReader[] readers = new IMixinConfigReader[] {new MixinConfigReaderV1()};

    /**
     * Reads a mixin config from the root JSON object.
     *
     * @param container the container that owns the mixin config
     * @param version   the target version to filter mixin entries against
     * @param root      the root JSON object containing {@code "version"} and {@code "config"}
     * @return the processed {@link MixinInfo}
     */
    public static MixinInfo read(Container container, Version version, Jval root) {
        int ver = root.getInt("version", 0);
        if (ver <= 0 || ver > readers.length)
            throw new RuntimeException("mixin config version is not supported: " + ver);
        return readers[ver - 1].read(container, version, root.get("config"));
    }
}
