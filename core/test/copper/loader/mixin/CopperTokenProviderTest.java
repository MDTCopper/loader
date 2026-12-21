package copper.loader.mixin;

import copper.loader.Game;
import copper.loader.Loader;
import copper.loader.version.GameVersion;
import copper.loader.version.LoaderVersion;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IEnvironmentTokenProvider;
import org.spongepowered.asm.util.ConstraintParser;
import org.spongepowered.asm.util.throwables.ConstraintViolationException;
import sun.misc.Unsafe;

import java.lang.reflect.Field;

import static org.junit.Assert.*;

public class CopperTokenProviderTest {
    private static MixinEnvironment env;
    private Game previousGame;
    private LoaderVersion previousVersion;

    @BeforeClass
    public static void bootstrapMixin() {
        MixinBootstrap.init();
        env = MixinEnvironment.getCurrentEnvironment();
        env.registerTokenProviderClass(CopperTokenProvider.class.getName());
    }

    @Before
    public void saveState() {
        previousGame = Loader.game;
        previousVersion = Loader.version;
    }

    @After
    public void restoreState() {
        Loader.game = previousGame;
        Loader.version = previousVersion;
    }

    private static Game newStubGame(GameVersion version, Game.Variant variant) {
        try {
            Field f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            Unsafe unsafe = (Unsafe) f.get(null);
            Game game = (Game) unsafe.allocateInstance(Game.class);
            game.version = version;
            game.type = version != null ? version.type : null;
            game.variant = variant;
            return game;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to allocate stub Game", e);
        }
    }

    @Test
    public void testPriorityIsDefault() {
        CopperTokenProvider provider = new CopperTokenProvider();
        assertEquals(IEnvironmentTokenProvider.DEFAULT_PRIORITY, provider.getPriority());
    }

    @Test
    public void testNullSafeWhenUninitialized() {
        Loader.game = null;
        Loader.version = null;

        CopperTokenProvider provider = new CopperTokenProvider();
        assertEquals(Integer.valueOf(Runtime.version().feature()), provider.getToken("JAVA", env));
        assertNull(provider.getToken("GAME_NUMBER", env));
        assertNull(provider.getToken("GAME_BUILD", env));
        assertNull(provider.getToken("MINDUSTRY", env));
        assertNull(provider.getToken("LOADER", env));
        assertNull(provider.getToken("CLIENT", env));
        assertNull(provider.getToken("SERVER", env));
        assertNull(provider.getToken("DESKTOP", env));
        assertNull(provider.getToken("UNKNOWN_TOKEN", env));
        assertNull(provider.getToken(null, env));
    }

    @Test
    public void testDesktopTokenResolution() {
        Loader.game = newStubGame(new GameVersion("official", "8", "159"), Game.Variant.Desktop);
        Loader.version = new LoaderVersion("version=0.2.0\n");

        CopperTokenProvider provider = new CopperTokenProvider();
        assertEquals(Integer.valueOf(Runtime.version().feature()), provider.getToken("JAVA", env));
        assertEquals(Integer.valueOf(8), provider.getToken("GAME_NUMBER", env));
        assertEquals(Integer.valueOf(159), provider.getToken("GAME_BUILD", env));
        assertEquals(Integer.valueOf(159), provider.getToken("MINDUSTRY", env));
        assertEquals(Integer.valueOf(200), provider.getToken("LOADER", env));
        assertEquals(Integer.valueOf(1), provider.getToken("CLIENT", env));
        assertEquals(Integer.valueOf(0), provider.getToken("SERVER", env));
        assertNull(provider.getToken("DESKTOP", env));
    }

    @Test
    public void testServerAndBleedingEdgeTokenResolution() {
        Loader.game = newStubGame(new GameVersion("bleeding-edge", "8", "27928"), Game.Variant.Server);
        Loader.version = new LoaderVersion("version=1.2.3\n");

        CopperTokenProvider provider = new CopperTokenProvider();
        assertEquals(Integer.valueOf(8), provider.getToken("GAME_NUMBER", env));
        assertEquals(Integer.valueOf(27928), provider.getToken("GAME_BUILD", env));
        assertEquals(Integer.valueOf(27928), provider.getToken("MINDUSTRY", env));
        assertEquals(Integer.valueOf(10203), provider.getToken("LOADER", env));
        assertEquals(Integer.valueOf(0), provider.getToken("CLIENT", env));
        assertEquals(Integer.valueOf(1), provider.getToken("SERVER", env));
        assertNull(provider.getToken("DESKTOP", env));
    }

    @Test
    public void testConstraintParserPasses() throws Exception {
        Loader.game = newStubGame(new GameVersion("official", "8", "159"), Game.Variant.Desktop);
        Loader.version = new LoaderVersion("version=0.2.0\n");

        ConstraintParser.Constraint constraint = ConstraintParser.parse("JAVA(17+);CLIENT(1);MINDUSTRY(159+)");
        constraint.check(env);
    }

    @Test(expected = ConstraintViolationException.class)
    public void testConstraintParserFailsOnBuildMismatch() throws Exception {
        Loader.game = newStubGame(new GameVersion("official", "7", "146"), Game.Variant.Desktop);
        Loader.version = new LoaderVersion("version=0.2.0\n");

        ConstraintParser.Constraint constraint = ConstraintParser.parse("JAVA(17+);CLIENT(1);MINDUSTRY(159+)");
        constraint.check(env);
    }

    @Test(expected = ConstraintViolationException.class)
    public void testConstraintParserFailsOnSideMismatch() throws Exception {
        Loader.game = newStubGame(new GameVersion("official", "8", "159"), Game.Variant.Server);
        Loader.version = new LoaderVersion("version=0.2.0\n");

        ConstraintParser.Constraint constraint = ConstraintParser.parse("JAVA(17+);CLIENT(1);MINDUSTRY(159+)");
        constraint.check(env);
    }

    @Test
    public void testGlobalAndNamespacedTokens() throws Exception {
        Loader.game = newStubGame(new GameVersion("official", "8", "159"), Game.Variant.Desktop);
        Loader.version = new LoaderVersion("version=0.2.0\n");

        env.registerTokenProvider("some-mod", new IEnvironmentTokenProvider() {
            @Override
            public int getPriority() {
                return IEnvironmentTokenProvider.DEFAULT_PRIORITY;
            }

            @Override
            public Integer getToken(String token, MixinEnvironment environment) {
                if ("TOKEN".equals(token)) {
                    return Integer.valueOf(9);
                }
                return null;
            }
        });

        // Global CopperTokenProvider tokens still resolve unprefixed under a mod namespace
        ConstraintParser.parse("JAVA(17+);CLIENT(1);MINDUSTRY(159+)").check(env.getTokenProvider("some-mod"));

        // Mod-namespaced token resolves unprefixed for its own mod and prefixed for another mod
        ConstraintParser.parse("TOKEN(9)").check(env.getTokenProvider("some-mod"));
        ConstraintParser.parse("some-mod:TOKEN(9)").check(env.getTokenProvider("other-mod"));
        assertNull(env.getToken("TOKEN", "other-mod"));
    }
}
