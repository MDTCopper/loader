package copper.loader.mod;

import copper.loader.mod.adapter.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Registry of {@link LanguageAdapter}s available to loaded mods, exposed directly on
 * {@link Mods#adapters}.
 *
 * <p>Read operations ({@link #get(String)}, {@link #all()}) are public; registration is
 * package-private and driven by {@link Mods#init()}.</p>
 */
public class LanguageAdapters {
    private final Map<String, LanguageAdapter> adapters = new LinkedHashMap<>();
    private final Map<String, String> owners = new HashMap<>();

    LanguageAdapters() {
        adapters.put(LanguageAdapter.DEFAULT, LanguageAdapter.getDefault());
        owners.put(LanguageAdapter.DEFAULT, "loader");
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
     * Instantiates and registers a single {@link LanguageAdapter} declared by {@code mod}.
     */
    void register(Mod mod, String name, String className) {
        if (adapters.containsKey(name)) {
            throw new RuntimeException("duplicate language adapter '" + name
                    + "' declared by mod " + mod.id + " (already provided by " + owners.get(name) + ")");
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
            owners.put(name, mod.id);
        } catch (Throwable e) {
            throw new RuntimeException("failed to initialize language adapter '" + name
                    + "' from mod " + mod.id, e);
        }
    }
}
