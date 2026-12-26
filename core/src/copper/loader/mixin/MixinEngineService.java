package copper.loader.mixin;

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
import java.util.*;

/**
 * Mixin service provider that integrates Copper into the SpongePowered Mixin framework.
 *
 * <p>Implements {@link IClassProvider}, {@link IClassBytecodeProvider}, and
 * {@link ITransformerProvider} to serve scoped bytecode through a single global Mixin engine.</p>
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
        return Collections.emptyList();
    }

    @Override
    public IContainerHandle getPrimaryContainer() {
        return new ContainerHandleVirtual("Copper");
    }

    @Override
    public InputStream getResourceAsStream(String name) {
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
    public ClassNode getClassNode(String name, boolean runTransformers, int readerFlags) throws ClassNotFoundException {
        IMixinScope scope = MixinScope.get();
        if (scope == null)
            throw new ClassNotFoundException(name);
        try {
            return getScopedClassNode(name, scope, runTransformers, readerFlags).node;
        } catch (IOException e) {
            throw new ClassNotFoundException(name, e);
        }
    }

    @Override
    public ScopedClassNode getScopedClassNode(String name, IMixinScope fromScope, boolean runTransformers, int readerFlags)
            throws ClassNotFoundException, IOException {
        if (fromScope instanceof MixinScopeProvider provider) {
            String dotName = name.replace('/', '.');
            MixinScopeProvider.ScopedBytecode resolved = provider.resolveBytecode(dotName);
            if (resolved != null && resolved.bytecode() != null) {
                ClassNode node = new ClassNode();
                new ClassReader(resolved.bytecode()).accept(node, readerFlags);
                return new ScopedClassNode(node, resolved.scope());
            }
        }
        throw new ClassNotFoundException(name);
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
        return findClass(name, MixinScope.get(), initialize);
    }

    @Override
    public Class<?> findClass(String name, IMixinScope scope, boolean initialize) throws ClassNotFoundException {
        try {
            return Class.forName(name, initialize, MixinEngine.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            // a mixin's target class belongs to a scope, not to the engine's own classpath;
            // the hot swap agent needs it to redefine the target when a mixin is reloaded
            IMixinScope active = scope != null ? scope : MixinScope.get();
            if (active instanceof MixinScopeProvider provider) {
                Class<?> clazz = provider.findClass(name);
                if (clazz != null)
                    return clazz;
            } else {
                for (IMixinScope registered : MixinEngine.registeredScopes) {
                    if (registered instanceof MixinScopeProvider provider) {
                        Class<?> clazz = provider.findOwnClass(name);
                        if (clazz != null)
                            return clazz;
                    }
                }
            }
            throw e;
        }
    }

    @Override
    public Class<?> findPluginClass(String name, boolean initialize) throws ClassNotFoundException {
        return findPluginClass(name, MixinScope.get(), initialize);
    }

    @Override
    public Class<?> findPluginClass(String name, IMixinScope scope, boolean initialize) throws ClassNotFoundException {
        try {
            return Class.forName(name, initialize, MixinEngine.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            IMixinScope active = scope != null ? scope : MixinScope.get();
            if (active instanceof MixinScopeProvider provider) {
                Class<?> clazz = provider.findPluginClass(name);
                if (clazz != null) {
                    if (initialize)
                        Class.forName(name, true, clazz.getClassLoader());
                    return clazz;
                }
            } else {
                for (IMixinScope registered : MixinEngine.registeredScopes) {
                    if (registered instanceof MixinScopeProvider provider) {
                        Class<?> clazz = provider.findPluginClass(name);
                        if (clazz != null) {
                            if (initialize)
                                Class.forName(name, true, clazz.getClassLoader());
                            return clazz;
                        }
                    }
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
