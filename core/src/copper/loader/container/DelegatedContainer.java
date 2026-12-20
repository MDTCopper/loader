package copper.loader.container;

import copper.loader.container.resource.*;

/**
 * A container that delegates class loading and resource lookup to an existing {@link ClassLoader}.
 */
public class DelegatedContainer extends Container {
    protected ClassLoader loader;

    public DelegatedContainer(ClassLoader target) {
        loader = target;
        resource.resources.add(new ClassPathResource(target));
    }

    @Override
    public Class<?> loadOwnClass(String name) {
        try {
            return loader.loadClass(name);
        } catch (Throwable e) {
            return null;
        }
    }

    @Override
    public ClassLoader getClassLoader() {
        return loader;
    }
}
