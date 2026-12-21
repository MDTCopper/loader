package copper.loader.mod;

import copper.loader.func.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/**
 * Resolves, instantiates, caches, and invokes mod entrypoints declared in {@code copper.mod.json}
 * using the configured {@link LanguageAdapter}s.
 */
class EntrypointManager {
    private final Function<String, LanguageAdapter> adapterLookup;
    private final Map<CacheKey, Object> instanceCache = new ConcurrentHashMap<>();

    EntrypointManager(Function<String, LanguageAdapter> adapterLookup) {
        this.adapterLookup = Objects.requireNonNull(adapterLookup, "adapterLookup");
    }

    boolean hasEntrypoints(List<Mod> orderedMods, String key) {
        if (key == null || key.isEmpty())
            return false;
        for (Mod mod : orderedMods) {
            List<EntrypointDescriptor> defs = mod.entrypoints.get(key);
            if (defs != null && !defs.isEmpty())
                return true;
        }
        return false;
    }

    <T> List<EntrypointContainer<T>> getEntrypointContainers(List<Mod> orderedMods, String key, Class<T> type) {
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

    <T> List<T> getEntrypoints(List<Mod> orderedMods, String key, Class<T> type) {
        List<EntrypointContainer<T>> containers = getEntrypointContainers(orderedMods, key, type);
        List<T> result = new ArrayList<>(containers.size());
        for (EntrypointContainer<T> container : containers) {
            result.add(container.getEntrypoint());
        }
        return result;
    }

    <T> void invokeEntrypoints(List<Mod> orderedMods, String key, Class<T> type, Cons<T> invoker) {
        Objects.requireNonNull(invoker, "entrypoint invoker");
        List<EntrypointContainer<T>> containers = getEntrypointContainers(orderedMods, key, type);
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
        LanguageAdapter adapter = adapterLookup.apply(descriptor.adapter);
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

    private static final class CacheKey {
        final String modId;
        final String adapter;
        final String value;
        final Class<?> type;

        CacheKey(String modId, String adapter, String value, Class<?> type) {
            this.modId = modId;
            this.adapter = adapter;
            this.value = value;
            this.type = type;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o)
                return true;
            if (!(o instanceof CacheKey))
                return false;
            CacheKey other = (CacheKey) o;
            return Objects.equals(modId, other.modId)
                    && Objects.equals(adapter, other.adapter)
                    && Objects.equals(value, other.value)
                    && type == other.type;
        }

        @Override
        public int hashCode() {
            return Objects.hash(modId, adapter, value, type);
        }
    }
}
