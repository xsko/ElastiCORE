package io.elasticore.springboot3.mask;

import io.elasticore.springboot3.view.RequestView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.UnaryOperator;

/**
 * The masked parts of a value object a DTO holds ({@link Mask#part()}): what an answer shows of the value, and what an
 * update keeps of the stored one.
 *
 * <p>The value itself is never changed - it is the entity's, or may be another's: a copy takes the part. A value object
 * has a constructor without arguments and fields, as JPA and MyBatis ask of it.
 */
public final class MaskedParts {

    private MaskedParts() {}

    /** Every mask of a property, one or several ({@link Mask.List}); empty for a property without. */
    public static List<Mask> masks(Mask one, Mask.List several) {
        if (several != null) return List.of(several.value());
        return one == null ? List.of() : List.of(one);
    }

    /** The mask of the text itself among them, or null: then each masks a part of the value. */
    public static Mask whole(List<Mask> masks) {
        for (Mask mask : masks) {
            if (mask.part().isEmpty()) return mask;
        }
        return null;
    }

    /**
     * The value as an answer shows it: a copy with each part masked - of a list, a list of them. A part whose value is
     * null, or in a value object that is, stays null.
     *
     * @param inList whether the value is written inside a list, where a part of {@link MaskScope#LIST} is masked too
     */
    public static Object shown(Object value, List<Mask> masks, boolean inList) {
        if (value instanceof Collection<?> items) {
            List<Object> shown = new ArrayList<>(items.size());
            for (Object item : items) shown.add(shown(item, masks, true));
            return shown;
        }
        Object shown = value;
        for (Mask mask : masks) {
            if (inList || mask.scope() != MaskScope.LIST) shown = with(shown, mask.part(), Masks.of(mask));
        }
        return shown;
    }

    /**
     * The value a request sends, for an update to write: a part sent as the answer showed it - the stored part, masked -
     * is the stored part again. Any other value is the sent one, as is a value sent where none is stored.
     *
     * @param stored the entity's value object
     * @param sent the DTO's: the same class, or a DTO of it with a field of that name
     */
    public static <T> T keep(Object stored, T sent, String part, MaskType type) {
        return keep(stored, sent, part, type::apply);
    }

    /** The same with the mask an annotation names with its options: {@link Masks#of(Class, String, String)}. */
    @SuppressWarnings("unchecked") // with() answers the object it is given or a copy of the same class
    public static <T> T keep(Object stored, T sent, String part, UnaryOperator<String> mask) {
        Object kept = stored == null || sent == null ? null : read(stored, part);
        if (!(kept instanceof String text)) return sent;
        return (T) with(sent, part, said -> mask.apply(text).equals(said) ? text : said);
    }

    /**
     * The same for a part no answer shows at all, or no update reads: one the request leaves out is the stored part
     * again, since who sends the value back has never seen it. A part the request says is written. Where no value is
     * stored the one sent is new, and what a create reads of it is written ({@link RequestView#asNew}).
     */
    @SuppressWarnings("unchecked") // as keep()
    public static <T> T keepUnshown(Object stored, T sent, String part) {
        int last = part.lastIndexOf('.');
        String holder = last < 0 ? "" : part.substring(0, last);
        if (read(stored, holder) == null) {
            RequestView.asNew(read(sent, holder));
            return sent;
        }
        Object kept = sent == null ? null : read(stored, part);
        if (kept == null || read(sent, part) != null) return sent;
        return (T) put(sent, part, kept);
    }

    /** A part of the values in a list, as {@link #keepEach} keeps it: shown masked, or - without a mask - not at all. */
    public record Kept(String part, UnaryOperator<String> mask) {}

    public static Kept masked(String part, MaskType type) {
        return new Kept(part, type::apply);
    }

    /** The same with the mask an annotation names with its options: {@link Masks#of(Class, String, String)}. */
    public static Kept masked(String part, UnaryOperator<String> mask) {
        return new Kept(part, mask);
    }

    public static Kept unshown(String part) {
        return new Kept(part, null);
    }

    /**
     * The same for a list of values, which have no key to be told by. An entry sent as the answer showed a stored one is
     * that one, wherever it stands now. Of the rest, one in a list as long as the stored one is the entry at its place,
     * changed; any other is the entry whose masked texts it still has. An entry that is none of them is new, and written
     * as a create reads it; one that is a stored one, as an update does ({@link RequestView#asHeld}).
     */
    public static <T> List<T> keepEach(Collection<?> stored, List<T> sent, Kept... parts) {
        if (sent == null || sent.isEmpty()) return sent;
        for (T entry : sent) RequestView.asHeld(entry);
        List<Object> before = stored == null ? new ArrayList<>() : new ArrayList<>(stored);
        boolean sameLength = before.size() == sent.size();
        Object[] of = new Object[sent.size()];
        for (int i = 0; i < of.length; i++) of[i] = take(before, sent.get(i), (s, t) -> cameBack(s, t, "", parts));
        for (int i = 0; sameLength && i < of.length; i++) {
            if (of[i] == null) of[i] = before.set(i, null);
        }
        for (int i = 0; i < of.length; i++) {
            if (of[i] == null) of[i] = take(before, sent.get(i), (s, t) -> hasItsMasks(s, t, parts));
        }
        List<T> out = new ArrayList<>(of.length);
        for (int i = 0; i < of.length; i++) {
            T entry = of[i] == null ? RequestView.asNew(sent.get(i)) : sent.get(i);
            for (Kept part : parts) {
                entry = part.mask() == null
                        ? keepUnshown(of[i], entry, part.part())
                        : keep(of[i], entry, part.part(), part.mask());
            }
            out.add(entry);
        }
        return out;
    }

