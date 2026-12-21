package copper.loader.mod.mixin;

import copper.loader.container.info.MixinInfo;
import copper.loader.util.Jval;
import copper.loader.version.GameVersion;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class MixinConfigReaderV1Test {
    private static final GameVersion V159 = new GameVersion("official", "8", "159");
    private static final GameVersion V146 = new GameVersion("official", "7", "146");

    @Test
    public void testFlatArrayMixins() {
        Jval root = Jval.read("""
                {
                  "version": 1,
                  "config": {
                    "package": "example.mixins",
                    "mixins": ["PatchA", "PatchB", "PatchA"]
                  }
                }
                """);

        MixinInfo info = MixinConfigReaders.read(null, V159, root);
        assertEquals("example.mixins", info.packageName);
        assertEquals(List.of("PatchA", "PatchB"), info.mixinNames);

        Jval parsed = Jval.read(info.config);
        assertTrue(parsed.get("mixins").isArray());
        assertEquals(2, parsed.get("mixins").asArray().size());
        assertEquals("PatchA", parsed.get("mixins").asArray().get(0).asString());
        assertEquals("PatchB", parsed.get("mixins").asArray().get(1).asString());
    }

    @Test
    public void testVersionFilteredMixins() {
        Jval root = Jval.read("""
                {
                  "version": 1,
                  "config": {
                    "package": "example.mixins",
                    "mixins": {
                      "*": ["PatchA"],
                      "<159": "BackportOld",
                      ">=159": "ModernNew"
                    }
                  }
                }
                """);

        MixinInfo info159 = MixinConfigReaders.read(null, V159, root);
        assertEquals(List.of("PatchA", "ModernNew"), info159.mixinNames);
        Jval parsed159 = Jval.read(info159.config);
        assertTrue(parsed159.get("mixins").isArray());
        assertEquals(2, parsed159.get("mixins").asArray().size());

        Jval root2 = Jval.read("""
                {
                  "version": 1,
                  "config": {
                    "package": "example.mixins",
                    "mixins": {
                      "*": ["PatchA"],
                      "<159": "BackportOld",
                      ">=159": "ModernNew"
                    }
                  }
                }
                """);

        MixinInfo info146 = MixinConfigReaders.read(null, V146, root2);
        assertEquals(List.of("PatchA", "BackportOld"), info146.mixinNames);
    }

    @Test
    public void testSideKeyedWithVersionFilter() {
        String json = """
                {
                  "version": 1,
                  "config": {
                    "package": "copper.core.patch.impl",
                    "mixins": {
                      "common": {
                        "*": ["CMods", "CVars"],
                        "<27179 || <159": "CNetBackport",
                        ">=27179 || >=159": "CNet"
                      },
                      "server": "CServerLauncher",
                      "client": {
                        ">=159": "CClient159"
                      }
                    }
                  }
                }
                """;

        MixinInfo info159 = MixinConfigReaders.read(null, V159, Jval.read(json));
        assertEquals("copper.core.patch.impl", info159.packageName);
        assertEquals(
                List.of("CMods", "CVars", "CNet", "CServerLauncher", "CClient159"),
                info159.mixinNames
        );

        Jval parsed159 = Jval.read(info159.config);
        Jval mixinsObj = parsed159.get("mixins");
        assertTrue(mixinsObj.isObject());
        assertEquals(3, mixinsObj.get("common").asArray().size());
        assertEquals("CServerLauncher", mixinsObj.get("server").asArray().get(0).asString());
        assertEquals("CClient159", mixinsObj.get("client").asArray().get(0).asString());

        MixinInfo info146 = MixinConfigReaders.read(null, V146, Jval.read(json));
        assertEquals(
                List.of("CMods", "CVars", "CNetBackport", "CServerLauncher"),
                info146.mixinNames
        );
        Jval parsed146 = Jval.read(info146.config);
        assertNull(parsed146.get("mixins").get("client"));
    }

    @Test
    public void testAccessOnlyWithoutMixinsOrPackage() {
        Jval root = Jval.read("""
                {
                  "version": 1,
                  "config": {
                    "access": {
                      "accessible": ["mindustry/mod/Scripts#currentMod"]
                    }
                  }
                }
                """);

        MixinInfo info = MixinConfigReaders.read(null, V159, root);
        assertNull(info.packageName);
        assertTrue(info.mixinNames.isEmpty());

        Jval parsed = Jval.read(info.config);
        assertNull(parsed.get("mixins"));
        assertNotNull(parsed.get("access"));
        assertEquals("mindustry/mod/Scripts#currentMod",
                parsed.get("access").get("accessible").asArray().get(0).asString());
    }

    @Test
    public void testOptionsPassthrough() {
        Jval root = Jval.read("""
                {
                  "version": 1,
                  "config": {
                    "package": "example.mixins",
                    "mixins": ["PatchA"],
                    "options": {
                      "required": true,
                      "priority": 1200,
                      "mixinPriority": 900,
                      "plugin": "example.Plugin",
                      "injectors": { "defaultRequire": 1 },
                      "overwrites": { "requireAnnotations": true }
                    },
                    "access": {
                      "mutable": ["example/Target#field"]
                    }
                  }
                }
                """);

        MixinInfo info = MixinConfigReaders.read(null, V159, root);
        Jval parsed = Jval.read(info.config);
        assertTrue(parsed.get("options").getBool("required", false));
        assertEquals(1200, parsed.get("options").getInt("priority", 0));
        assertEquals(900, parsed.get("options").getInt("mixinPriority", 0));
        assertEquals("example.Plugin", parsed.get("options").getString("plugin", ""));
        assertEquals(1, parsed.get("options").get("injectors").getInt("defaultRequire", 0));
        assertTrue(parsed.get("options").get("overwrites").getBool("requireAnnotations", false));
        assertEquals("example/Target#field",
                parsed.get("access").get("mutable").asArray().get(0).asString());
    }
}
