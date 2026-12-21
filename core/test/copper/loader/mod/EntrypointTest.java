package copper.loader.mod;

import copper.loader.*;
import copper.loader.container.*;
import org.junit.*;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import static org.junit.Assert.*;

public class EntrypointTest {

    public interface SampleApi {
        String tag();
    }

    @FunctionalInterface
    public interface HookApi {
        String run(String input);
    }

    public static class ImplA implements SampleApi {
        static final AtomicInteger creations = new AtomicInteger();

        public ImplA() {
            creations.incrementAndGet();
        }

        @Override
        public String tag() {
            return "A";
        }
    }

    public static class ImplB {
        public static final SampleApi INSTANCE = () -> "B-field";

        public static SampleApi create() {
            return () -> "B-factory";
        }

        public static String handle(String input) {
            return "handled:" + input;
        }
    }

    /** Simulates a Kotlin `object`: private constructor + public static final INSTANCE field. */
    public static final class KotlinLikeObject implements SampleApi {
        public static final KotlinLikeObject INSTANCE = new KotlinLikeObject();

        private KotlinLikeObject() {}

        @Override
        public String tag() {
            return "kt-object";
        }
    }

    /** Sample custom LanguageAdapter resolving Kotlin-like `INSTANCE` singletons. */
    public static class KotlinLikeAdapter implements LanguageAdapter {
        @Override
        public <T> T create(Mod mod, String value, Class<T> type) throws LanguageAdapterException {
            try {
                Class<?> clazz = mod.container.loadOwnClass(value);
                if (clazz != null) {
                    Field instanceField = clazz.getField("INSTANCE");
                    if (Modifier.isStatic(instanceField.getModifiers())) {
                        Object obj = instanceField.get(null);
                        if (type.isInstance(obj))
                            return type.cast(obj);
                    }
                }
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                throw new LanguageAdapterException("Failed to resolve Kotlin object: " + value, t);
            }
            return LanguageAdapter.getDefault().create(mod, value, type);
        }
    }

    public static class WrongType {
    }

    public static class ThrowingImpl implements SampleApi {
        @Override
        public String tag() {
            throw new IllegalStateException("boom");
        }
    }

    /** Test container that loads own classes from the test classpath. */
    private static class TestContainer extends MixinContainer {
        private final ClassLoader delegate;

        TestContainer(String id, ClassLoader delegate) {
            this.id = id;
            this.delegate = delegate;
        }

        @Override
        public Class<?> loadOwnClass(String name) {
            try {
                return delegate.loadClass(name);
            } catch (ClassNotFoundException e) {
                return null;
            }
        }
    }

    private static Mod syntheticMod(String id) {
        Mod mod = new Mod();
        mod.id = id;
        mod.container = new TestContainer(id, EntrypointTest.class.getClassLoader());
        return mod;
    }

    @Test
    public void lazyInstantiationOrderAndCaching() {
        ImplA.creations.set(0);

        Mod mod1 = syntheticMod("alice:mod1");
        mod1.entrypoints.put("demo:api", List.of(new EntrypointDescriptor(ImplA.class.getName())));

        Mod mod2 = syntheticMod("bob:mod2");
        mod2.entrypoints.put("demo:api", List.of(
                new EntrypointDescriptor(ImplB.class.getName() + "::INSTANCE"),
                new EntrypointDescriptor(ImplB.class.getName() + "::create")
        ));

        Mods mods = new Mods();
        mods.registerForTest(mod1);
        mods.registerForTest(mod2);

        assertTrue(mods.hasEntrypoints("demo:api"));
        assertFalse(mods.hasEntrypoints("demo:absent"));

        // Getting containers must be lazy: ImplA has not been constructed yet.
        List<EntrypointContainer<SampleApi>> containers = mods.getEntrypointContainers("demo:api", SampleApi.class);
        assertEquals(3, containers.size());
        assertEquals("alice:mod1", containers.get(0).getProvider().id);
        assertEquals(ImplA.class.getName(), containers.get(0).getDefinition());
        assertEquals("default", containers.get(0).getAdapter());
        assertEquals(0, ImplA.creations.get());

        // Resolving returns instances in load order and caches them.
        List<SampleApi> first = mods.getEntrypoints("demo:api", SampleApi.class);
        assertEquals(1, ImplA.creations.get());
        assertEquals(List.of("A", "B-field", "B-factory"),
                List.of(first.get(0).tag(), first.get(1).tag(), first.get(2).tag()));

        List<SampleApi> second = mods.getEntrypoints("demo:api", SampleApi.class);
        assertSame(first.get(0), second.get(0));
        assertSame(first.get(1), second.get(1));
        assertSame(first.get(2), second.get(2));
        assertEquals(1, ImplA.creations.get());
    }

    @Test
    public void adaptsStaticMethodToFunctionalInterface() {
        Mod mod = syntheticMod("alice:mod1");
        mod.entrypoints.put("demo:hook", List.of(new EntrypointDescriptor(ImplB.class.getName() + "::handle")));

        Mods mods = new Mods();
        mods.registerForTest(mod);

        List<HookApi> hooks = mods.getEntrypoints("demo:hook", HookApi.class);
        assertEquals(1, hooks.size());
        assertEquals("handled:ping", hooks.get(0).run("ping"));
    }

    @Test
    public void defaultAdapterRejectsPrivateConstructorSingleton() {
        Mod mod = syntheticMod("alice:mod1");
        mod.entrypoints.put("demo:kt", List.of(new EntrypointDescriptor(KotlinLikeObject.class.getName())));

        Mods mods = new Mods();
        mods.registerForTest(mod);

        try {
            mods.getEntrypoints("demo:kt", SampleApi.class);
            fail("Expected EntrypointException for private constructor");
        } catch (EntrypointException e) {
            assertTrue(e.getMessage().contains("private"));
        }
    }

