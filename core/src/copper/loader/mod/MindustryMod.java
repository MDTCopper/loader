package copper.loader.mod;

import copper.loader.util.*;
import copper.loader.version.*;
import java.io.*;
import java.nio.charset.*;

/**
 * Represents a standard Mindustry mod (loaded from {@code mod.json}, {@code mod.hjson},
 * {@code plugin.json}, or {@code plugin.hjson}).
 *
 * <p>The mod id is derived from its directory/jar name: {@code "mindustry:<name>"}.
 * This class does not support Copper's full meta system — it only reads the basic
 * Mindustry mod metadata fields.</p>
 */
public class MindustryMod extends Mod {
    private static final String[] metaFiles
            = {"mod.json", "mod.hjson", "plugin.json", "plugin.hjson"};

    MindustryMod(File baseFile, ModLoadMeta loadMeta) {
        super(baseFile, loadMeta);
    }

    @Override
    protected void loadMeta(ModLoadMeta loadMeta) {
        try {
            byte[] metaContent = null;
            for (String name : metaFiles) {
                metaContent = container.resource.get(name);
                if (metaContent != null)
                    break;
            }
            if (metaContent == null)
                throw new RuntimeException("failed to find mod meta file in mod jar");
            String metaJson = new String(metaContent, StandardCharsets.UTF_8);
            Jval.JsonMap meta = Jval.read(metaJson).asObject();

            // Required field.

            name = meta.get("name").asString().trim();
            id = "mindustry:" + name;

            // Optional fields.

            if (meta.containsKey("author"))
                author = meta.get("author").asString();
            if (meta.containsKey("displayName"))
                name = meta.get("displayName").asString();
            if (meta.containsKey("description"))
                description = meta.get("description").asString();
            if (meta.containsKey("hidden"))
                hidden = meta.get("hidden").asBool();
            if (meta.containsKey("repo"))
                repo = meta.get("repo").asString();

            if (meta.containsKey("version")) {
                String ver = meta.get("version").asString();
                try {
                    version = new SemanticVersion(ver);
                } catch (Throwable e) {
                    version = new StringVersion(ver);
                }
            } else {
                version = new StringVersion("");
            }

            if (meta.containsKey("main")) {
                main = meta.get("main").asString();
                if (container.resource.get(main.replace('.', '/') + ".class") == null)
                    main = "";
            }

        } catch (Throwable e) {
            throw new RuntimeException("failed to load mod meta: " + file.getName(), e);
        }
    }

    /** No-op: Bootstrap method is only for copper mods. */
    @Override
    void bootstrap() {}
}
