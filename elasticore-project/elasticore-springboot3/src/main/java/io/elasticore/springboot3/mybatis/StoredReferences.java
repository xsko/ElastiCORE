package io.elasticore.springboot3.mybatis;

import io.elasticore.springboot3.domain.Lookup;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The Lookup a generated MyBatis service checks an aggregate's references with: a row the aggregate names already, as it
 * is stored, is not refused for not being found any more - a condition the application has written into the mapper of
 * that row may hide it. A row it does not name yet has to be found.
 *
 * What is stored is read only when a row is not found: until then this asks no more than the Lookup it is given.
 */
public final class StoredReferences {

    private static final Object NAMED_ALREADY = new Object();

    private StoredReferences() {}

    /**
     * The Lookup that finds what the stored aggregate names already, whatever hides it now.
     *
     * @param key the aggregate's key; null for a new one, which names nothing yet
     * @param read the aggregate by its key, as stored
     * @param references hands each row the aggregate and its members name to the Lookup (requireReferences)
     */
    public static <K, T> Lookup over(
            Lookup rows, K key, Function<K, Optional<T>> read, BiConsumer<T, Lookup> references) {
        Set<List<Object>> named = new HashSet<>();
        boolean[] asked = {key == null};
        return (type, id) -> {
            Object row = rows.find(type, id);
            if (row != null || id == null) return row;
            if (!asked[0]) {
                asked[0] = true;
                // The session would answer the object the request has changed.
                RefusedWrite.clearSessions();
                read.apply(key)
                        .ifPresent(stored -> references.accept(stored, (t, i) -> {
                            named.add(List.of(t, i));
                            return NAMED_ALREADY;
                        }));
            }
            return named.contains(List.of(type, id)) ? NAMED_ALREADY : null;
        };
    }
}
