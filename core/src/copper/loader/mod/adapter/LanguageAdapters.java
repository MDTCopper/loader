package copper.loader.mod.adapter;

import copper.loader.mod.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Registry of {@link LanguageAdapter}s available to loaded mods, exposed directly on
 * {@link Mods#adapters}.
 */
public class LanguageAdapters {
    private final Map<String, LanguageAdapter> adapters = new LinkedHashMap<>();

    public LanguageAdapters() {
        adapters.put(LanguageAdapter.DEFAULT, LanguageAdapter.getDefault());
    }

    /**
     * Looks up a registered {@link LanguageAdapter} by name (e.g. {@code "default"}, {@code "kotlin"}).
     */
    public LanguageAdapter get(String name) {
        if (name == null || name.isEmpty())
            return LanguageAdapter.getDefault();
        return adapters.get(name);
    }

    /**
     * Returns an unmodifiable view of all registered language adapters.
     */
    public Map<String, LanguageAdapter> all() {
        return Collections.unmodifiableMap(adapters);
    }

    /**
     * Instantiates and registers all {@link LanguageAdapter}s declared by mods during {@link Mods#init()}.
     */
    public void registerAll(List<Mod> orderedMods, Map<Mod, ModLoadMeta> loadMetas) {
        Map<String, String> ownerMap = new HashMap<>();
        ownerMap.put(LanguageAdapter.DEFAULT, "loader");

        for (Mod mod : orderedMods) {
            ModLoadMeta meta = loadMetas.get(mod);
            if (meta == null || meta.languageAdapters.isEmpty())
                continue;
            for (var entry : meta.languageAdapters.entrySet()) {
                String name = entry.getKey();
                String className = entry.getValue();
                if (adapters.containsKey(name)) {
                    throw new RuntimeException("duplicate language adapter '" + name
                            + "' declared by mod " + mod.id + " (already provided by " + ownerMap.get(name) + ")");
                }
                try {
                    Class<?> clazz = mod.container.loadOwnClass(className);
                    if (clazz == null)
                        throw new RuntimeException("language adapter class not found: " + className);
                    if (!LanguageAdapter.class.isAssignableFrom(clazz)) {
                        throw new RuntimeException("language adapter class " + className
                                + " does not implement " + LanguageAdapter.class.getName());
                    }
                    Constructor<?> ctor = clazz.getDeclaredConstructor();
                    if (!Modifier.isPublic(ctor.getModifiers()) || !Modifier.isPublic(clazz.getModifiers()))
                        ctor.setAccessible(true);
                    LanguageAdapter adapter = (LanguageAdapter) ctor.newInstance();
                    adapters.put(name, adapter);
                    ownerMap.put(name, mod.id);
                } catch (Throwable e) {
                    throw new RuntimeException("failed to initialize language adapter '" + name
                            + "' from mod " + mod.id, e);
                }
            }
        }
    }
}
