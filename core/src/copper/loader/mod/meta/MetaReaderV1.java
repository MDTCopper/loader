package copper.loader.mod.meta;

import copper.loader.mod.*;
import copper.loader.util.*;
import copper.loader.version.*;
import java.util.*;

/**
 * V1 format reader for Copper mod metadata ({@code copper.mod.json} / {@code copper.mod.hjson}).
 */
public class MetaReaderV1 implements MetaReader {
    /**
     * Validates that {@code id} is a legal Copper mod id ({@code author:modname}),
     * with exactly one colon, non-empty segments, no spaces/dots/hyphens/commas,
     * and not reserved by {@code mindustry} or {@code loader}.
     */
    public static boolean isValidModId(String id) {
        if (id == null || id.isEmpty())
            return false;
        String[] parts = id.split(":", -1);
        if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty())
            return false;
        if (id.contains(" ") || id.contains(".") || id.contains("-") || id.contains(","))
            return false;
        if (id.startsWith("mindustry:") || id.equals("mindustry") || id.startsWith("loader:") || id.equals("loader"))
            return false;
        return true;
    }

    public void read(Mod mod, Jval obj) {
        Jval.JsonMap meta = obj.asObject();

        // ── Required fields ────────────────────────────────────────────

        mod.id = meta.get("id").asString().trim();
        mod.name = meta.get("name").asString();
        mod.author = meta.get("author").asString();
        mod.version = new SemanticVersion(meta.get("version").asString());

        if (!isValidModId(mod.id))
            throw new RuntimeException("invalid copper mod id: " + mod.id);

        Jval mainVal = meta.get("main");
        if (mainVal == null)
            throw new RuntimeException("missing copper main class in mod " + mod.id);
        if (mainVal.isString()) {
            mod.mainAdapter = EntrypointDescriptor.DEFAULT_ADAPTER;
            mod.main = mainVal.asString().trim();
        } else if (mainVal.isObject()) {
            Jval.JsonMap mainObj = mainVal.asObject();
            String adapter = mainObj.containsKey("adapter")
                    ? mainObj.get("adapter").asString().trim()
                    : EntrypointDescriptor.DEFAULT_ADAPTER;
            if (adapter.isEmpty())
                throw new RuntimeException("empty main adapter in mod " + mod.id);
            if (!mainObj.containsKey("value") || !mainObj.get("value").isString())
                throw new RuntimeException("missing or invalid main.value in mod " + mod.id);
            mod.mainAdapter = adapter;
            mod.main = mainObj.get("value").asString().trim();
        } else {
            throw new RuntimeException("invalid copper main field in mod " + mod.id + " : expected string or object");
        }

        if (mod.main.isEmpty())
            throw new RuntimeException("empty copper main class in mod " + mod.id);
        if (EntrypointDescriptor.DEFAULT_ADAPTER.equals(mod.mainAdapter)) {
            validateDefaultDefinition(mod.id, "main", mod.main);
            int sep = mod.main.indexOf("::");
            String className = sep < 0 ? mod.main : mod.main.substring(0, sep);
            if (!className.startsWith(mod.id.replace(':', '.') + "."))
                throw new RuntimeException("invalid copper main class in mod " + mod.id + " : " + mod.main);
        }

        // ── Optional fields ────────────────────────────────────────────

        if (meta.containsKey("description"))
            mod.description = meta.get("description").asString();
        if (meta.containsKey("hidden"))
            mod.hidden = meta.get("hidden").asBool();
        if (meta.containsKey("repo"))
            mod.repo = meta.get("repo").asString();
        if (meta.containsKey("extra"))
            mod.extraMeta = meta.get("extra").toString(Jval.Jformat.plain);

        if (meta.containsKey("custom")) {
            Jval customVal = meta.get("custom");
            if (!customVal.isObject())
                throw new RuntimeException("invalid custom metadata in mod " + mod.id + " : expected an object");
            for (var entry : customVal.asObject().entrySet()) {
                String namespace = entry.getKey().trim();
                if (!isValidModId(namespace)) {
                    throw new RuntimeException("invalid custom metadata namespace in mod " + mod.id
                            + " : " + entry.getKey() + " (expected 'author:modname')");
                }
                mod.custom.put(namespace, entry.getValue());
            }
        }

        if (meta.containsKey("languageAdapters")) {
            Jval laVal = meta.get("languageAdapters");
            if (!laVal.isObject())
                throw new RuntimeException("invalid languageAdapters in mod " + mod.id + " : expected an object");
            for (var entry : laVal.asObject().entrySet()) {
                String adapterName = entry.getKey().trim();
                if (adapterName.isEmpty())
                    throw new RuntimeException("empty language adapter name in mod " + mod.id);
                if (EntrypointDescriptor.DEFAULT_ADAPTER.equals(adapterName))
                    throw new RuntimeException("cannot override reserved language adapter 'default' in mod " + mod.id);
                Jval val = entry.getValue();
                if (!val.isString())
                    throw new RuntimeException("invalid language adapter class for '" + adapterName + "' in mod " + mod.id);
                String className = val.asString().trim();
                if (className.isEmpty() || containsWhitespace(className))
                    throw new RuntimeException("invalid language adapter class for '" + adapterName + "' in mod " + mod.id + " : " + className);
                mod.languageAdapters.put(adapterName, className);
            }
        }

        if (meta.containsKey("entrypoints")) {
            Jval epVal = meta.get("entrypoints");
            if (!epVal.isObject())
                throw new RuntimeException("invalid entrypoints in mod " + mod.id + " : expected an object");
            for (var entry : epVal.asObject().entrySet()) {
                String key = entry.getKey().trim();
                if (key.isEmpty())
                    throw new RuntimeException("empty entrypoint key in mod " + mod.id);
                Jval val = entry.getValue();
                ArrayList<EntrypointDescriptor> defs = new ArrayList<>();
                if (val.isString() || val.isObject()) {
                    defs.add(parseEntrypointDescriptor(mod.id, key, val));
                } else if (val.isArray()) {
                    for (var item : val.asArray())
                        defs.add(parseEntrypointDescriptor(mod.id, key, item));
                } else {
                    throw new RuntimeException("invalid entrypoint value for key '" + key
                            + "' in mod " + mod.id + " : expected string, object, or array");
                }
                if (!defs.isEmpty())
                    mod.entrypoints.put(key, defs);
            }
        }

        if (meta.containsKey("dependencies"))
            mod.dependencies.addAll(parseModDescriptors(meta.get("dependencies").asObject()));
        if (meta.containsKey("conflicts"))
            mod.conflicts.addAll(parseModDescriptors(meta.get("conflicts").asObject()));

        if (meta.containsKey("exports")) {
            // Export rules matched top to bottom; system auto-appends "include author.modname.*"
            Jval.JsonArray exports = meta.get("exports").asArray();
            for (var item : exports)
                mod.exportRules.add(item.asString());
        }
        mod.exportRules.add("include " + mod.id.replace(':', '.') + ".*");

        if (meta.containsKey("imports")) {
            // Import rules matched top to bottom for each dependency mod
            Jval.JsonMap imports = meta.get("imports").asObject();
            for (var entry : imports.entrySet()) {
                ArrayList<String> arr = new ArrayList<>();
                Jval val = entry.getValue();
                if (val.isString()) {
                    arr.add(val.asString());
                } else {
                    for (var item : val.asArray())
                        arr.add(item.asString());
                }
                mod.importRules.put(entry.getKey(), arr);
            }
        }

        if (meta.containsKey("extensions")) {
            Jval extVal = meta.get("extensions");
            if (!extVal.isArray())
                throw new RuntimeException("invalid extensions in mod " + mod.id + " : expected an array of package names");
            for (var item : extVal.asArray()) {
                if (!item.isString())
                    throw new RuntimeException("invalid extension package in mod " + mod.id + " : expected string");
                String pkg = item.asString().trim();
                while (pkg.endsWith("."))
                    pkg = pkg.substring(0, pkg.length() - 1);
                if (pkg.isEmpty() || containsWhitespace(pkg) || pkg.contains("/") || pkg.contains("*"))
                    throw new RuntimeException("invalid extension package in mod " + mod.id + " : " + item.asString());
                mod.extensions.add(pkg);
            }
        }

        if (meta.containsKey("mixins")) {
            // Map target container id → mixin config path; the config file is read by MixinConfigReader
            Jval.JsonMap mixins = meta.get("mixins").asObject();
            for (var entry : mixins.entrySet()) {
                String id = entry.getKey();
                Jval conf = entry.getValue();
                MixinDescriptor desc = new MixinDescriptor();
                desc.id = id;
                desc.configPath = conf.asString();
                mod.mixins.add(desc);
            }
        }
    }

    private static EntrypointDescriptor parseEntrypointDescriptor(String modId, String key, Jval item) {
        String adapter = EntrypointDescriptor.DEFAULT_ADAPTER;
        String value;
        if (item.isString()) {
            value = item.asString().trim();
        } else if (item.isObject()) {
            Jval.JsonMap obj = item.asObject();
            if (obj.containsKey("adapter")) {
                if (!obj.get("adapter").isString()) {
                    throw new RuntimeException("invalid entrypoint adapter for key '" + key
                            + "' in mod " + modId + " : expected string");
                }
                adapter = obj.get("adapter").asString().trim();
                if (adapter.isEmpty()) {
                    throw new RuntimeException("empty entrypoint adapter for key '" + key + "' in mod " + modId);
                }
            }
            if (!obj.containsKey("value") || !obj.get("value").isString()) {
                throw new RuntimeException("missing or invalid entrypoint value for key '" + key
                        + "' in mod " + modId + " : expected string");
            }
            value = obj.get("value").asString().trim();
        } else {
            throw new RuntimeException("invalid entrypoint definition for key '" + key
                    + "' in mod " + modId + " : expected string or object");
        }

        if (EntrypointDescriptor.DEFAULT_ADAPTER.equals(adapter)) {
            validateDefaultDefinition(modId, key, value);
        } else if (value.isEmpty()) {
            throw new RuntimeException("empty entrypoint definition for key '" + key + "' in mod " + modId);
        }
        return new EntrypointDescriptor(adapter, value);
    }

    private static void validateDefaultDefinition(String modId, String key, String def) {
        if (def.isEmpty()) {
            throw new RuntimeException("empty entrypoint definition for key '" + key + "' in mod " + modId);
        }
        if (containsWhitespace(def)) {
            throw new RuntimeException("invalid entrypoint definition for key '" + key
                    + "' in mod " + modId + " : " + def);
        }
        int sep = def.indexOf("::");
        if (sep >= 0) {
            if (sep == 0 || sep + 2 >= def.length() || def.indexOf("::", sep + 2) >= 0) {
                throw new RuntimeException("invalid entrypoint member reference for key '" + key
                        + "' in mod " + modId + " : " + def);
            }
        }
    }

    private static boolean containsWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i)))
                return true;
        }
        return false;
    }

    private ArrayList<RelationDescriptor> parseModDescriptors(Jval.JsonMap obj) {
        ArrayList<RelationDescriptor> descs = new ArrayList<>();
        for (var entry : obj.entrySet()) {
            String id = entry.getKey().trim();
            Jval ver = entry.getValue();
            RelationDescriptor desc = new RelationDescriptor();
            desc.id = id;
            if (ver.isString()) {
                desc.version = "mindustry".equals(id) ? VersionFilters.parseGame(ver.asString()) : VersionFilters.parseMod(ver.asString());
            } else if (ver.isArray()) {
                var vers = ver.asArray();
                ArrayList<String> arr = new ArrayList<>();
                for (var v : vers)
                    arr.add(v.asString().trim());
                desc.version = new StringVersionFilter(arr);
            }
            descs.add(desc);
        }
        return descs;
    }
}
