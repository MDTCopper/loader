package copper.loader.mod;

import copper.loader.mod.meta.*;
import copper.loader.util.*;
import copper.loader.version.*;
import java.nio.charset.*;

/**
 * {@link ModHandler} for standard Mindustry Java mods ({@code mod.json}, {@code mod.hjson},
 * {@code plugin.json}, or {@code plugin.hjson}).
 *
 * <p>Bootstrapping and main-class instantiation are no-ops because Mindustry itself
 * instantiates vanilla mods using Copper's container classloader.</p>
 */
final class MindustryModHandler extends ModHandler {
    static final MindustryModHandler INSTANCE = new MindustryModHandler();

    private static final String[] META_FILES = {"mod.json", "mod.hjson", "plugin.json", "plugin.hjson"};

    private MindustryModHandler() {
        super(Mod.Type.MINDUSTRY);
    }

    @Override
    protected void readMeta(Mod mod, ModLoadMeta loadMeta) {
        try {
            byte[] metaContent = null;
            for (String name : META_FILES) {
                metaContent = mod.container.resource.get(name);
                if (metaContent != null)
                    break;
            }
            if (metaContent == null)
                throw new RuntimeException("failed to find mod meta file in mod jar");
            String metaJson = new String(metaContent, StandardCharsets.UTF_8);
            Jval.JsonMap meta = Jval.read(metaJson).asObject();

            // Required field.
            mod.name = meta.get("name").asString().trim();
            mod.id = "mindustry:" + mod.name;

            // Optional fields.
            if (meta.containsKey("author"))
                mod.author = meta.get("author").asString();
            if (meta.containsKey("displayName"))
                mod.name = meta.get("displayName").asString();
            if (meta.containsKey("description"))
                mod.description = meta.get("description").asString();
            if (meta.containsKey("hidden"))
                mod.hidden = meta.get("hidden").asBool();
            if (meta.containsKey("repo"))
                mod.repo = meta.get("repo").asString();

            if (meta.containsKey("version")) {
                String ver = meta.get("version").asString();
                try {
                    mod.version = new SemanticVersion(ver);
                } catch (Throwable e) {
                    mod.version = new StringVersion(ver);
                }
            } else {
                mod.version = new StringVersion("");
            }

            if (meta.containsKey("main")) {
                mod.main = meta.get("main").asString();
                if (mod.container.resource.get(mod.main.replace('.', '/') + ".class") == null)
                    mod.main = "";
            }
        } catch (Throwable e) {
            throw new RuntimeException("failed to load mod meta: " + mod.file.getName(), e);
        }
    }
}
