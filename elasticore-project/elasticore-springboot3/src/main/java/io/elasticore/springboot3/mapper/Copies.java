package io.elasticore.springboot3.mapper;

import io.elasticore.springboot3.entity.Proxies;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A value object with its own content, for the mapper to hand to the other side: a DTO that holds the value itself would
 * share the row's lists with it. Hibernate's own collection would then be read when the answer is written - after the
 * transaction, where a lazy one fails - and a list the application changes in one would change in the other.
 *
 * <p>The values in it that hold lists themselves are named by the generated code. Anything else is what it was: an
 * entity the value refers to is no part of it. One that is read when it is asked for is read here, though, for the same
 * reason as a list: the copy has the entity itself and not Hibernate's stand-in.
 */
public final class Copies {

    /** What there is to copy in a class, worked out once and let go with the class. */
    private static final ClassValue<List<Field>> FIELDS = new ClassValue<>() {
        @Override
        protected List<Field> computeValue(Class<?> type) {
            List<Field> fields = new ArrayList<>();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    fields.add(f);
                }
            }
            return fields;
        }
    };

    private Copies() {}

    /** The value again, with lists and arrays of its own, and so the values in it at the paths given; null for null. */
    @SuppressWarnings("unchecked") // a copy is of the same class
    public static <T> T of(T value, String... paths) {
        return value == null ? null : (T) again(value, "", List.of(paths));
    }

    /** What the value has at the path: {@code geo.marks}, of a list each entry. */
    private static Object copy(Object value, String path, List<String> paths) {
        if (value instanceof Set<?> set) {
            Set<Object> copy = new LinkedHashSet<>();
            for (Object item : set) copy.add(copy(item, path, paths));
            return copy;
        }
        if (value instanceof Collection<?> items) {
            List<Object> copy = new ArrayList<>(items.size());
            for (Object item : items) copy.add(copy(item, path, paths));
            return copy;
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((key, item) -> copy.put(key, copy(item, path, paths)));
            return copy;
        }
        if (value != null && value.getClass().isArray()) {
            int length = Array.getLength(value);
            Object copy = Array.newInstance(value.getClass().getComponentType(), length);
            System.arraycopy(value, 0, copy, 0, length);
            return copy;
        }
        return value != null && paths.contains(path)
                ? again(value, path + ".", paths)
                : Proxies.real(value, Object.class);
    }

    private static Object again(Object value, String at, List<String> paths) {
        try {
            // Every value object has one without arguments.
            Constructor<?> constructor = value.getClass().getDeclaredConstructor();
            constructor.setAccessible(true);
            Object copy = constructor.newInstance();
            for (Field f : FIELDS.get(value.getClass())) f.set(copy, copy(f.get(value), at + f.getName(), paths));
            return copy;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(value.getClass().getName() + " cannot be copied", e);
        }
    }
}
