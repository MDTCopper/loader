package copper.loader.mod.entrypoint;

import copper.loader.func.*;
import copper.loader.mod.*;
import copper.loader.mod.adapter.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Resolves, instantiates, caches, and invokes mod entrypoints declared in {@code copper.mod.json}
 * using the configured {@link LanguageAdapters}, exposed directly on {@link Mods#entrypoints}.
 */
public class Entrypoints {
    private final List<Mod> orderedMods;
    private final LanguageAdapters adapters;
    private final Map<CacheKey, Object> instanceCache = new ConcurrentHashMap<>();

    public Entrypoints(List<Mod> orderedMods, LanguageAdapters adapters) {
        this.orderedMods = Objects.requireNonNull(orderedMods, "orderedMods");
        this.adapters = Objects.requireNonNull(adapters, "adapters");
    }

    /**
     * Returns whether any loaded mod declares an entrypoint under {@code key},
     * without loading or instantiating any entrypoint classes.
     */
    public boolean has(String key) {
        if (key == null || key.isEmpty())
            return false;
        for (Mod mod : orderedMods) {
            List<EntrypointDescriptor> defs = mod.entrypoints.get(key);
            if (defs != null && !defs.isEmpty())
                return true;
        }
        return false;
    }

    /**
     * Returns all entrypoint containers declared under {@code key} in mod load order.
     * Entrypoint instances are created lazily on {@link EntrypointContainer#getEntrypoint()}.
     */
    public <T> List<EntrypointContainer<T>> getContainers(String key, Class<T> type) {
        Objects.requireNonNull(key, "entrypoint key");
        Objects.requireNonNull(type, "entrypoint type");
        List<EntrypointContainer<T>> result = new ArrayList<>();
        for (Mod mod : orderedMods) {
            List<EntrypointDescriptor> defs = mod.entrypoints.get(key);
            if (defs == null || defs.isEmpty())
                continue;
            for (EntrypointDescriptor desc : defs) {
                result.add(new LazyEntrypointContainer<>(mod, key, desc, type));
            }
        }
        return result;
    }

    /**
     * Returns all instantiated entrypoints declared under {@code key} in mod load order.
     */
    public <T> List<T> get(String key, Class<T> type) {
        List<EntrypointContainer<T>> containers = getContainers(key, type);
        List<T> result = new ArrayList<>(containers.size());
        for (EntrypointContainer<T> container : containers) {
            result.add(container.getEntrypoint());
        }
        return result;
    }

    /**
     * Invokes {@code invoker} for every entrypoint declared under {@code key} in mod load order.
     */
    public <T> void invoke(String key, Class<T> type, Cons<T> invoker) {
        Objects.requireNonNull(invoker, "entrypoint invoker");
        List<EntrypointContainer<T>> containers = getContainers(key, type);
        EntrypointException failure = null;
        for (EntrypointContainer<T> container : containers) {
            try {
                invoker.get(container.getEntrypoint());
            } catch (Throwable t) {
                EntrypointException wrapped = (t instanceof EntrypointException)
                        ? (EntrypointException) t
                        : new EntrypointException(key, container.getProvider().id, "Invocation failed", t);
                if (failure == null) {
                    failure = wrapped;
                } else {
                    failure.addSuppressed(wrapped);
                }
            }
        }
        if (failure != null)
            throw failure;
    }

    private <T> T resolveOrCreate(Mod mod, String key, EntrypointDescriptor descriptor, Class<T> type) {
        CacheKey cacheKey = new CacheKey(mod.id, descriptor.adapter, descriptor.value, type);
        Object cached = instanceCache.get(cacheKey);
        if (cached != null)
            return type.cast(cached);

        T created = instantiate(mod, key, descriptor, type);
        Object existing = instanceCache.putIfAbsent(cacheKey, created);
        return type.cast(existing != null ? existing : created);
    }

    private <T> T instantiate(Mod mod, String key, EntrypointDescriptor descriptor, Class<T> type) {
        LanguageAdapter adapter = adapters.get(descriptor.adapter);
        if (adapter == null) {
            throw new EntrypointException(key, mod.id,
                    "Unknown language adapter '" + descriptor.adapter + "'");
        }
        try {
            T instance = adapter.create(mod, descriptor.value, type);
            if (instance == null) {
                throw new EntrypointException(key, mod.id,
                        "Language adapter '" + descriptor.adapter + "' returned null for " + descriptor.value);
            }
            if (!type.isInstance(instance)) {
                throw new EntrypointException(key, mod.id,
                        "Language adapter '" + descriptor.adapter + "' returned incompatible instance of type "
                                + instance.getClass().getName() + " (expected " + type.getName() + ")");
            }
            return instance;
        } catch (EntrypointException e) {
            throw e;
        } catch (Throwable t) {
            throw new EntrypointException(key, mod.id,
                    "Failed to create entrypoint via adapter '" + descriptor.adapter + "': " + t.getMessage(), t);
        }
    }

    private final class LazyEntrypointContainer<T> implements EntrypointContainer<T> {
        private final Mod provider;
        private final String key;
        private final EntrypointDescriptor descriptor;
        private final Class<T> type;
        private volatile T cached;

        LazyEntrypointContainer(Mod provider, String key, EntrypointDescriptor descriptor, Class<T> type) {
            this.provider = provider;
            this.key = key;
            this.descriptor = descriptor;
            this.type = type;
        }

        @Override
        public T getEntrypoint() {
            T val = cached;
            if (val == null) {
                val = resolveOrCreate(provider, key, descriptor, type);
                cached = val;
            }
            return val;
        }

        @Override
        public Mod getProvider() {
            return provider;
        }

        @Override
        public String getDefinition() {
            return descriptor.value;
        }

        @Override
        public String getAdapter() {
            return descriptor.adapter;
        }
    }

    private record CacheKey(String modId, String adapter, String value, Class<?> type) {}
}
