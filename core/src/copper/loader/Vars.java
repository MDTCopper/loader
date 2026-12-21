package copper.loader;

import copper.loader.util.*;
import java.io.*;

/**
 * Holds runtime paths and flags.
 */
public class Vars {
    /** The game's data directory (e.g., {@code ~/.mindustry}). */
    public File gameDataFolder;
    /** The Copper loader's data directory ({@code {gameData}/copper}). */
    public File loaderDataFolder;
    /** Mindustry's standard mod folder ({@code {gameData}/mods}). */
    public File gameModFolder;
    /** Copper-native mod folder ({@code {gameData}/copper/mods}). */
    public File copperModFolder;
    /** Copper mod data folder ({@code {gameData}/copper/datas}). */
    public File copperModDataFolder;

    /** When {@code true}, loads the vanilla game without the non-hidden copper core mod. */
    public boolean vanillaMode = false;
    /** When {@code false}, skips writing logs to the file. */
    public boolean writeFileLog = true;
    /** When non {@code null}, uses it as the main class of the game (e.g., {@code com.example.MyClass}). */
    public String customGameMainClass = null;
    /** When {@code true}, audits all registered mixins on startup and exits. */
    public boolean mixinAudit = false;

    /** Whether {@link #init()} has already run. */
    private boolean inited = false;

    /**
     * Sets up all runtime folders. Only does the work once: later calls are ignored.
     */
    public void init() {
        if (inited)
            return;

        gameDataFolder = Loader.platform.getGameDataFolder();
        loaderDataFolder = new File(gameDataFolder, "copper");
        gameModFolder = new File(gameDataFolder, "mods");
        copperModFolder = new File(loaderDataFolder, "mods");
        copperModDataFolder = new File(loaderDataFolder, "datas");

        if (gameDataFolder != null) {
            gameModFolder.mkdirs();
            copperModFolder.mkdirs();
            copperModDataFolder.mkdirs();
        }
        inited = true;
    }

    /** Starts the file logger, unless it has been disabled. */
    public void setupFileLogger() {
        if (writeFileLog)
            Log.setOutputFile(new File(gameDataFolder, "last_log.txt"));
    }
}
