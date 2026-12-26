package copper.loader.mod.entrypoint;

import copper.loader.mod.adapter.*;
import java.util.*;

/**
 * Describes a single entrypoint declaration in {@code copper.mod.json},
 * pairing the target {@link #value} with the {@link #adapter} name (default {@code "default"}).
 */
public final class EntrypointDescriptor {
    /** Language adapter name used to instantiate {@link #value}. */
    public final String adapter;
    /** Raw entrypoint target string (e.g. {@code "author.mod.Compat"}). */
    public final String value;

    public EntrypointDescriptor(String value) {
        this(LanguageAdapter.DEFAULT, value);
    }

    public EntrypointDescriptor(String adapter, String value) {
        this.adapter = (adapter == null || adapter.isEmpty()) ? LanguageAdapter.DEFAULT : adapter;
        this.value = Objects.requireNonNull(value, "entrypoint value");
    }

    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (!(o instanceof EntrypointDescriptor other))
            return false;
        return adapter.equals(other.adapter) && value.equals(other.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(adapter, value);
    }

    @Override
    public String toString() {
        return LanguageAdapter.DEFAULT.equals(adapter) ? value : adapter + ":" + value;
    }
}
