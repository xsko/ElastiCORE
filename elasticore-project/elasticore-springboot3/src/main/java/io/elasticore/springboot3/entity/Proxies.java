package io.elasticore.springboot3.entity;

import java.lang.reflect.Method;

/**
 * The object behind a lazy proxy, for generated domain code that must not
 * name the ORM.
 *
 * A member's removal check reads its root, which may still be a proxy whose
 * own fields are empty - Kotlin's final property getters are not intercepted.
 * Hibernate unwraps it; this reaches Hibernate without the domain class
 * importing it, so a domain whose mapping is in orm.xml names no persistence
 * technology at all. Without Hibernate on the classpath the object is
 * returned as it is.
 */
public final class Proxies {

    private static final Method UNPROXY = find("unproxy", Object.class, Class.class);

    private static final Method INITIALIZED = find("isInitialized", Object.class);

    private static final Method INITIALIZER = initializer();

    private Proxies() {
    }

    private static Method find(String name, Class<?>... parameters) {
        try {
            return Class.forName("org.hibernate.Hibernate").getMethod(name, parameters);
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    private static Method initializer() {
        try {
            return Class.forName("org.hibernate.proxy.HibernateProxy").getMethod("getHibernateLazyInitializer");
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    /** The key a proxy holds, also one that has looked for its row in vain and answers nothing else; null for no proxy. */
    public static Object keyOf(Object candidate) {
        if (INITIALIZER == null || !INITIALIZER.getDeclaringClass().isInstance(candidate)) return null;
        try {
            Object initializer = INITIALIZER.invoke(candidate);
            return Class.forName("org.hibernate.proxy.LazyInitializer")
                    .getMethod("getInternalIdentifier")
                    .invoke(initializer);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** The real object, as the given type. */
    public static <T> T real(Object candidate, Class<T> type) {
        if (candidate == null) return null;
        if (UNPROXY == null) return type.cast(candidate);
        try {
            return type.cast(UNPROXY.invoke(null, candidate, type));
        } catch (ReflectiveOperationException e) {
            return type.cast(candidate);
        }
    }

    /** Whether the object stands for a row that is not read from the database yet; only its key is there. */
    public static boolean isUnread(Object candidate) {
        if (candidate == null || INITIALIZED == null) return false;
        try {
            return Boolean.FALSE.equals(INITIALIZED.invoke(null, candidate));
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }
}
