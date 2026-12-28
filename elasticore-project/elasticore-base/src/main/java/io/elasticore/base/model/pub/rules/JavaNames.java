package io.elasticore.base.model.pub.rules;

import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The names Java has in scope by itself (java.lang) or by the wildcard the generated files have (java.util). */
public final class JavaNames {

    private JavaNames() {}

    private static final Map<String, String> KNOWN = new ConcurrentHashMap<String, String>();

    /** The type of java.lang or java.util of this simple name, or null. */
    public static String of(String simpleName) {
        String known = KNOWN.computeIfAbsent(simpleName, JavaNames::lookedUp);
        return known.isEmpty() ? null : known;
    }

    private static String lookedUp(String simpleName) {
        for (String pkg : new String[] {"java.lang.", "java.util."}) {
            try {
                Class<?> type = Class.forName(pkg + simpleName, false, null);
                if (Modifier.isPublic(type.getModifiers())) return pkg + simpleName;
            } catch (ClassNotFoundException | LinkageError none) {
                // Not one of these.
            }
        }
        return "";
    }
}
