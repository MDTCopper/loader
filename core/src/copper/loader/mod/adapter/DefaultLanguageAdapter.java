package copper.loader.mod.adapter;

import copper.loader.mod.*;
import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Built-in {@code "default"} {@link LanguageAdapter} for standard Java declarations.
 *
 * <p>Supported formats:
 * <ul>
 *   <li>{@code pkg.ClassName} — instantiates via zero-arg constructor; class must be assignable to {@code type}.</li>
 *   <li>{@code pkg.ClassName::FIELD} — reads a static field whose value is an instance of {@code type}.</li>
 *   <li>{@code pkg.ClassName::method} — binds a static method to a functional interface {@code type},
 *       or invokes a zero-arg static factory method returning an instance of {@code type}.</li>
 * </ul></p>
 */
public final class DefaultLanguageAdapter implements LanguageAdapter {
    public static final DefaultLanguageAdapter INSTANCE = new DefaultLanguageAdapter();

    private DefaultLanguageAdapter() {}

    @Override
    public <T> T create(Mod mod, String value, Class<T> type) throws LanguageAdapterException {
        if (mod == null || mod.container == null)
            throw new LanguageAdapterException("Mod container is not initialized");
        if (value == null || value.isEmpty())
            throw new LanguageAdapterException("Empty target declaration");

        int sep = value.indexOf("::");
        String className = sep < 0 ? value : value.substring(0, sep);
        String memberName = sep < 0 ? null : value.substring(sep + 2);

        if (sep >= 0 && (className.isEmpty() || memberName.isEmpty() || memberName.contains("::")))
            throw new LanguageAdapterException("Invalid member reference: " + value);

        Class<?> clazz;
        try {
            clazz = mod.container.loadOwnClass(className);
        } catch (Throwable t) {
            throw new LanguageAdapterException("Failed to load class " + className, t);
        }
        if (clazz == null)
            throw new LanguageAdapterException("Class not found: " + className);

        if (memberName == null)
            return instantiateClass(clazz, type);
        return resolveMember(value, clazz, memberName, type);
    }

    private static <T> T instantiateClass(Class<?> clazz, Class<T> type) {
        if (!type.isAssignableFrom(clazz)) {
            throw new LanguageAdapterException(
                    "Class " + clazz.getName() + " does not implement " + type.getName());
        }
        try {
            Constructor<?> ctor = clazz.getDeclaredConstructor();
            if (Modifier.isPrivate(ctor.getModifiers())) {
                throw new LanguageAdapterException(
                        "Constructor of " + clazz.getName() + " is private (use '::INSTANCE' or a custom LanguageAdapter)");
            }
            if (!Modifier.isPublic(ctor.getModifiers()) || !Modifier.isPublic(clazz.getModifiers()))
                ctor.setAccessible(true);
            return type.cast(ctor.newInstance());
        } catch (LanguageAdapterException e) {
            throw e;
        } catch (NoSuchMethodException e) {
            throw new LanguageAdapterException(
                    "Class " + clazz.getName() + " has no zero-argument constructor", e);
        } catch (InvocationTargetException e) {
            throw new LanguageAdapterException(
                    "Constructor of " + clazz.getName() + " threw an exception", e.getCause());
        } catch (Throwable t) {
            throw new LanguageAdapterException(
                    "Failed to instantiate " + clazz.getName(), t);
        }
    }

    private static <T> T resolveMember(String definition, Class<?> clazz, String memberName, Class<T> type) {
        // 1. Check static field first.
        try {
            Field field = clazz.getDeclaredField(memberName);
            if (Modifier.isStatic(field.getModifiers())) {
                if (!Modifier.isPublic(field.getModifiers()) || !Modifier.isPublic(clazz.getModifiers()))
                    field.setAccessible(true);
                Object value = field.get(null);
                if (value == null)
                    throw new LanguageAdapterException("Static field " + definition + " is null");
                if (!type.isInstance(value)) {
                    throw new LanguageAdapterException(
                            "Static field " + definition + " of type " + value.getClass().getName()
                                    + " is not assignable to " + type.getName());
                }
                return type.cast(value);
            }
        } catch (NoSuchFieldException ignored) {
            // Fall through to static method lookup.
        } catch (LanguageAdapterException e) {
            throw e;
        } catch (Throwable t) {
            throw new LanguageAdapterException("Failed to read static field " + definition, t);
        }

        // 2. Collect static methods matching memberName.
        List<Method> staticMethods = new ArrayList<>();
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(memberName) && Modifier.isStatic(m.getModifiers()))
                staticMethods.add(m);
        }
        if (staticMethods.isEmpty()) {
            throw new LanguageAdapterException(
                    "No static field or static method named '" + memberName + "' found on " + clazz.getName());
        }

        // 2a. If target type is a functional interface, adapt a matching static method.
        Method sam = findSingleAbstractMethod(type);
        if (sam != null) {
            Method matched = null;
            for (Method candidate : staticMethods) {
                if (Arrays.equals(candidate.getParameterTypes(), sam.getParameterTypes())
                        && isReturnCompatible(candidate.getReturnType(), sam.getReturnType())) {
                    matched = candidate;
                    break;
                }
            }
            if (matched != null) {
                try {
                    if (!Modifier.isPublic(matched.getModifiers()) || !Modifier.isPublic(clazz.getModifiers()))
                        matched.setAccessible(true);
                    MethodHandle handle = MethodHandles.lookup().unreflect(matched);
                    return MethodHandleProxies.asInterfaceInstance(type, handle);
                } catch (Throwable t) {
                    throw new LanguageAdapterException(
                            "Failed to adapt static method " + definition + " to " + type.getName(), t);
                }
            }
        }

        // 2b. Otherwise try a zero-arg static factory method returning an instance of type.
        for (Method candidate : staticMethods) {
            if (candidate.getParameterCount() == 0 && type.isAssignableFrom(candidate.getReturnType())) {
                try {
                    if (!Modifier.isPublic(candidate.getModifiers()) || !Modifier.isPublic(clazz.getModifiers()))
                        candidate.setAccessible(true);
                    Object value = candidate.invoke(null);
                    if (value == null)
                        throw new LanguageAdapterException("Static factory " + definition + " returned null");
                    return type.cast(value);
                } catch (InvocationTargetException e) {
                    throw new LanguageAdapterException(
                            "Static factory " + definition + " threw an exception", e.getCause());
                } catch (LanguageAdapterException e) {
                    throw e;
                } catch (Throwable t) {
                    throw new LanguageAdapterException(
                            "Failed to invoke static factory " + definition, t);
                }
            }
        }

        throw new LanguageAdapterException(
                "Static method " + definition + " is incompatible with " + type.getName());
    }

    private static Method findSingleAbstractMethod(Class<?> type) {
        if (!type.isInterface())
            return null;
        Method sam = null;
        for (Method m : type.getMethods()) {
            if (!Modifier.isAbstract(m.getModifiers()))
                continue;
            if (isObjectMethod(m))
                continue;
            if (sam != null)
                return null;
            sam = m;
        }
        return sam;
    }

    private static boolean isObjectMethod(Method m) {
        String name = m.getName();
        int params = m.getParameterCount();
        if ("toString".equals(name) && params == 0)
            return true;
        if ("hashCode".equals(name) && params == 0)
            return true;
        return "equals".equals(name) && params == 1 && m.getParameterTypes()[0] == Object.class;
    }

    private static boolean isReturnCompatible(Class<?> actual, Class<?> expected) {
        if (expected == void.class)
            return true;
        return expected.isAssignableFrom(actual);
    }
}
