package copper.loader.mod;

import copper.loader.mod.meta.*;
import copper.loader.util.*;
import org.junit.*;

import java.util.*;

import static org.junit.Assert.*;

public class MetaReaderV1Test {

    private static Mod parse(String extraFields) {
        return parseWithMain("\"example.testmod.TestMod\"", extraFields);
    }

    private static Mod parseWithMain(String mainJson, String extraFields) {
        String json = "{"
                + "\"version\": 1,"
                + "\"meta\": {"
                + "  \"id\": \"example:testmod\","
                + "  \"name\": \"Test Mod\","
                + "  \"author\": \"Example\","
                + "  \"main\": " + mainJson + ","
                + "  \"version\": \"1.0.0\""
                + (extraFields.isEmpty() ? "" : ", " + extraFields)
                + "}"
                + "}";
        Mod mod = new Mod();
        MetaReaders.read(mod, Jval.read(json));
        return mod;
    }

    @Test
    public void parsesNamespacedCustomMetadataAndPreservesExtra() {
        Mod mod = parse(
                "\"extra\": { \"subtitle\": \"Sub\" },"
                + "\"custom\": {"
                + "  \"alice:modmenu\": { \"badges\": [\"library\"], \"priority\": 10 },"
                + "  \"example:testmod\": true,"
                + "  \"bob:lib_2\": \"hello\""
                + "}"
        );

        assertEquals("{\"subtitle\":\"Sub\"}", mod.extraMeta);
        assertTrue(mod.hasCustom("alice:modmenu"));
        assertTrue(mod.hasCustom("example:testmod"));
        assertTrue(mod.hasCustom("bob:lib_2"));
        assertFalse(mod.hasCustom("missing:mod"));

        Jval mm = mod.getCustom("alice:modmenu");
        assertTrue(mm.isObject());
        assertEquals(10, mm.getInt("priority", 0));
        assertEquals("library", mm.get("badges").asArray().get(0).asString());
        assertTrue(mod.getCustom("example:testmod").asBool());
        assertEquals("hello", mod.getCustom("bob:lib_2").asString());
        assertEquals(3, mod.getCustomValues().size());
    }

    @Test
    public void rejectsNonNamespacedOrReservedCustomKeys() {
        String[] badKeys = {
                "modmenu",
                "mindustry",
                "mindustry:foo",
                "loader",
                "loader:bar",
                "a:b:c",
                ":mod",
                "author:",
                "author:my-mod",
                "author:my.mod",
                "author:my mod"
        };
        for (String key : badKeys) {
            try {
                parse("\"custom\": { \"" + key + "\": {} }");
                fail("Expected failure for custom namespace key: " + key);
            } catch (RuntimeException expected) {
                assertTrue("Unexpected message for " + key + ": " + expected.getMessage(),
                        expected.getMessage().contains("invalid custom metadata namespace"));
            }
        }
    }

    @Test
    public void rejectsNonObjectCustomBlock() {
        try {
            parse("\"custom\": [\"a\", \"b\"]");
            fail("Expected failure for non-object custom");
        } catch (RuntimeException expected) {
            assertTrue(expected.getMessage().contains("invalid custom metadata"));
        }
    }

    @Test
    public void parsesEntrypointsStringObjectAndArray() {
        Mod mod = parse(
                "\"entrypoints\": {"
                + "  \"alice:modmenu\": \"example.testmod.compat.ModMenuImpl\","
                + "  \"alice:kt\": { \"adapter\": \"kotlin\", \"value\": \"example.testmod.KtCompat\" },"
                + "  \"bob:api:hooks\": ["
                + "    \"example.testmod.compat.HookA\","
                + "    \"example.testmod.compat.HookB::INSTANCE\","
                + "    { \"adapter\": \"kotlin\", \"value\": \"example.testmod.compat.HookC::onHook\" }"
                + "  ]"
                + "}"
        );

        assertEquals(List.of(new EntrypointDescriptor("default", "example.testmod.compat.ModMenuImpl")),
                mod.entrypoints.get("alice:modmenu"));
        assertEquals(List.of(new EntrypointDescriptor("kotlin", "example.testmod.KtCompat")),
                mod.entrypoints.get("alice:kt"));
        assertEquals(
                List.of(
                        new EntrypointDescriptor("default", "example.testmod.compat.HookA"),
                        new EntrypointDescriptor("default", "example.testmod.compat.HookB::INSTANCE"),
                        new EntrypointDescriptor("kotlin", "example.testmod.compat.HookC::onHook")
                ),
                mod.entrypoints.get("bob:api:hooks")
        );
    }

    @Test
    public void parsesLanguageAdaptersAndObjectMain() {
        Mod mod = parseWithMain(
                "{ \"adapter\": \"kotlin\", \"value\": \"example.testmod.KtMain\" }",
                "\"languageAdapters\": { \"kotlin\": \"example.testmod.KotlinAdapter\" }"
        );

        assertEquals("kotlin", mod.mainAdapter);
        assertEquals("example.testmod.KtMain", mod.main);
        assertEquals(Map.of("kotlin", "example.testmod.KotlinAdapter"), mod.languageAdapters);
    }

    @Test
    public void rejectsReservedDefaultLanguageAdapter() {
        try {
            parse("\"languageAdapters\": { \"default\": \"example.testmod.BadAdapter\" }");
            fail("Expected failure for reserved 'default' adapter");
        } catch (RuntimeException expected) {
            assertTrue(expected.getMessage().contains("reserved language adapter 'default'"));
        }
    }

    @Test
    public void rejectsInvalidEntrypointDefinitions() {
        String[] badDefs = {
                "\"\"",
                "\"example.testmod.Foo Bar\"",
                "\"example.testmod.Foo::\"",
                "\"::INSTANCE\"",
                "\"example.testmod.Foo::A::B\""
        };
        for (String def : badDefs) {
            try {
                parse("\"entrypoints\": { \"alice:api\": " + def + " }");
                fail("Expected failure for entrypoint definition: " + def);
            } catch (RuntimeException expected) {
                assertTrue("Unexpected message for " + def + ": " + expected.getMessage(),
                        expected.getMessage().contains("entrypoint"));
            }
        }
    }
}
