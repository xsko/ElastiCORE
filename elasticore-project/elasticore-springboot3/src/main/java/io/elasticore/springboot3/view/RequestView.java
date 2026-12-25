package io.elasticore.springboot3.view;

import com.fasterxml.jackson.annotation.JsonView;
import io.elasticore.springboot3.validation.MembersByKey;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A request as one of the generated views reads it: {@code Views.Create} for a create, {@code Views.Update} for an
 * update. The generated controller of a DTO with {@code @jsonview} hands its request on through it:
 *
 * <pre>
 * return memberService.save(RequestView.of(inputDto, Views.Create.class));
 * </pre>
 *
 * A field whose {@link JsonView} names generated views and not this one is as if the request had not said it: null, so
 * an update keeps what the row has - and on a create what a new DTO starts with, its default. So it is in the DTOs, the
 * value objects and the lists the request carries. A field without a view, or with a view of the application's own, is
 * left as it was sent, whatever Jackson's default-view-inclusion says - which is off in Spring Boot, and leaves out
 * every field without a view as soon as a controller's parameter names one.
 *
 * <p>A member an update's request adds - a line with no key the order has, a sheet of an order without one - is read by
 * {@code Views.Create}, as the member of a new root is. Only the mapper knows which those are, and asks for it with
 * {@link #asNew}; until then such a member is read by {@code Views.Update} as any other. The entries of a list that is not
 * matched with what the row holds ({@link MembersByKey}) name nothing there, so each is a new one from the start - but the
 * values of a list, which have no key and are told by what they say: an entry found to be a stored one is read by
 * {@code Views.Update} after all ({@link #asHeld}).
 */
public final class RequestView {

    /** What there is to do for a class, worked out once and let go with the class. */
    private static final ClassValue<Plan> PLANS = new ClassValue<>() {
        @Override
        protected Plan computeValue(Class<?> type) {
            return Plan.of(type);
        }
    };

    private static final String CREATE = "Create";
    private static final String UPDATE = "Update";

    private RequestView() {}

    /** The same request - or list of them - without what the view does not read. */
    public static <T> T of(T request, Class<?> view) {
        read(request, new ByView(view.getSimpleName(), false));
        return request;
    }

    /**
     * Whether a request's object of that class says nothing in the field for the view: a value a create or an update
     * does not read is null whatever was sent, and no request is refused for it.
     */
    public static boolean leavesOut(Class<?> type, String field, Class<?> view) {
        for (Plan.Viewed v : PLANS.get(type).viewed()) {
            if (v.field().getName().equals(field)) return !v.views().contains(view.getSimpleName());
        }
        return false;
    }

    /** Whether neither a create nor an update reads the field: {@code @view(r)}, a value the server alone sets. */
    public static boolean readByNone(Class<?> type, String field) {
        for (Plan.Viewed v : PLANS.get(type).viewed()) {
            if (v.field().getName().equals(field))
                return !v.views().contains(CREATE) && !v.views().contains(UPDATE);
        }
        return false;
    }

    /**
     * A member of an update's request the root does not hold: what a create reads of it, itself and in what it carries,
     * and nothing a create does not read. A value the application has set since the request was read stays, and a DTO
     * no update's request brought is left as it is.
     */
    public static <T> T asNew(T member) {
        read(member, (value, plan) -> {
            Map<Field, Object> said = ReadByUpdate.take(value, false);
            if (said != null) plan.renew(value, said);
        });
        return member;
    }

    /**
     * An entry of a list an update's request replaces whole, which was read as a new one: what the update reads of it,
     * itself and in what it carries. {@link #asNew} reads it as a new one again. A DTO no update's request brought is
     * left as it is.
     */
    public static <T> T asHeld(T entry) {
        read(entry, (value, plan) -> {
            Map<Field, Object> said = ReadByUpdate.take(value, true);
            if (said != null) plan.hold(value, said);
        });
        return entry;
    }

    private interface Reading {
        void read(Object value, Plan plan) throws IllegalAccessException;

        /** How what the field carries is read. */
        default Reading in(Field carrying) {
            return this;
        }
    }

    /** @param replaced in a list an update replaces whole */
    private record ByView(String view, boolean replaced) implements Reading {
        @Override
        public void read(Object value, Plan plan) throws IllegalAccessException {
            plan.apply(value, view, replaced);
        }

        @Override
        public Reading in(Field carrying) {
            boolean list = carrying.getType().isArray() || Iterable.class.isAssignableFrom(carrying.getType());
            return list && view.equals(UPDATE) && !carrying.isAnnotationPresent(MembersByKey.class)
                    ? new ByView(CREATE, true)
                    : this;
        }
    }

    /** The request itself, each of a batch, and every object they carry, the outer ones first. */
    private static void read(Object request, Reading reading) {
        walk(request, reading, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static void walk(Object value, Reading reading, Set<Object> seen) {
        if (value instanceof Iterable<?> items) {
            for (Object item : items) walk(item, reading, seen);
        } else if (value instanceof Map<?, ?> map) {
            for (Object item : map.values()) walk(item, reading, seen);
        } else if (value instanceof Object[] items) {
            for (Object item : items) walk(item, reading, seen);
        } else if (value != null) {
            Plan plan = PLANS.get(value.getClass());
            if (plan.isEmpty() || !seen.add(value)) return;
            try {
                reading.read(value, plan);
                for (Field f : plan.carried()) walk(f.get(value), reading.in(f), seen);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(
                        value.getClass().getName() + ": the fields of its views cannot be read", e);
            }
        }
    }

    /** A class's fields that name generated views, and those that may carry an object with such fields. */
    private record Plan(List<Viewed> viewed, List<Field> carried) {

        private record Viewed(Field field, List<String> views) {}

        static Plan of(Class<?> type) {
            List<Viewed> viewed = new ArrayList<>();
            List<Field> carried = new ArrayList<>();
            for (Class<?> c = type; c != null && !isLibrary(c); c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    int modifiers = f.getModifiers();
                    if (Modifier.isStatic(modifiers) || f.isSynthetic()) continue;
                    List<String> views = generated(f.getAnnotation(JsonView.class));
                    boolean says = !views.isEmpty() && !Modifier.isFinal(modifiers);
                    boolean carries = carries(f.getType());
                    if ((!says && !carries) || !f.trySetAccessible()) continue;
                    if (says) viewed.add(new Viewed(f, views));
                    if (carries) carried.add(f);
                }
            }
            return new Plan(viewed, carried);
        }

        boolean isEmpty() {
            return viewed.isEmpty() && carried.isEmpty();
        }

        /** Takes out what the view does not read. */
        void apply(Object value, String view, boolean replaced) throws IllegalAccessException {
            // A default is a new row's: an update that took it would write it over the row's own value.
            Object unsaid = view.equals(CREATE) ? made(value.getClass()) : null;
            Map<Field, Object> said = new HashMap<>();
            for (Viewed v : viewed) {
                Field field = v.field();
                if (!v.views().contains(CREATE) || !v.views().contains(UPDATE)) said.put(field, field.get(value));
                if (!v.views().contains(view)) field.set(value, unsaidOf(field, unsaid));
            }
            if ((view.equals(UPDATE) || replaced) && !said.isEmpty()) ReadByUpdate.keep(value, said, replaced);
        }

        /** Reads by the update's view what the create's has read, from what the request said. */
        // The value the request brought, not an equal one the application has set since.
        @SuppressWarnings("ReferenceEquality")
        void hold(Object value, Map<Field, Object> said) throws IllegalAccessException {
            Object unsaid = made(value.getClass());
            for (Viewed v : viewed) {
                Field field = v.field();
                if (!said.containsKey(field)) continue;
                Object now = field.get(value);
                Object read = v.views().contains(CREATE) ? said.get(field) : unsaidOf(field, unsaid);
                if (now == read || (now != null && now.equals(read))) {
                    field.set(value, v.views().contains(UPDATE) ? said.get(field) : unset(field.getType()));
                }
            }
            ReadByUpdate.keep(value, said, false);
        }

        /** Reads by the create's view what the update's has read, from what the request said. */
        // The value the request brought, not an equal one the application has set since.
        @SuppressWarnings("ReferenceEquality")
        void renew(Object value, Map<Field, Object> said) throws IllegalAccessException {
            Object unsaid = made(value.getClass());
            for (Viewed v : viewed) {
                Field field = v.field();
                if (!said.containsKey(field)) continue;
                Object now = field.get(value);
                boolean untouched = v.views().contains(UPDATE)
                        ? now == said.get(field) || (field.getType().isPrimitive() && now.equals(said.get(field)))
                        : now == null || now.equals(unset(field.getType()));
                if (untouched) {
                    field.set(value, v.views().contains(CREATE) ? said.get(field) : unsaidOf(field, unsaid));
                }
            }
        }

        private static Object unsaidOf(Field field, Object unsaid) throws IllegalAccessException {
            return unsaid == null ? unset(field.getType()) : field.get(unsaid);
        }

        /** A new instance, for the defaults its fields start with; null for a class without a constructor to make one. */
        private static Object made(Class<?> type) {
            try {
                Constructor<?> constructor = type.getDeclaredConstructor();
                return constructor.trySetAccessible() ? constructor.newInstance() : null;
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }

        /** What a field of the type has before anything is assigned: null, 0 or false. */
        private static Object unset(Class<?> type) {
            return Array.get(Array.newInstance(type, 1), 0);
        }

        /**
         * The names of the generated views an annotation names. Each domain has a Views class of its own and a DTO may
         * carry one of another domain, so a view is the same one by its name; a view that is no Views' is the
         * application's own and says nothing here.
         */
        private static List<String> generated(JsonView annotation) {
            if (annotation == null) return List.of();
            List<String> names = new ArrayList<>();
            for (Class<?> view : annotation.value()) {
                Class<?> owner = view.getDeclaringClass();
                if (owner != null && owner.getSimpleName().equals("Views")) names.add(view.getSimpleName());
            }
            return names;
        }

        /** Whether a value of the type may hold an object of the application: not a number, a text, a date, an enum. */
        private static boolean carries(Class<?> type) {
            if (type.isArray()) return carries(type.getComponentType());
            if (type.isPrimitive() || type.isEnum()) return false;
            return type == Object.class
                    || Iterable.class.isAssignableFrom(type)
                    || Map.class.isAssignableFrom(type)
                    || !isLibrary(type);
        }

        private static boolean isLibrary(Class<?> type) {
            String name = type.getName();
            return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jakarta.");
        }
    }
}
