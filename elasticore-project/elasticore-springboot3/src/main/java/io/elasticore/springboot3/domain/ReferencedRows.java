package io.elasticore.springboot3.domain;

import io.elasticore.springboot3.entity.Proxies;
import io.elasticore.springboot3.validation.BadRequestException;
import io.elasticore.springboot3.validation.InvariantViolationException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.DirectFieldAccessor;

/**
 * The rows the value objects of an entity refer to, {@code home.cell} of a Store. A request names such a row in the value
 * itself, {@code "home": {"cell": {"area": "N", "no": 1}}}, so nothing has looked it up when the entity is about to be
 * saved. The generated requireReferences calls this, for each of them.
 */
public final class ReferencedRows {

    private ReferencedRows() {}

    /**
     * Refuses a reference that names no row (404), and one without its key or with a part of it alone (400).
     *
     * @param code of the refusal, {@code reference.Store.home.cell}: the entity, and the way to the reference
     * @param reference the row, or a list of them; what is not read from the database yet is a row there is
     * @param key the row's key, as the store finds it
     * @param names the fields of the key
     */
    public static <T> void require(
            Lookup lookup, String code, Class<T> type, Object reference, Function<? super T, ?> key, String... names) {
        requireOrStored(lookup, null, code, type, reference, key, names);
    }

    /**
     * The same, but for the row the entity is stored with: that may be one the row filter of its class hides by now.
     *
     * @param entity as it is about to be saved
     */
    public static <T> void requireOrStored(
            Lookup lookup,
            Object entity,
            String code,
            Class<T> type,
            Object reference,
            Function<? super T, ?> key,
            String... names) {
        if (reference == null || Proxies.isUnread(reference)) return;
        if (reference instanceof Collection<?> rows) {
            for (Object row : rows) requireOrStored(lookup, entity, code, type, row, key, names);
            return;
        }
        Object id = keyOf(wayIn(code), type, reference, key, names);
        if (lookup.find(type, id) == null && !isStored(lookup, entity, wayIn(code), id, names)) {
            String named = values(id, names).stream().map(String::valueOf).collect(Collectors.joining(", "));
            throw new InvariantViolationException(code, type.getSimpleName() + " " + named + " does not exist", named);
        }
    }

    /**
     * Refuses a reference without its key, or with a part of it alone (400). Whether the row is there is the foreign key's
     * to say.
     *
     * @param way to the reference within the entity, {@code home.cell}
     * @param reference the row, or a list of them; what is not read from the database yet is a row there is
     * @param key the row's key, as the store finds it
     * @param names the fields of the key
     */
    public static <T> void requireKey(
            String way, Class<T> type, Object reference, Function<? super T, ?> key, String... names) {
        if (reference == null || Proxies.isUnread(reference)) return;
        if (reference instanceof Collection<?> rows) {
            for (Object row : rows) requireKey(way, type, row, key, names);
            return;
        }
        keyOf(way, type, reference, key, names);
    }

    private static <T> Object keyOf(
            String way, Class<T> type, Object reference, Function<? super T, ?> key, String... names) {
        Object held = Proxies.keyOf(reference);
        Object id = held != null ? held : key.apply(type.cast(reference));
        List<Object> values = values(id, names);
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            if (values.get(i) == null || "".equals(values.get(i))) missing.add(names[i]);
        }
        if (!missing.isEmpty()) {
            throw new BadRequestException(
                    "reference-incomplete",
                    "{0} is named by all the fields of its key together; missing: {1}",
                    way,
                    String.join(", ", missing));
        }
        return id;
    }

    private static List<Object> values(Object id, String... names) {
        List<Object> values = new ArrayList<>();
        for (String name : names) {
            values.add(names.length == 1 || id == null ? id : new DirectFieldAccessor(id).getPropertyValue(name));
        }
        return values;
    }

    /**
     * The same of a row that is named by its key alone, in a field of the entity's own or of a value of it (@joinBy).
     *
     * @param path the way to that field in the entity, {@code home.cellNo}
     */
    public static void requireKey(Lookup lookup, Object entity, String code, Class<?> type, Object id, String path) {
        if (id == null || lookup.find(type, id) != null || lookup.stored(entity, path, id)) return;
        throw new InvariantViolationException(
                code, type.getSimpleName() + " " + id + " does not exist", String.valueOf(id));
    }

    /** Each field of the key as the row has it. */
    private static boolean isStored(Lookup lookup, Object entity, String way, Object id, String... names) {
        if (entity == null || id == null) return false;
        for (String name : names) {
            Object value = names.length == 1 ? id : new DirectFieldAccessor(id).getPropertyValue(name);
            if (!lookup.stored(entity, way + "." + name, value)) return false;
        }
        return true;
    }

    /** reference.Store.home.cell: the way within the entity. */
    private static String wayIn(String code) {
        return code.substring(code.indexOf('.', code.indexOf('.') + 1) + 1);
    }
}