    /** The first of the stored entries that is the one sent, its place left empty; null for none. */
    private static Object take(List<Object> stored, Object sent, BiPredicate<Object, Object> same) {
        for (int i = 0; i < stored.size(); i++) {
            Object entry = stored.get(i);
            if (entry == null || sent == null || !same.test(entry, sent)) continue;
            stored.set(i, null);
            return entry;
        }
        return null;
    }

    /** Whether every masked text sent is one the entry shows, and there is one. */
    private static boolean hasItsMasks(Object stored, Object sent, Kept[] parts) {
        boolean any = false;
        for (Kept part : parts) {
            Object said = part.mask() == null ? null : read(sent, part.part());
            if (said == null) continue;
            if (!shows(read(stored, part.part()), said, part.mask())) return false;
            any = true;
        }
        return any;
    }

    private static boolean shows(Object stored, Object said, UnaryOperator<String> mask) {
        return stored instanceof String text && (text.equals(said) || Objects.equals(mask.apply(text), said));
    }

    /** Whether the value sent is the stored one as an answer shows it, part by part. */
    private static boolean cameBack(Object stored, Object sent, String at, Kept[] parts) {
        if (stored == null || sent == null) return stored == null && sent == null;
        if (stored.equals(sent)) return true;
        if (stored instanceof BigDecimal a && sent instanceof BigDecimal b) return a.compareTo(b) == 0;
        if (sent.getClass().getName().startsWith("java.") || sent instanceof Enum) return false;
        for (Class<?> c = sent.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                Field of = Modifier.isStatic(f.getModifiers()) ? null : find(stored.getClass(), f.getName());
                if (of == null) continue;
                f.setAccessible(true);
                if (!samePart(get(of, stored), get(f, sent), at + f.getName(), parts)) return false;
            }
        }
        return true;
    }

    private static boolean samePart(Object stored, Object said, String at, Kept[] parts) {
        for (Kept part : parts) {
            if (!part.part().equals(at)) continue;
            if (part.mask() == null) return said == null || said.equals(stored);
            return said == null ? stored == null : shows(stored, said, part.mask());
        }
        return cameBack(stored, said, at + ".", parts);
    }

    /**
     * A DTO for one row of an update that changes several: what the row keeps is put on its own copy, so that no other
     * row is written it.
     */
    @SuppressWarnings("unchecked") // a copy is of the same class
    public static <T> T copyOf(T dto) {
        return (T) copy(dto);
    }

    /** A copy of the value with the part set, and - where the value object that holds it is null - the value itself. */
    private static Object put(Object value, String part, Object to) {
        if (value == null) return null;
        int dot = part.indexOf('.');
        Field field = field(value.getClass(), dot < 0 ? part : part.substring(0, dot));
        Object changed = dot < 0 ? heldAs(field.getType(), to) : put(get(field, value), part.substring(dot + 1), to);
        if (changed == null) return value;
        Object copy = copy(value);
        set(field, copy, changed);
        return copy;
    }

    /** The stored part as the sent value holds it: itself, or a value object the DTO of the value holds as a DTO. */
    private static Object heldAs(Class<?> type, Object stored) {
        if (type.isPrimitive() || type.isInstance(stored)) return stored;
        Object held = made(type);
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                Field of = find(stored.getClass(), f.getName());
                Object part = of == null ? null : get(of, stored);
                if (part != null) set(f, held, heldAs(f.getType(), part));
            }
        }
        return held;
    }

    /** The value with the part changed, a copy of it - or itself where the part is null or stays as it is. */
    // The same object, not an equal one: a value class may leave the part out of its equals.
    @SuppressWarnings("ReferenceEquality")
    private static Object with(Object value, String part, UnaryOperator<String> change) {
        if (value == null) return null;
        int dot = part.indexOf('.');
        Field field = field(value.getClass(), dot < 0 ? part : part.substring(0, dot));
        Object old = get(field, value);
        if (old == null) return value;
        Object changed;
        if (dot >= 0) {
            changed = with(old, part.substring(dot + 1), change);
        } else if (old instanceof String text) {
            changed = change.apply(text);
        } else {
            throw new IllegalStateException(
                    value.getClass().getName() + "." + field.getName() + " is no text, so it cannot be masked");
        }
        if (changed == old) return value;
        Object copy = copy(value);
        set(field, copy, changed);
        return copy;
    }

    private static Object read(Object value, String part) {
        Object at = value;
        if (part.isEmpty()) return at;
        for (String name : part.split("\\.", -1)) {
            if (at == null) return null;
            at = get(field(at.getClass(), name), at);
        }
        return at;
    }

    private static Object copy(Object value) {
        Class<?> type = value.getClass();
        Object copy = made(type);
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                set(f, copy, get(f, value));
            }
        }
        return copy;
    }

    private static Object made(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    type.getName() + " holds a masked part and has no constructor without arguments to copy it with",
                    e);
        }
    }

    private static Field field(Class<?> type, String name) {
        Field field = find(type, name);
        // Not left to pass: the text would be answered as it is.
        if (field == null) throw new IllegalStateException(type.getName() + " has no field " + name + " to mask");
        return field;
    }

    private static Field find(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!f.getName().equals(name) || Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                return f;
            }
        }
        return null;
    }

    private static Object get(Field field, Object value) {
        try {
            return field.get(value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field + " cannot be read", e);
        }
    }

    private static void set(Field field, Object value, Object to) {
        try {
            field.set(value, to);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field + " cannot be written", e);
        }
    }
}
