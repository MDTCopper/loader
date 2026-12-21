package copper.loader;

import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.version.*;
import java.io.*;
import java.nio.charset.*;
import java.util.*;

/**
 * Holds information about the game being loaded (Mindustry).
 *
 * <p>On construction, the game version is read from {@code version.properties}
 * into a {@link GameVersion} and the platform variant (Desktop, Server)
 * is detected by probing the game container for the variant's main class.</p>
 */
public class Game {
    public MixinContainer container;
    public GameVersion version;
    public GameVersion.Type type;
    public Variant variant;

    /**
     * Creates the game descriptor by scanning the game jar for version and variant info.
     */
    public Game() {
        container = Loader.platform.createGameContainer();
        container.id = "mindustry";
        container.export.addRule("include *");
        container.dependencies.add(new DependencyInfo(Loader.container));

        try {
            String ver = new String(container.resource.get("version.properties"), StandardCharsets.UTF_8);
            Properties properties = new Properties();
            properties.load(new StringReader(ver));
            String verType = properties.getProperty("type");
            String verNumber = properties.getProperty("number", "0");
            String verBuild = properties.getProperty("build", "0");
            version = new GameVersion(verType, verNumber, verBuild);
            type = version.type;

            variant = Variant.Unknown;
            for (Variant v : Variant.values()) {
                if (v.mainClass.isEmpty())
                    continue;
                if (!container.hasOwnClass(v.mainClass))
                    continue;
                variant = v;
                break;
            }
        } catch (Throwable e) {
            throw new RuntimeException("failed to read game", e);
        }
    }

    /**
     * Initializes the game container (prepares classloader, sets up mixin engine).
     */
    public void init() {
        try {
            container.init();
        } catch (Throwable e) {
            throw new RuntimeException("failed to init game", e);
        }
    }

    /**
     * Finds the game's main class for the detected variant.
     *
     * @return the main class
     * @throws RuntimeException if the variant is unknown or the main class is not found
     */
    public Class<?> getMainClass() {
        String name;
        if (Loader.vars.customGameMainClass != null)
            name = Loader.vars.customGameMainClass;
        else if (variant == Variant.Unknown)
            throw new RuntimeException("failed to get main class of unknown variant of game");
        else
            name = variant.mainClass;

        Class<?> main = container.loadOwnClass(name);
        if (main == null)
            throw new RuntimeException("failed to find game main class: " + name);
        return main;
    }

    /** Known game platform variants, each identified by its main class name. */
    public enum Variant {
        Desktop("mindustry.desktop.DesktopLauncher", "client", Set.of("client")),
        Server("mindustry.server.ServerLauncher", "server", Set.of("server")),
        Unknown("", "unknown", Collections.emptySet())
        ;

        /** The fully qualified main class name for this variant. */
        public final String mainClass;
        /** The Mixin primary side name for this variant. */
        public final String sideName;
        /** The set of active Mixin side keys for this variant. */
        public final Set<String> activeSides;

        Variant(String mainClass, String sideName, Set<String> activeSides) {
            this.mainClass = mainClass;
            this.sideName = sideName;
            this.activeSides = activeSides;
        }
    }
}
