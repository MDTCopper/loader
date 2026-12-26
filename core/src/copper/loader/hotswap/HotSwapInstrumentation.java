package copper.loader.hotswap;

import copper.loader.func.*;
import java.lang.instrument.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.jar.*;

/**
 * Package-private {@link Instrumentation} proxy handed to SpongePowered's hot swap agent:
 * every registered transformer is wrapped by container policy, and removal unwraps back to
 * the instance registered with the JVM.
 */
class HotSwapInstrumentation implements Instrumentation {
    private Instrumentation target;
    private Func<ClassFileTransformer, ClassFileTransformer> wrapper;
    private Map<ClassFileTransformer, ClassFileTransformer> transformerWrapperMap;

    HotSwapInstrumentation(Instrumentation instrumentation, Func<ClassFileTransformer, ClassFileTransformer> wrapper) {
        target = instrumentation;
        this.wrapper = wrapper;
        transformerWrapperMap = new ConcurrentHashMap<>();
    }

    @Override
    public void addTransformer(ClassFileTransformer transformer, boolean canRetransform) {
        var wrapped = wrapper.get(transformer);
        transformerWrapperMap.put(transformer, wrapped);
        target.addTransformer(wrapped, canRetransform);
    }

    @Override
    public void addTransformer(ClassFileTransformer transformer) {
        addTransformer(transformer, false);
    }

    @Override
    public boolean removeTransformer(ClassFileTransformer transformer) {
        ClassFileTransformer wrapped = transformerWrapperMap.get(transformer);
        boolean success = wrapped != null && target.removeTransformer(wrapped);
        if (success)
            transformerWrapperMap.remove(transformer);
        return success;
    }

    @Override
    public boolean isRetransformClassesSupported() {
        return target.isRetransformClassesSupported();
    }

    @Override
    public void retransformClasses(Class<?>... classes) throws UnmodifiableClassException {
        target.retransformClasses(classes);
    }

    @Override
    public boolean isRedefineClassesSupported() {
        return target.isRedefineClassesSupported();
    }

    @Override
    public void redefineClasses(ClassDefinition... definitions) throws ClassNotFoundException, UnmodifiableClassException {
        target.redefineClasses(definitions);
    }

    @Override
    public boolean isModifiableClass(Class<?> theClass) {
        return target.isModifiableClass(theClass);
    }

    @Override
    public Class[] getAllLoadedClasses() {
        return target.getAllLoadedClasses();
    }

    @Override
    public Class[] getInitiatedClasses(ClassLoader loader) {
        return target.getInitiatedClasses(loader);
    }

    @Override
    public long getObjectSize(Object objectToSize) {
        return target.getObjectSize(objectToSize);
    }

    @Override
    public void appendToBootstrapClassLoaderSearch(JarFile jarfile) {
        target.appendToBootstrapClassLoaderSearch(jarfile);
    }

    @Override
    public void appendToSystemClassLoaderSearch(JarFile jarfile) {
        target.appendToSystemClassLoaderSearch(jarfile);
    }

    @Override
    public boolean isNativeMethodPrefixSupported() {
        return target.isNativeMethodPrefixSupported();
    }

    @Override
    public void setNativeMethodPrefix(ClassFileTransformer transformer, String prefix) {
        target.setNativeMethodPrefix(transformer, prefix);
    }

    @Override
    public void redefineModule(Module module, Set<Module> extraReads, Map<String, Set<Module>> extraExports, Map<String, Set<Module>> extraOpens, Set<Class<?>> extraUses, Map<Class<?>, List<Class<?>>> extraProvides) {
        target.redefineModule(module, extraReads, extraExports, extraOpens, extraUses, extraProvides);
    }

    @Override
    public boolean isModifiableModule(Module module) {
        return target.isModifiableModule(module);
    }
}
