package copper.standalone;

import copper.loader.*;
import copper.loader.hotswap.*;
import copper.loader.mixin.*;
import copper.loader.mod.*;
import copper.loader.util.*;
import java.io.*;

/**
 * Standalone desktop launcher entry point for CopperLoader.
 *
 * <p>Parses command-line arguments, initializes the loader host and mod
 * system, then hands control to the game. Supports debug/version flags and
 * global mixin flags. Arguments after {@code --} are forwarded to the game.</p>
 */
public class Launcher {
    public static void main(String[] args) {
        if (System.console() == null)
            Log.setBackend(Log.Backend::colorless);

        try {
            ArgParser parser = new ArgParser("CopperLoader", "A mindustry loader to load copper mods.");
            parser.setPositionalDescription("mindustry args");
            parser.addOption("G", "game-jar", "Game jar or folder class path", "path", path -> Platform.gameJars.add(new File(path)));
            parser.addOption("D", "game-data", "Game data folder path", "path", path -> Platform.gameData = new File(path));
            parser.addOption(null, "main", "Custom game main class", "class name");
            parser.addFlag("d", "debug", "Enable debug log output", () -> Log.setLevel(Log.Level.DEBUG));
            parser.addFlag(null, "verbose", "Enable verbose log output", () -> Log.setLevel(Log.Level.VERBOSE));
            parser.addFlag("v", "version", "Display loader version then exit", Launcher::displayVersion);
            parser.addFlag(null, "vanilla", "Load the vanilla game", () -> Loader.vars.vanillaMode = true);
            parser.addFlag(null, "init", "Create data folders then exit");
            parser.addFlag(null, "mixin-audit", "Audit all registered mixins then exit", () -> Loader.vars.mixinAudit = true);
            parser.addOption(null, "mixin-flag", "Add global mixin flag", "flag1,flag2,...");
            parser.addOption(null, "mod-debug-classpath", "Classpath of the mod to debug", "classpath");
            parser.addOption(null, "mod-debug-jar", "Jar path of the mod to debug", "path");
            parser.parse(args);

            if (Platform.gameJars.isEmpty())
                throw new RuntimeException("no game jar provided");
            if (Platform.gameData == null)
                Platform.gameData = new File(".mindustry");

            Loader.platform = new Platform();
            if (parser.hasOption("init")) {
                Loader.vars.init();
                System.exit(0);
            }

            if (parser.hasOption("main"))
                Loader.vars.customGameMainClass = parser.getOptionValue("main");
            Loader.init();

            setupMixinOptions(parser);
            setupDebug(parser);

            Loader.launch();

            if (Loader.vars.mixinAudit) {
                Log.info("Running mixin audit...");
                MixinEngine.getInstance().audit();
                Log.info("Mixin audit passed.");
                System.exit(0);
            }

            if (HotSwapAgent.isAttached())
                HotSwapAgent.launchDebug();

            Log.info("Launching game.");
            Loader.mods.bootstrap();
            Loader.game.getMainClass()
                    .getDeclaredMethod("main", String[].class)
                    .invoke(null, (Object) parser.getPositionalArgs().toArray(String[]::new));
        } catch (Throwable e) {
            Log.error(e);
            System.exit(1);
        }
    }

    private static void setupMixinOptions(ArgParser parser) {
        for (String desc : parser.getOptionValues("mixin-flag")) {
            for (String raw : desc.split(",")) {
                String flag = raw.trim();
                if (!flag.isEmpty())
                    MixinEngine.getInstance().setFlag(flag);
            }
        }
    }

    private static void setupDebug(ArgParser parser) {
        if (parser.hasOption("mod-debug-jar")) {
            if (parser.hasOption("mod-debug-classpath")) {
                File jar = new File(parser.getOptionValue("mod-debug-jar"));
                File cp = new File(parser.getOptionValue("mod-debug-classpath"));
                Mod mod = Loader.mods.getModByFile(jar);
                if (mod == null) {
                    HotSwapAgent.dispose();
                    Log.warn("the mod requested to debug is not loaded by loader, ignoring mod debug request");
                } else {
                    HotSwapAgent.attachDebug(mod, cp);
                }
            } else {
                HotSwapAgent.dispose();
                Log.warn("no mod debug classpath is provided, ignoring mod debug request");
            }
        } else if (parser.hasOption("mod-debug-classpath")) {
            HotSwapAgent.dispose();
            Log.warn("no mod debug jar is provided, ignoring mod debug request");
        } else {
            HotSwapAgent.dispose();
        }
    }

    /** Displays the loader version by initializing the minimal loader container. */
    private static void displayVersion() {
        Loader.platform = new Platform();
        Loader.initContainer();
        Log.info("CopperLoader " + Loader.version.versionLabel());
        System.exit(0);
    }
}
