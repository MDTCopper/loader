package copper.loader.mixin;

import copper.loader.Game;
import copper.loader.Loader;
import copper.loader.version.GameVersion;
import copper.loader.version.LoaderVersion;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IEnvironmentTokenProvider;

import java.util.Set;

/**
 * Exposes Copper runtime metadata as integer tokens for SpongePowered Mixin
 * {@code @Mixin} / {@code @Inject} {@code constraints} expressions.
 *
 * <p>Supported tokens:</p>
 * <ul>
 *   <li>{@code JAVA} — JVM feature version from {@link Runtime#version()} (e.g. {@code 17}, {@code 21}, {@code 25}).</li>
 *   <li>{@code GAME_NUMBER} — Mindustry major version number ({@link GameVersion#major}, e.g. {@code 7}, {@code 8}).</li>
 *   <li>{@code GAME_BUILD} — Mindustry build number ({@link GameVersion#build}, e.g. {@code 159}, {@code 160}, {@code 27928}).</li>
 *   <li>{@code MINDUSTRY} — alias for {@code GAME_BUILD}.</li>
 *   <li>{@code LOADER} — integer encoding of {@link Loader#version}:
 *       {@code major * 10000 + minor * 100 + patch} (e.g. {@code 0.2.0} &rarr; {@code 200}, {@code 1.2.3} &rarr; {@code 10203}).</li>
 *   <li>{@code CLIENT} — {@code 1} if {@link Game.Variant#activeSides} contains {@code "client"}, else {@code 0}.</li>
 *   <li>{@code SERVER} — {@code 1} if {@link Game.Variant#activeSides} contains {@code "server"}, else {@code 0}.</li>
 * </ul>
 *
 * <p>All game and loader tokens return {@code null} when the corresponding runtime
 * state ({@link Loader#game}, {@link Game#version}, {@link Game#variant}, or {@link Loader#version})
 * has not yet been initialized.</p>
 */
public class CopperTokenProvider implements IEnvironmentTokenProvider {
    @Override
    public int getPriority() {
        return DEFAULT_PRIORITY;
    }

    @Override
    public Integer getToken(String token, MixinEnvironment env) {
        if (token == null) {
            return null;
        }
        return switch (token) {
            case "JAVA" -> Runtime.version().feature();
            case "GAME_NUMBER" -> {
                GameVersion version = gameVersion();
                yield version != null ? version.major : null;
            }
            case "GAME_BUILD", "MINDUSTRY" -> {
                GameVersion version = gameVersion();
                yield version != null ? version.build : null;
            }
            case "LOADER" -> {
                LoaderVersion version = Loader.version;
                yield version != null ? encodeLoaderVersion(version) : null;
            }
            case "CLIENT" -> sideFlag("client");
            case "SERVER" -> sideFlag("server");
            default -> null;
        };
    }

    /**
     * Encodes a semantic {@link LoaderVersion} as a comparable integer using
     * {@code major * 10000 + minor * 100 + patch} (e.g. {@code 0.2.0} &rarr; {@code 200}).
     */
    public static int encodeLoaderVersion(LoaderVersion version) {
        return version.major * 10000 + version.minor * 100 + version.patch;
    }

    private static GameVersion gameVersion() {
        Game game = Loader.game;
        return game != null ? game.version : null;
    }

    private static Integer sideFlag(String side) {
        Game game = Loader.game;
        if (game == null || game.variant == null) {
            return null;
        }
        Set<String> activeSides = game.variant.activeSides;
        if (activeSides == null) {
            return null;
        }
        return activeSides.contains(side) ? 1 : 0;
    }
}
