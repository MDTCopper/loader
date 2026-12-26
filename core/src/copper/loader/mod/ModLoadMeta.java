package copper.loader.mod;

import java.util.*;

/**
 * Transient loading-phase metadata populated while reading {@code copper.mod.json} /
 * {@code copper.mod.hjson}, consumed during {@link Mods#read()} and {@link Mods#init()},
 * and discarded once all containers and language adapters are initialized.
 */
public final class ModLoadMeta {
    /** Declared conflict descriptors. */
    public final List<RelationDescriptor> conflicts = new ArrayList<>();
    /** Mixin configuration descriptors. */
    public final List<MixinDescriptor> mixins = new ArrayList<>();
    /** Own-class export rules ({@code include/exclude <pattern>}). */
    public final List<String> exportRules = new ArrayList<>();
    /** Per-dependency import rules ({@code depId → ["include ...", ...]}). */
    public final Map<String, List<String>> importRules = new HashMap<>();
    /** Extension package names loaded outside the mixin pipeline. */
    public final List<String> extensions = new ArrayList<>();
    /** Declared language adapters ({@code adapterName → implementation class FQCN}). */
    public final Map<String, String> languageAdapters = new LinkedHashMap<>();
}