    @Test
    public void customLanguageAdapterResolvesEntrypointAndMainObject() {
        Mods previousMods = Loader.mods;
        try {
            Mods mods = new Mods();
            Loader.mods = mods;

            Mod langLib = syntheticMod("copper:kotlin");
            langLib.languageAdapters.put("kotlin", KotlinLikeAdapter.class.getName());

            Mod ktMod = syntheticMod("bob:ktmod");
            ktMod.mainAdapter = "kotlin";
            ktMod.main = KotlinLikeObject.class.getName();
            ktMod.entrypoints.put("demo:api", List.of(
                    new EntrypointDescriptor("kotlin", KotlinLikeObject.class.getName())
            ));

            mods.registerForTest(langLib);
            mods.registerForTest(ktMod);
            mods.initLanguageAdapters();

            assertNotNull(mods.getLanguageAdapter("kotlin"));

            // Entrypoint resolved via custom adapter returns the singleton INSTANCE.
            List<EntrypointContainer<SampleApi>> containers = mods.getEntrypointContainers("demo:api", SampleApi.class);
            assertEquals("kotlin", containers.get(0).getAdapter());
            assertSame(KotlinLikeObject.INSTANCE, containers.get(0).getEntrypoint());

            // Mod.load() also resolves main via custom adapter.
            ktMod.load();
            assertSame(KotlinLikeObject.INSTANCE, ktMod.instance);
        } finally {
            Loader.mods = previousMods;
        }
    }

    @Test
    public void duplicateLanguageAdapterThrows() {
        Mod lib1 = syntheticMod("alice:kt");
        lib1.languageAdapters.put("kotlin", KotlinLikeAdapter.class.getName());
        Mod lib2 = syntheticMod("bob:kt");
        lib2.languageAdapters.put("kotlin", KotlinLikeAdapter.class.getName());

        Mods mods = new Mods();
        mods.registerForTest(lib1);
        mods.registerForTest(lib2);

        try {
            mods.initLanguageAdapters();
            fail("Expected duplicate language adapter failure");
        } catch (RuntimeException expected) {
            assertTrue(expected.getMessage().contains("duplicate language adapter 'kotlin'"));
        }
    }

    @Test
    public void invokeEntrypointsAggregatesErrors() {
        Mod mod1 = syntheticMod("alice:mod1");
        mod1.entrypoints.put("demo:api", List.of(new EntrypointDescriptor(ThrowingImpl.class.getName())));

        Mod mod2 = syntheticMod("bob:mod2");
        mod2.entrypoints.put("demo:api", List.of(new EntrypointDescriptor(ImplA.class.getName())));

        Mods mods = new Mods();
        mods.registerForTest(mod1);
        mods.registerForTest(mod2);

        List<String> visited = new ArrayList<>();
        try {
            mods.invokeEntrypoints("demo:api", SampleApi.class, api -> visited.add(api.tag()));
            fail("Expected EntrypointException");
        } catch (EntrypointException e) {
            assertEquals("demo:api", e.getKey());
            assertEquals("alice:mod1", e.getProviderId());
            assertNotNull(e.getCause());
            assertEquals("boom", e.getCause().getMessage());
        }
        // mod2 still ran even though mod1 threw.
        assertEquals(List.of("A"), visited);
    }

    @Test
    public void throwsEntrypointExceptionOnWrongTypeOrMissingClass() {
        Mod mod = syntheticMod("alice:mod1");
        mod.entrypoints.put("demo:wrong", List.of(new EntrypointDescriptor(WrongType.class.getName())));
        mod.entrypoints.put("demo:missing", List.of(new EntrypointDescriptor("alice.mod1.DoesNotExist")));
        mod.entrypoints.put("demo:badAdapter", List.of(new EntrypointDescriptor("unknown", "foo.Bar")));

        Mods mods = new Mods();
        mods.registerForTest(mod);

        try {
            mods.getEntrypoints("demo:wrong", SampleApi.class);
            fail("Expected EntrypointException");
        } catch (EntrypointException e) {
            assertEquals("demo:wrong", e.getKey());
            assertEquals("alice:mod1", e.getProviderId());
        }

        try {
            mods.getEntrypoints("demo:missing", SampleApi.class);
            fail("Expected EntrypointException");
        } catch (EntrypointException e) {
            assertEquals("demo:missing", e.getKey());
            assertEquals("alice:mod1", e.getProviderId());
        }

        try {
            mods.getEntrypoints("demo:badAdapter", SampleApi.class);
            fail("Expected EntrypointException");
        } catch (EntrypointException e) {
            assertTrue(e.getMessage().contains("Unknown language adapter 'unknown'"));
        }
    }

    @Test
    public void resolveAutoWiresOptionalVisibilityForNamespacedEntrypointOwner() {
        Mods previousMods = Loader.mods;
        try {
            Mods mods = new Mods();
            Loader.mods = mods;

            Mod apiMod = syntheticMod("alice:modmenu");
            Mod consumerMod = syntheticMod("bob:coolmod");
            consumerMod.entrypoints.put("alice:modmenu:screens", List.of(new EntrypointDescriptor("bob.coolmod.Compat")));
            consumerMod.entrypoints.put("uninstalled:other", List.of(new EntrypointDescriptor("bob.coolmod.OtherCompat")));

            mods.registerForTest(apiMod);
            mods.registerForTest(consumerMod);

            consumerMod.resolve();

            boolean wired = consumerMod.container.dependencies.stream()
                    .anyMatch(dep -> dep.container == apiMod.container);
            assertTrue("Expected optional entrypoint owner container to be auto-wired", wired);
        } finally {
            Loader.mods = previousMods;
        }
    }
}
