package io.elasticore.springboot3.entity;

import io.elasticore.springboot3.validation.InvariantViolationException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.springframework.dao.DuplicateKeyException;

/**
 * Which member of an aggregate an entry of a request's list writes - an order's line, sent with the order.
 *
 * The generated mapper asks this for each entry: the member the root holds under the key the entry sends is changed
 * where it stands, so what a request cannot carry (a price kept from the day of the order, a creation time) stays with
 * it. Only the root's own members are looked at. A key none of them has is some other root's, or nobody's: the entry
 * is a new member, and the row that has the key is not touched.
 *
 * A member is given out once: a second entry with its key does not write over what the first one wrote.
 *
 * @param <T> the member's class
 */
public final class MemberMatch<T> {

    private final List<T> held;
    private final Set<Object> sent = new HashSet<>();

    /** The members the root holds, null for one that has none yet. */
    public MemberMatch(Collection<? extends T> held) {
        this.held = held == null ? new ArrayList<>() : new ArrayList<>(held);
    }

    /**
     * Whether a request says anything about the root's members: not without the list, and not with an empty one where
     * the root has none - a root sent back as it was read. An empty list of a root that has some removes them.
     */
    public static boolean says(Collection<?> sent, Collection<?> held) {
        return sent != null && !(sent.isEmpty() && (held == null || held.isEmpty()));
    }

    /**
     * The root's own member with that key, for a second reference to it - the answer a question accepts. Any other
     * key is refused as a row that is not there (404), whoever may have one.
     */
    public static <M> M own(
            Collection<? extends M> held, Function<? super M, ?> keyOf, Object key, String code, String member) {
        return find(held, m -> key.equals(keyOf.apply(m)), key, code, member);
    }

    private static <M> M find(
            Collection<? extends M> held, Predicate<? super M> is, Object key, String code, String member) {
        if (held != null) {
            for (M m : held) {
                // What the root holds as one is given in a list of its own, and there may be none.
                if (m != null && is.test(m)) return m;
            }
        }
        throw new InvariantViolationException(code, member + " " + key + " does not exist", String.valueOf(key));
    }

    /**
     * The same for what the root's members refer to within the aggregate - the line a line is bundled with. Asked of
     * the members as the request leaves them, once every list is written. What they are is read off the members held:
     * a reference may be empty, and Kotlin would take it for a type that may be, too.
     */
    @SuppressWarnings("unchecked")
    public static <M, T> void ownEach(
            Collection<? extends M> members,
            Function<? super M, ?> reference,
            Collection<? extends T> held,
            Function<? super T, ?> keyOf,
            String code,
            String member) {
        if (members == null) return;
        for (M m : members) {
            T named = m == null ? null : (T) reference.apply(m);
            if (named == null) continue;
            Object key = keyOf.apply(named);
            if (key == null) key = keyOf.apply(real(named));
            if (key != null) own(held, keyOf, key, code, member);
        }
    }

    /**
     * The same for a reference a member holds by an id field of its own ({@code @joinBy}): the key is what a request
     * writes, and the row it names is not there until the next read.
     */
    public static <M, T> void ownKeys(
            Collection<? extends M> members,
            Function<? super M, ?> reference,
            Collection<? extends T> held,
            Function<? super T, ?> keyOf,
            String code,
            String member) {
        if (members == null) return;
        for (M m : members) {
            Object key = m == null ? null : reference.apply(m);
            if (key != null) find(held, t -> same(key, keyOf.apply(t)), key, code, member);
        }
    }

    /** An id field may be of another number type than the key it holds. */
    private static boolean same(Object a, Object b) {
        return (a instanceof Number x && b instanceof Number y) ? x.longValue() == y.longValue() : a.equals(b);
    }

    /** The object behind a lazy proxy whose own fields are empty (Kotlin's final getters are not intercepted). */
    @SuppressWarnings("unchecked")
    private static <T> T real(T named) {
        return (T) Proxies.real(named, Object.class);
    }

    /** The members that these members hold in turn - a survey's options, below its questions. */
    public static <H, M> List<M> below(
            Collection<? extends H> holders, Function<? super H, ? extends Collection<? extends M>> list) {
        List<M> out = new ArrayList<>();
        if (holders == null) return out;
        for (H holder : holders) {
            Collection<? extends M> members = holder == null ? null : list.apply(holder);
            if (members != null) out.addAll(members);
        }
        return out;
    }

    /** The members of several lists. */
    @SafeVarargs
    public static <M> List<M> all(Collection<? extends M>... lists) {
        List<M> out = new ArrayList<>();
        for (Collection<? extends M> list : lists) {
            if (list != null) out.addAll(list);
        }
        return out;
    }

    /**
     * The member with the key an entry sends, or null: the entry is a new one. A key of several parts is a list of
     * them, on both sides; without one of them it is no key.
     */
    public T take(Function<? super T, ?> keyOf, Object key) {
        if (key == null || (key instanceof List && ((List<?>) key).contains(null))) return null;
        for (int i = 0; i < held.size(); i++) {
            if (key.equals(keyOf.apply(held.get(i)))) return held.remove(i);
        }
        return null;
    }

    /**
     * As {@link #take}, for a key the request gives a new member (one no database and no {@code @genid} makes): it
     * would be two rows' key when two entries send it, so the second is refused - 409, as a key another row has.
     */
    public T takeOnce(String member, Function<? super T, ?> keyOf, Object key) {
        if (key != null && !sent.add(key)) {
            throw new DuplicateKeyException(member + " " + key + " is sent more than once");
        }
        return take(keyOf, key);
    }
}
