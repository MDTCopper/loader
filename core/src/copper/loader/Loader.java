package copper.loader;

import copper.loader.container.*;
import copper.loader.mod.*;
import copper.loader.util.*;
import copper.loader.version.*;
import java.nio.charset.*;

/**
 * Central entry point for CopperLoader.
 *
 * <p>Initialization sequence:
 * <ol>
 *   <li>{@link #init()} — initialize {@link Vars}, loader {@link #container}/{@link #version}, {@link Game}, {@link Mods}, then discover and read all mods.</li>
 *   <li>{@link #launch()} — initialize the game and all mods.</li>
 * </ol>
 */
public class Loader {
    public static IPlatform platform;
    /** Container representing the loader's own classes. */
    public static Container container;
    /**
     * The installed loader version and what identifies this build, read from {@code version.properties}.
     * Always numeric for mod dependency checks; {@link LoaderVersion#versionLabel()} is the readable form.
     */
    public static LoaderVersion version;
    public static Game game;
    public static Mods mods;
    public static Vars vars = new Vars();

    /**
     * Initializes the loader's own container and reads {@link #version} from {@code version.properties}.
     */
    public static void initContainer() {
        if (container != null)
            return;
        container = platform.createLoaderContainer();
        container.id = "loader";
        container.export.addRule("include *");
        container.init();

        try {
            String ver = new String(container.resource.get("version.properties"), StandardCharsets.UTF_8);
            version = new LoaderVersion(ver);
        } catch (Throwable e) {
            throw new RuntimeException("failed to read loader version", e);
        }
    }

    /**
     * Initializes the loader infrastructure: creates vars, loader container/version, game metadata, mod manager, and reads all mods.
     */
    public static void init() {
        vars.init();
        initContainer();
        vars.setupFileLogger();
        game = new Game();
        mods = new Mods();
        Log.info("CopperLoader " + version.versionLabel());
        Log.info("Game info: " + game.variant.name() + " " + game.version.toString());
        mods.read();
    }

    /**
     * Initializes the game container and all mods.
     */
    public static void launch() {
        game.init();
        mods.init();
    }
}
