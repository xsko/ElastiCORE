package io.elasticore.springboot3.mask;

import io.elasticore.springboot3.view.RequestView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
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
