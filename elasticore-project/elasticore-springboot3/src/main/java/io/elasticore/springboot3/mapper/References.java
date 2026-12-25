package io.elasticore.springboot3.mapper;

import io.elasticore.springboot3.validation.BadRequestException;
import io.elasticore.springboot3.validation.InvariantViolationException;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;

/**
 * A reference to a row whose key has several fields, as a request sends it: {@code lineBillId} and {@code lineSeq}
 * together. The generated mappers call it.
 */
public final class References {

    private References() {}

    /**
     * Whether the request names a row: all the parts of its key are there. None of them leaves the reference as it is, as
     * a single key left out does; some of them name no row and are refused, with those missing (400).
     *
     * @param relation the reference, for the message
     * @param parts a property of the request and its value, in turn
     */
    public static boolean named(String relation, Object... parts) {
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < parts.length; i += 2) {
            Object value = parts[i + 1];
            if (value == null || "".equals(value)) missing.add((String) parts[i]);
        }
        if (missing.size() * 2 == parts.length) return false;
        if (missing.isEmpty()) return true;
        throw new BadRequestException(
                "reference-incomplete",
                "{0} is named by all the fields of its key together; missing: {1}",
                relation,
                String.join(", ", missing));
    }

    /**
     * The row, read by its key; 404 where there is none.
     *
     * @param at the entity and the reference, {@code Note.line}: the refusal's code is {@code reference.Note.line}
     */
    public static <T> T row(EntityManager em, Class<T> type, Object key, String at, Object... values) {
        T row = em.find(type, key);
        if (row != null) return row;
        List<String> said = new ArrayList<>();
        for (Object value : values) said.add(String.valueOf(value));
        String named = String.join(", ", said);
        throw new InvariantViolationException(
                "reference." + at, type.getSimpleName() + " " + named + " does not exist", named);
    }
}
