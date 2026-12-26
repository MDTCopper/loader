package copper.loader.mod;

import copper.loader.*;
import copper.loader.mod.adapter.*;
import java.io.*;

/**
 * Stateless factory and per-mod lifecycle driver for a specific {@link Mod.Type}.
 *
 * <p>Provides the shared template skeleton for container creation and initialization,
 * while subclasses override metadata parsing, bootstrapping, and main-class loading
 * without coupling {@link Mod} to I/O or reflection.</p>
 */
abstract class ModHandler {
    final Mod.Type type;

    ModHandler(Mod.Type type) {
        this.type = type;
    }

    /**
     * Creates a {@link Mod} from {@code baseFile}, constructs its container, parses its metadata,
     * and binds the container id.
     */
    final Mod read(File baseFile, ModLoadMeta loadMeta) {
        Mod mod = new Mod(type);
        try {
            mod.file = baseFile;
            mod.container = Loader.platform.createModContainer(baseFile);
            readMeta(mod, loadMeta);
            mod.container.id = mod.id;
            return mod;
        } catch (Throwable e) {
            throw new RuntimeException("failed to read mod: " + baseFile.getName(), e);
        }
    }

    /** Parses the mod's metadata file into {@code mod} and {@code loadMeta}. */
    protected abstract void readMeta(Mod mod, ModLoadMeta loadMeta);

    /** Initializes the mod's container (classloader and mixin scope). */
    void init(Mod mod) {
        try {
            mod.container.init();
        } catch (Exception e) {
            throw new RuntimeException("failed to init mod: " + mod.id, e);
        }
    }

    /** Runs pre-launch static bootstrap hooks if applicable for this mod type. */
    void bootstrap(Mod mod) {}

    /** Instantiates the mod's main class if managed by Copper. */
    void load(Mod mod, LanguageAdapters adapters) {}
}
