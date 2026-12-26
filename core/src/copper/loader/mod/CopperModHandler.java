package copper.loader.mod;

import copper.loader.mod.adapter.*;
import copper.loader.mod.meta.*;
import copper.loader.util.*;
import java.lang.reflect.*;
import java.nio.charset.*;

/**
 * {@link ModHandler} for Copper-native mods ({@code copper.mod.json} / {@code copper.mod.hjson}).
 */
final class CopperModHandler extends ModHandler {
    static final CopperModHandler INSTANCE = new CopperModHandler();

    private CopperModHandler() {
        super(Mod.Type.COPPER);
    }

    @Override
    protected void readMeta(Mod mod, ModLoadMeta loadMeta) {
        try {
            byte[] metaContent = mod.container.resource.get("copper.mod.json");
            if (metaContent == null)
                metaContent = mod.container.resource.get("copper.mod.hjson");
            if (metaContent == null)
                throw new RuntimeException("failed to find mod meta file in mod jar");
            String metaJson = new String(metaContent, StandardCharsets.UTF_8);
            Jval meta = Jval.read(metaJson);

            MetaReaders.read(mod, loadMeta, meta);
        } catch (Throwable e) {
            throw new RuntimeException("failed to load mod meta: " + mod.file.getName(), e);
        }
    }

    @Override
    void bootstrap(Mod mod) {
        try {
            int sep = mod.main.indexOf("::");
            String className = sep < 0 ? mod.main : mod.main.substring(0, sep);
            Class<?> mainClass = mod.container.loadPublicOwnClass(className);
            if (mainClass == null) {
                if (LanguageAdapter.DEFAULT.equals(mod.mainAdapter))
                    throw new RuntimeException("main class is not found: " + className);
                return;
            }
            Method init = mainClass.getMethod("bootstrap");
            int modifiers = init.getModifiers();
            if (Modifier.isStatic(modifiers) && Modifier.isPublic(modifiers))
                init.invoke(null);
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable e) {
            throw new RuntimeException("failed to bootstrap mod: " + mod.id, e);
        }
    }

    @Override
    void load(Mod mod, LanguageAdapters adapters) {
        if (mod.instance != null)
            return;
        try {
            String adapterName = (mod.mainAdapter == null || mod.mainAdapter.isEmpty())
                    ? LanguageAdapter.DEFAULT
                    : mod.mainAdapter;
            LanguageAdapter adapter = adapters.get(adapterName);
            if (adapter == null)
                throw new RuntimeException("unknown language adapter for main class: " + adapterName);
            mod.instance = adapter.create(mod, mod.main, Object.class);
            if (mod.instance == null)
                throw new RuntimeException("language adapter '" + adapterName + "' returned null for main: " + mod.main);
        } catch (Throwable e) {
            throw new RuntimeException("failed to load mod: " + mod.id, e);
        }
    }
}
