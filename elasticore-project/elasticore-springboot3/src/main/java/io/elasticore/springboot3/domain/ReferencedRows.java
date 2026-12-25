package io.elasticore.springboot3.domain;

import io.elasticore.springboot3.entity.Proxies;
import io.elasticore.springboot3.validation.BadRequestException;
import io.elasticore.springboot3.validation.InvariantViolationException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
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
        if (reference == null || Proxies.isUnread(reference)) return;
        if (reference instanceof Collection<?> rows) {
            for (Object row : rows) require(lookup, code, type, row, key, names);
            return;
        }
        Object id = key.apply(type.cast(reference));
        List<String> values = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String name : names) {
            Object value = names.length == 1 || id == null ? id : new DirectFieldAccessor(id).getPropertyValue(name);
            if (value == null || "".equals(value)) missing.add(name);
            values.add(String.valueOf(value));
        }
        if (!missing.isEmpty()) {
            throw new BadRequestException(
                    "reference-incomplete",
                    "{0} is named by all the fields of its key together; missing: {1}",
                    // reference.Store.home.cell: the way within the entity.
                    code.substring(code.indexOf('.', code.indexOf('.') + 1) + 1),
                    String.join(", ", missing));
        }
        if (lookup.find(type, id) == null) {
            String named = String.join(", ", values);
            throw new InvariantViolationException(code, type.getSimpleName() + " " + named + " does not exist", named);
        }
    }
}
