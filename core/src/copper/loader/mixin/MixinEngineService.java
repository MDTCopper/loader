package copper.loader.mixin;

import copper.loader.container.*;
import copper.loader.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.launch.platform.container.*;
import org.spongepowered.asm.logging.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.*;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.util.*;
import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.util.*;

/**
 * Mixin service provider that integrates Copper's container system into the
 * SpongePowered Mixin framework.
 *
 * <p>Implements {@link IClassProvider}, {@link IClassBytecodeProvider}, and
 * {@link ITransformerProvider} to serve container-scoped bytecode and mixin configs
 * from in-memory {@code copper://} URIs through a single global Mixin engine.</p>
 */
@SuppressWarnings("deprecation")
public class MixinEngineService extends MixinServiceAbstract implements ITransformerProvider, IClassProvider, IClassBytecodeProvider {
    @Override
    public String getName() {
        return "Copper";
    }

    @Override
    public boolean isValid() {
        return true;
    }

    @Override
    public IClassProvider getClassProvider() {
        return this;
    }

    @Override
    public IClassBytecodeProvider getBytecodeProvider() {
        return this;
    }

    @Override
    public ITransformerProvider getTransformerProvider() {
        return this;
    }

    @Override
    public IClassTracker getClassTracker() {
        return null;
    }

    @Override
    public IMixinAuditTrail getAuditTrail() {
        return null;
    }

    @Override
    public String getScopeName(Object scope) {
        return scope instanceof Container c ? c.id : null;
    }

    @Override
    public String getSideName() {
        var game = copper.loader.Loader.game;
        return game != null && game.variant != null ? game.variant.sideName : "unknown";
    }

    @Override
    public Set<String> getActiveSides() {
        var game = copper.loader.Loader.game;
        return game != null && game.variant != null ? game.variant.activeSides : Collections.emptySet();
    }

    @Override
    protected ILogger createLogger(String name) {
        return new MixinEngineLogger(name);
    }

    @Override
    public Collection<String> getPlatformAgents() {
        return Collections.singletonList("org.spongepowered.asm.launch.platform.MixinPlatformAgentDefault");
    }

    @Override
    public IContainerHandle getPrimaryContainer() {
        return new ContainerHandleVirtual("Copper");
    }

    /**
     * Serves resources. Mixin configs stored in {@link MixinEngine#configs} are accessible
     * via {@code copper://<target>/<source>.json} URIs. All other resources are fetched from the classpath.
     */
    @Override
    public InputStream getResourceAsStream(String name) {
        if (name.startsWith("copper://") && name.endsWith(".json")) {
            String id = name.substring(9, name.length() - 5);
            String cfg = MixinEngine.configs.get(id);
            if (cfg != null)
                return new ByteArrayInputStream(cfg.getBytes(StandardCharsets.UTF_8));
            Log.warn("mixin", "failed to get config, id: " + id);
            return null;
        }
        return MixinEngine.class.getClassLoader().getResourceAsStream(name);
    }

    @Override
    public ClassNode getClassNode(String name) throws ClassNotFoundException {
        return getClassNode(name, true);
    }

    @Override
    public ClassNode getClassNode(String name, boolean runTransformers) throws ClassNotFoundException {
        return getClassNode(name, runTransformers, 0);
    }

    @Override
    public ScopedClassNode getScopedClassNode(String name, Object fromScope, boolean runTransformers, int readerFlags) throws ClassNotFoundException {
        Container scope = (Container) (fromScope != null ? fromScope : MixinScope.get());
        Container.AccessibleBytecode resolved = scope != null ? resolveBytecode(scope, name) : null;
        if (resolved == null || resolved.bytecode == null)
            throw new ClassNotFoundException(name);
        ClassReader reader = new ClassReader(resolved.bytecode);
        ClassNode node = new ClassNode();
        reader.accept(node, readerFlags);
        return new ScopedClassNode(node, resolved.container);
    }

    private static Container.AccessibleBytecode resolveBytecode(Container scope, String name) {
        if (name.startsWith("/"))
            name = name.substring(1);
        name = name.replace('/', '.');

        byte[] own = scope.getOwnBytecode(name, false);
        if (own != null)
            return new Container.AccessibleBytecode(scope, own);
        return scope.getAccessibleBytecode(name, false);
    }

    @Override
    public ClassNode getClassNode(String name, boolean runTransformers, int readerFlags) throws ClassNotFoundException {
        return getScopedClassNode(name, MixinScope.get(), runTransformers, readerFlags).node;
    }

    @Override
    public URL[] getClassPath() {
        return new URL[0];
    }

    @Override
    public Class<?> findClass(String name) throws ClassNotFoundException {
        return findClass(name, false);
    }

    @Override
    public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
        try {
            return Class.forName(name, initialize, MixinEngine.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            // a mixin's target class belongs to a container, not to the engine's own classpath;
            // the hot swap agent needs it to redefine the target when a mixin is reloaded
            Container active = (Container) MixinScope.get();
            if (active != null) {
                Class<?> clazz = active.loadOwnClass(name);
                if (clazz == null)
                    clazz = active.getAccessibleClass(name);
                if (clazz != null)
                    return clazz;
            } else {
                for (MixinContainer c : MixinEngine.registeredContainers) {
                    Class<?> clazz = c.loadOwnClass(name);
                    if (clazz != null)
                        return clazz;
                }
            }
            throw e;
        }
    }

    @Override
    public Class<?> findAgentClass(String name, boolean initialize) throws ClassNotFoundException {
        return Class.forName(name, initialize, MixinEngine.class.getClassLoader());
    }

    @Override
    public Collection<ITransformer> getTransformers() {
        return Collections.emptyList();
    }

    @Override
    public Collection<ITransformer> getDelegatedTransformers() {
        return Collections.emptyList();
    }

    @Override
    public void addTransformerExclusion(String name) {}

    // deprecated
    @Override
    public void wire(MixinEnvironment.Phase phase, IConsumer<MixinEnvironment.Phase> phaseConsumer) {
        MixinEngine.phaseConsumer = phaseConsumer;
        super.wire(phase, phaseConsumer);
    }

    /**
     * Captures the {@link IMixinTransformer} when the framework offers its internals.
     */
    @Override
    public void offer(IMixinInternal internal) {
        super.offer(internal);
        if (internal instanceof IMixinTransformerFactory factory) {
            if (MixinEngine.transformer == null)
                MixinEngine.transformer = factory.createTransformer();
        }
    }

    @Override
    public MixinEnvironment.CompatibilityLevel getMinCompatibilityLevel() {
        return MixinEnvironment.CompatibilityLevel.JAVA_17;
    }

    /**
     * Ceiling Mixin compares a mixin config's compatibility level against: a config raising the level
     * above it is logged as unsupported. Bumped together with the top of the supported Java range
     * ({@code javaVersionRange} in gradle.properties), currently 17-27.
     */
    @Override
    public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() {
        return MixinEnvironment.CompatibilityLevel.JAVA_27;
    }
}
