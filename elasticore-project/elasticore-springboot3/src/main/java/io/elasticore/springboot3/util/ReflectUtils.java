package io.elasticore.springboot3.util;

import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Modifier;
import java.util.*;


/**
 * Utility class for handling reflection-related operations.
 * <p>
 * Provides optimized access to class fields with caching for better performance.
 * Field name lookups are case-insensitive.
 * </p>
 */
public class ReflectUtils {

    /**
     * The fields of each class by their lower-case name, its own before those of the classes it extends, read once, and
     * gone with the class itself. A constant is no field to fill.
     */
    private static final ClassValue<Map<String, Field>> FIELDS = new ClassValue<>() {
        @Override
        protected Map<String, Field> computeValue(Class<?> c) {
            Map<String, Field> fields = new HashMap<>();
            for (Class<?> type = c; type != null; type = type.getSuperclass()) {
                for (Field f : type.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        fields.putIfAbsent(f.getName().toLowerCase(Locale.ROOT), f);
                    } catch (InaccessibleObjectException closed) {
                        // A module that is not open: the field cannot be read or set, so it is none.
                    }
                }
            }
            return fields;
        }
    };

    /**
     * Retrieves a {@link Field} object for the given class and field name.
     * <p>
     * The lookup is case-insensitive. Fields are cached after the first lookup
     * to avoid repeated reflection overhead.
     * </p>
     *
     * @param c     the class to retrieve the field from
     * @param fieldName the name of the field (case-insensitive)
     * @return the {@link Field} object, or {@code null} if not found
     */
    public static Field getField(Class c, String fieldName) {
        return FIELDS.get(c).get(fieldName.toLowerCase(Locale.ROOT));
    }

    /**
     * The fields of a class, its own before those of the classes it extends, by their names as they are written and
     * without constants. Those of a class of the JDK it extends are none of the DTO's.
     */
    public static Collection<Field> fieldsOf(Class<?> c) {
        Map<String, Field> fields = new LinkedHashMap<>();
        for (Class<?> type = c; type != null; type = type.getSuperclass()) {
            if (type != c && type.getName().startsWith("java.")) break;
            for (Field f : type.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
                if (fields.putIfAbsent(f.getName(), f) == null) f.setAccessible(true);
            }
        }
        return fields.values();
    }

}
