package copper.loader.mod.mixin;

import copper.loader.container.*;
import copper.loader.container.info.*;
import copper.loader.version.*;
import copper.loader.util.*;
import java.util.*;

/**
 * V1 format reader for Copper mixin configuration files.
 *
 * <p>Keeps the {@code { "version": 1, "config": { ... } }} envelope intact and supports:
 * optional {@code "mixins"} (for {@code access}-only configs), flat mixin arrays,
 * version-filtered mixin objects, and side-keyed mixin objects
 * ({@code common}, {@code client}, {@code server})
 * whose values may be a string, an array, or a version-filtered object.
 * {@code "access"} and {@code "options"} are passed through verbatim, and
 * {@code "package"} is optional when {@code "mixins"} is empty.</p>
 */
public class MixinConfigReaderV1 implements IMixinConfigReader {
    private static final Set<String> SIDE_KEYS = Set.of("common", "client", "server");

    /**
     * Reads the config, resolves matching mixin entries, and wraps the result
     * in a {@link MixinInfo} owned by the given container.
     */
    @Override
    public MixinInfo read(Container container, Version version, Jval obj) {
        MixinInfo info = new MixinInfo();
        Jval rawMixins = obj.remove("mixins");

        if (rawMixins != null && !rawMixins.isNull()) {
            if (rawMixins.isArray()) {
                Jval resolved = resolveArray(rawMixins, info.mixinNames);
                obj.add("mixins", resolved);
            } else if (rawMixins.isObject()) {
                Jval.JsonMap map = rawMixins.asObject();
                if (isSideKeyed(map)) {
                    Jval resolvedSides = Jval.newObject();
                    for (var entry : map.entrySet()) {
                        String side = entry.getKey().trim();
                        Jval resolvedSide = resolveSideEntry(entry.getValue(), version, info.mixinNames);
                        if (!resolvedSide.asArray().isEmpty()) {
                            resolvedSides.add(side, resolvedSide);
                        }
                    }
                    obj.add("mixins", resolvedSides);
                } else {
                    Jval resolved = resolveVersionFiltered(map, version, info.mixinNames);
                    obj.add("mixins", resolved);
                }
            }
        }

        // attach the owning container, the final config json, and the optional mixin package
        info.container = container;
        info.config = obj.toString(Jval.Jformat.plain);
        info.packageName = obj.getString("package", null);
        return info;
    }

    private static boolean isSideKeyed(Jval.JsonMap map) {
        if (map.isEmpty()) {
            return false;
        }
        for (var entry : map.entrySet()) {
            if (!SIDE_KEYS.contains(entry.getKey().trim())) {
                return false;
            }
        }
        return true;
    }

    private static Jval resolveSideEntry(Jval value, Version version, List<String> allMixinNames) {
        if (value == null || value.isNull()) {
            return Jval.newArray();
        }
        if (value.isString()) {
            Jval out = Jval.newArray();
            addUnique(out, value, allMixinNames);
            return out;
        }
        if (value.isArray()) {
            return resolveArray(value, allMixinNames);
        }
        if (value.isObject()) {
            return resolveVersionFiltered(value.asObject(), version, allMixinNames);
        }
        throw new IllegalArgumentException("Unsupported mixin entry type: " + value.getType());
    }

    private static Jval resolveArray(Jval array, List<String> allMixinNames) {
        Jval out = Jval.newArray();
        for (var v : array.asArray()) {
            addUnique(out, v, allMixinNames);
        }
        return out;
    }

    private static Jval resolveVersionFiltered(Jval.JsonMap map, Version version, List<String> allMixinNames) {
        Jval out = Jval.newArray();
        for (var entry : map.entrySet()) {
            String ver = entry.getKey().trim();
            IVersionFilter filter = version instanceof GameVersion ? VersionFilters.parseGame(ver) : VersionFilters.parseMod(ver);

            if (filter.check(version)) {
                Jval value = entry.getValue();
                if (value.isArray()) {
                    for (var v : value.asArray()) {
                        addUnique(out, v, allMixinNames);
                    }
                } else if (!value.isNull()) {
                    addUnique(out, value, allMixinNames);
                }
            }
        }
        return out;
    }

    private static void addUnique(Jval targetArray, Jval value, List<String> allMixinNames) {
        if (!targetArray.asArray().contains(value)) {
            targetArray.add(value);
        }
        String name = value.asString();
        if (!allMixinNames.contains(name)) {
            allMixinNames.add(name);
        }
    }
}
