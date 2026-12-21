package copper.loader.mod;

import java.util.*;

/**
 * Describes a single entrypoint declaration in {@code copper.mod.json},
 * pairing the target {@link #value} with the {@link #adapter} name (default {@code "default"}).
 */
public final class EntrypointDescriptor {
    public static final String DEFAULT_ADAPTER = "default";

    /** Language adapter name used to instantiate {@link #value}. */
    public final String adapter;
    /** Raw entrypoint target string (e.g. {@code "author.mod.Compat"}). */
    public final String value;

    public EntrypointDescriptor(String value) {
        this(DEFAULT_ADAPTER, value);
    }

    public EntrypointDescriptor(String adapter, String value) {
        this.adapter = (adapter == null || adapter.isEmpty()) ? DEFAULT_ADAPTER : adapter;
        this.value = Objects.requireNonNull(value, "entrypoint value");
    }

    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (!(o instanceof EntrypointDescriptor))
            return false;
        EntrypointDescriptor other = (EntrypointDescriptor) o;
        return adapter.equals(other.adapter) && value.equals(other.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(adapter, value);
    }

    @Override
    public String toString() {
        return DEFAULT_ADAPTER.equals(adapter) ? value : adapter + ":" + value;
    }
}
