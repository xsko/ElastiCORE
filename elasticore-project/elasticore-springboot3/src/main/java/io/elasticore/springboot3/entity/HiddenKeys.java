package io.elasticore.springboot3.entity;

import jakarta.persistence.EntityManager;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import org.hibernate.CacheMode;
import org.hibernate.Hibernate;
import org.hibernate.SessionFactory;
import org.hibernate.SessionFactoryObserver;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.spi.BootstrapContext;
import org.hibernate.collection.spi.PersistentCollection;
import org.hibernate.engine.spi.CollectionEntry;
import org.hibernate.engine.spi.EntityEntry;
import org.hibernate.engine.spi.PersistenceContext;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.InitializeCollectionEvent;
import org.hibernate.event.spi.InitializeCollectionEventListener;
import org.hibernate.event.spi.PostCollectionRecreateEvent;
import org.hibernate.event.spi.PostCollectionRecreateEventListener;
import org.hibernate.event.spi.PostCollectionUpdateEvent;
import org.hibernate.event.spi.PostCollectionUpdateEventListener;
import org.hibernate.event.spi.PostLoadEvent;
import org.hibernate.event.spi.PostLoadEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.event.spi.PreCollectionRecreateEvent;
import org.hibernate.event.spi.PreCollectionRecreateEventListener;
import org.hibernate.event.spi.PreCollectionUpdateEvent;
import org.hibernate.event.spi.PreCollectionUpdateEventListener;
import org.hibernate.event.spi.PreUpdateEvent;
import org.hibernate.event.spi.PreUpdateEventListener;
import org.hibernate.integrator.spi.Integrator;
import org.hibernate.persister.collection.CollectionPersister;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.service.spi.SessionFactoryServiceRegistry;
import org.hibernate.type.CollectionType;
import org.hibernate.type.ComponentType;
import org.hibernate.type.EntityType;
import org.hibernate.type.Type;
import org.springframework.util.ReflectionUtils;

/**
 * The key a row keeps of another one that its entity's filter hides ({@code @jpa:SQLRestriction} in the model).
 *
 * Hibernate reads such a row's reference as null: {@code loan.card} of a withdrawn card, whose key stands in the loan's
 * column all the same. A generated class with such a reference, an entity or a value object, has the column once more,
 * read-only, as {@code card$cardId}. This listener keeps it what it says: empty for a card that was read, so that it is
 * the key of a hidden one and of nothing else. And where an update writes the column - every column of the row with
 * {@code @dynamicupdate(false)}, every one of a value object with any of its fields, every row of a list of values with
 * any of them - it writes the key and not the null.
 *
 * Hibernate finds it by itself (META-INF/services), and it listens to nothing where no class has such an attribute.
 * Where it does not listen, as in an application that builds its session factory without it, {@link #of} knows no key,
 * and everything is as without the attribute.
 */
public final class HiddenKeys
        implements Integrator,
                SessionFactoryObserver,
                PostLoadEventListener,
                PreUpdateEventListener,
                PostUpdateEventListener,
                InitializeCollectionEventListener,
                PreCollectionRecreateEventListener,
                PostCollectionRecreateEventListener,
                PreCollectionUpdateEventListener,
                PostCollectionUpdateEventListener {

    /** Between the reference and the field of the key it holds: no name of a model has it. */
    public static final char MARK = '$';

    /** The classes whose attribute is kept what it says, by the entity's or a class above it, and their value objects. */
    private static final Set<Class<?>> KEPT =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final ClassValue<Map<String, Field>> KEYS = new ClassValue<>() {
        @Override
        protected Map<String, Field> computeValue(Class<?> type) {
            Map<String, Field> out = new TreeMap<>();
            ReflectionUtils.doWithFields(type, f -> {
                if (f.getName().indexOf(MARK) <= 0) return;
                ReflectionUtils.makeAccessible(f);
                out.putIfAbsent(f.getName(), f);
            });
            return out;
        }
    };

    /** The fields of a class that hold a value object with such a reference in it, by their names. */
    private static final Map<Class<?>, Set<String>> INSIDE = Collections.synchronizedMap(new WeakHashMap<>());

    /** What each entity has of them, by its name. */
    private final Map<String, Found> found = new ConcurrentHashMap<>();

    /** The references of the values in a list, by the name Hibernate gives the list. */
    private final Map<String, List<Kept>> listed = new ConcurrentHashMap<>();

    /** The cache mode of the session while it writes a row with the key of a hidden one. */
    private static final ThreadLocal<CacheMode> MODE = new ThreadLocal<>();

    /** The hidden rows a list of values names while it is written. */
    private static final ThreadLocal<Set<Object>> NAMED = new ThreadLocal<>();

    /**
     * A reference with such an attribute, and the read-only attributes that hold its key.
     *
     * @param holder the class that has it
     * @param at the property of the entity it is, or that holds the value object it is in
     * @param inside the fields that lead to the object that has it: none for an entity's own, {@code trip} and
     *     {@code goal} for one in a value in a value
     */
    private record Kept(Class<?> holder, int at, List<Field> inside, Field reference, EntityType to, List<Field> keys) {

        /** The object that has the reference, in an entity or in a value of a list; null where the value is not there. */
        Object holder(Object root) {
            return follow(root, inside);
        }

        /** The same of what Hibernate has of the entity's property. */
        Object holderIn(Object property) {
            return follow(property, inside.subList(1, inside.size()));
        }

        Object row(Object holder) {
            return ReflectionUtils.getField(reference, holder);
        }

        void name(Object holder, Object row) {
            ReflectionUtils.setField(reference, holder, row);
        }

        void forget(Object holder) {
            for (Field key : keys) ReflectionUtils.setField(key, holder, null);
        }
    }

    /** The references of an entity, its value objects' too, and the lists of values that have some. */
    private record Found(List<Kept> its, List<List<Field>> lists) {}

    private static Object follow(Object from, List<Field> inside) {
        Object out = from;
        for (Field field : inside) if (out != null) out = ReflectionUtils.getField(field, out);
        return out;
    }

    /**
     * The key of the hidden row the reference names, or null where it names none or a row that was read.
     *
     * @param holder the entity, or a value object
     * @param field the field of the key, {@code cardId}
     */
    public static Object of(Object holder, String reference, String field) {
        if (holder == null) return null;
        Class<?> type = Hibernate.getClass(holder);
        if (!KEPT.contains(type)) return null;
        Field key = KEYS.get(type).get(reference + MARK + field);
        return key == null ? null : ReflectionUtils.getField(key, Hibernate.unproxy(holder));
    }

    /** Takes the key of a hidden row away, so that the next flush writes none in its place. */
    static void drop(EntityManager em, Object holder, String reference) {
        SessionImplementor session = em == null ? null : em.unwrap(SessionImplementor.class);
        if (session == null || holder == null || !KEPT.contains(Hibernate.getClass(holder))) return;
        HiddenKeys listener = listenerOf(session);
        if (listener == null) return;
        Object has = Hibernate.unproxy(holder);
        PersistenceContext context = session.getPersistenceContext();
        EntityEntry own = context.getEntry(has);
        if (own != null) {
            listener.drop(session, has, own, has, reference);
            return;
        }
        // A value object does not say whose it is.
        for (Map.Entry<Object, EntityEntry> row : context.reentrantSafeEntityEntries()) {
            listener.drop(session, row.getKey(), row.getValue(), has, reference);
        }
        // An entry of a list: Hibernate compares it whole with the one it has read.
        KEYS.get(has.getClass()).forEach((name, key) -> {
            if (name.startsWith(reference + MARK)) ReflectionUtils.setField(key, has, null);
        });
    }

    /**
     * Gives the value object the keys of the hidden rows another of its class names, where it names none itself, and the
     * same of the values in it.
     *
     * @param but the reference that was asked for as it is, or null
     */
    @SuppressWarnings("ReferenceEquality") // the same instance is not carried into itself
    static void carry(Object from, Object to, String but) {
        if (from == null || to == null || from == to || from.getClass() != to.getClass()) return;
        Class<?> type = from.getClass();
        if (KEPT.contains(type)) {
            KEYS.get(type).forEach((name, key) -> {
                String reference = name.substring(0, name.indexOf(MARK));
                Field named = field(type, reference);
                if (reference.equals(but) || named == null || ReflectionUtils.getField(named, to) != null) return;
                if (ReflectionUtils.getField(key, to) != null) return;
                Object row = ReflectionUtils.getField(named, from);
                Object its = row == null
                        ? ReflectionUtils.getField(key, from)
                        : HiddenRows.keyIfHidden(row, name.substring(reference.length() + 1));
                ReflectionUtils.setField(key, to, its);
            });
        }
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            for (String name : INSIDE.getOrDefault(at, Set.of())) {
                Field value = field(at, name);
                if (value != null && !name.equals(but))
                    carry(ReflectionUtils.getField(value, from), ReflectionUtils.getField(value, to), null);
            }
        }
    }

    @SuppressWarnings("ReferenceEquality") // the value object itself, not one that says the same
    private void drop(SessionImplementor session, Object entity, EntityEntry entry, Object holder, String reference) {
        Object[] noted = entry.getLoadedState();
        if (noted == null) return;
        for (Kept k : foundIn(entry.getPersister()).its()) {
            if (!k.reference().getName().equals(reference) || k.holder(entity) != holder) continue;
            Object named = named(session, k, holder);
            // Noted as what was read, or none for none is no change to write.
            if (named != null) note(k, noted, named);
            k.forget(holder);
        }
    }

    private static HiddenKeys listenerOf(SessionImplementor session) {
        EventListenerRegistry listeners =
                session.getFactory().getServiceRegistry().getService(EventListenerRegistry.class);
        for (PostLoadEventListener each :
                listeners.getEventListenerGroup(EventType.POST_LOAD).listeners()) {
            if (each instanceof HiddenKeys listener) return listener;
        }
        return null;
    }

    /** What Hibernate has noted of the row: that the reference named this one. */
    private static void note(Kept k, Object[] state, Object row) {
        if (k.inside().isEmpty()) {
            state[k.at()] = row;
            return;
        }
        Object holder = k.holderIn(state[k.at()]);
        if (holder != null) k.name(holder, row);
    }

    /**
     * Whether the value object, one that a request sends for a list, may name the hidden row: an entry of such a list of a
     * row read here does. It then has the key itself.
     */
    static boolean inAList(EntityManager em, Object holder, String reference, List<String> fields, List<?> key) {
        SessionImplementor session = em == null || key.contains(null) ? null : em.unwrap(SessionImplementor.class);
        HiddenKeys listener = session == null || !KEPT.contains(holder.getClass()) ? null : listenerOf(session);
        if (listener == null) return false;
        PersistenceContext context = session.getPersistenceContext();
        if (context.getEntry(holder) != null || listener.isOfARow(context, holder)) return false;
        boolean[] out = {false};
        context.forEachCollectionEntry(
                (list, entry) -> {
                    for (Kept k : out[0] ? List.<Kept>of() : listener.listedIn(entry)) {
                        if (k.holder() != holder.getClass()
                                || !k.reference().getName().equals(reference)) continue;
                        for (Object value : valuesOf(list, entry)) {
                            Object has = k.holder(value);
                            boolean same = true;
                            for (int i = 0; i < key.size(); i++)
                                same &= key.get(i).equals(of(has, reference, fields.get(i)));
                            out[0] |= same;
                        }
                    }
                },
                true);
        for (int i = 0; out[0] && i < key.size(); i++)
            ReflectionUtils.setField(
                    KEYS.get(holder.getClass()).get(reference + MARK + fields.get(i)), holder, key.get(i));
        return out[0];
    }

    /** Whether a list read here has a value object of the class of this one with the value in a field of its own. */
    static boolean inAListByField(EntityManager em, Object holder, String name, Object id) {
        PersistenceContext context = em.unwrap(SessionImplementor.class).getPersistenceContext();
        Field field = field(holder.getClass(), name);
        if (field == null || context.getEntry(holder) != null) return false;
        boolean[] out = {false};
        context.forEachCollectionEntry(
                (list, entry) -> {
                    if (out[0]
                            || entry.getLoadedPersister() == null
                            || entry.getLoadedPersister().getElementType().getReturnedClass() != holder.getClass())
                        return;
                    for (Object value : valuesOf(list, entry))
                        out[0] |= value != null
                                && value.getClass() == holder.getClass()
                                && id.equals(ReflectionUtils.getField(field, value));
                },
                true);
        return out[0];
    }

    /** Whether the value object is one a row read here holds itself, and so no entry of a list. */
    @SuppressWarnings("ReferenceEquality") // the value object itself, not one that says the same
    private boolean isOfARow(PersistenceContext context, Object value) {
        for (Map.Entry<Object, EntityEntry> row : context.reentrantSafeEntityEntries()) {
            for (Kept k : foundIn(row.getValue().getPersister()).its())
                if (k.holder(row.getKey()) == value) return true;
        }
        return false;
    }

    // ---- the references of a class ---------------------------------------------------------------

    private static Found foundIn(
            SessionFactoryImplementor factory, EntityPersister type, Map<String, List<Kept>> listed) {
        Found out = new Found(new ArrayList<>(), new ArrayList<>());
        walk(
                factory,
                type.getMappedClass(),
                type.getPropertyNames(),
                type.getPropertyTypes(),
                -1,
                List.of(),
                out,
                listed);
        return out;
    }

    private static void walk(
            SessionFactoryImplementor factory,
            Class<?> holder,
            String[] names,
            Type[] types,
            int at,
            List<Field> inside,
            Found out,
            Map<String, List<Kept>> listed) {
        for (int i = 0; i < names.length; i++) {
            int property = at < 0 ? i : at;
            Field field = field(holder, names[i]);
            if (field == null) continue;
            if (types[i] instanceof EntityType to) {
                String mark = names[i] + MARK;
                List<Field> keys = Arrays.stream(names)
                        .filter(name -> name.startsWith(mark))
                        .map(name -> KEYS.get(holder).get(name))
                        .toList();
                if (!keys.isEmpty()) out.its().add(new Kept(holder, property, inside, field, to, keys));
                continue;
            }
            List<Field> further = new ArrayList<>(inside);
            further.add(field);
            if (types[i] instanceof ComponentType value) {
                walk(
                        factory,
                        value.getReturnedClass(),
                        value.getPropertyNames(),
                        value.getSubtypes(),
                        property,
                        further,
                        out,
                        listed);
            } else if (types[i] instanceof CollectionType list
                    && list.getElementType(factory) instanceof ComponentType value) {
                Found entry = new Found(new ArrayList<>(), new ArrayList<>());
                walk(
                        factory,
                        value.getReturnedClass(),
                        value.getPropertyNames(),
                        value.getSubtypes(),
                        0,
                        List.of(),
                        entry,
                        listed);
                if (entry.its().isEmpty()) continue;
                out.lists().add(further);
                listed.put(list.getRole(), entry.its());
            }
        }
    }

    private static Field field(Class<?> type, String name) {
        Field out = ReflectionUtils.findField(type, name);
        if (out != null) ReflectionUtils.makeAccessible(out);
        return out;
    }

    private Found foundIn(EntityPersister type) {
        return found.getOrDefault(type.getEntityName(), new Found(List.of(), List.of()));
    }

    private List<Kept> listedIn(CollectionEntry entry) {
        CollectionPersister type = entry == null ? null : entry.getCurrentPersister();
        if (type == null && entry != null) type = entry.getLoadedPersister();
        return type == null ? List.of() : listed.getOrDefault(type.getRole(), List.of());
    }

    /** The values in the list, read where it has not been. */
    private static List<Object> valuesOf(PersistentCollection<?> list, CollectionEntry entry) {
        CollectionPersister type =
                entry.getCurrentPersister() != null ? entry.getCurrentPersister() : entry.getLoadedPersister();
        if (!list.wasInitialized()) list.forceInitialization();
        List<Object> out = new ArrayList<>();
        for (Iterator<?> each = list.entries(type); each.hasNext(); ) out.add(list.getElement(each.next()));
        return out;
    }

    // ---- registered ------------------------------------------------------------------------------

    @Override
    public void integrate(Metadata metadata, BootstrapContext context, SessionFactoryImplementor factory) {
        // Once the factory is made: after every other listener, so that each of them sees the update as it was written.
        factory.addObserver(this);
    }

    @Override
    public void sessionFactoryCreated(SessionFactory made) {
        SessionFactoryImplementor factory = made.unwrap(SessionFactoryImplementor.class);
        List<Class<?>> types = new ArrayList<>();
        factory.getMappingMetamodel().forEachEntityDescriptor(type -> {
            Found its = foundIn(factory, type, listed);
            if (its.its().isEmpty() && its.lists().isEmpty()) return;
            found.put(type.getEntityName(), its);
            types.add(type.getMappedClass());
            for (Kept k : its.its()) types.add(k.holder());
        });
        if (found.isEmpty()) return;
        listed.values().forEach(its -> its.forEach(k -> types.add(k.holder())));
        found.values().forEach(its -> its.its().forEach(HiddenKeys::holds));
        listed.values().forEach(its -> its.forEach(HiddenKeys::holds));
        EventListenerRegistry listeners = factory.getServiceRegistry().getService(EventListenerRegistry.class);
        listeners.appendListeners(EventType.POST_LOAD, this);
        listeners.appendListeners(EventType.PRE_UPDATE, this);
        listeners.appendListeners(EventType.POST_UPDATE, this);
        if (!listed.isEmpty()) {
            listeners.appendListeners(EventType.INIT_COLLECTION, this);
            // Before the others: they are to see the list as it is written, and it is not said to be written before.
            listeners.prependListeners(EventType.PRE_COLLECTION_RECREATE, this);
            listeners.prependListeners(EventType.PRE_COLLECTION_UPDATE, this);
            listeners.appendListeners(EventType.POST_COLLECTION_RECREATE, this);
            listeners.appendListeners(EventType.POST_COLLECTION_UPDATE, this);
        }
        KEPT.addAll(types);
    }

    private static void holds(Kept k) {
        for (Field field : k.inside())
            INSIDE.computeIfAbsent(field.getDeclaringClass(), c -> ConcurrentHashMap.newKeySet())
                    .add(field.getName());
    }

    @Override
    public void disintegrate(SessionFactoryImplementor factory, SessionFactoryServiceRegistry registry) {}

    /** The entities of the factory with such an attribute that this listener does not keep, by name. */
    public static Set<String> notKept(SessionFactoryImplementor factory) {
        Set<String> out = new TreeSet<>();
        factory.getMappingMetamodel().forEachEntityDescriptor(type -> {
            if (KEPT.contains(type.getMappedClass())) return;
            Found its = foundIn(factory, type, new TreeMap<>());
            if (!its.its().isEmpty() || !its.lists().isEmpty())
                out.add(type.getMappedClass().getSimpleName());
        });
        return out;
    }

    // ---- a row, read and written -----------------------------------------------------------------

    @Override
    public void onPostLoad(PostLoadEvent event) {
        Found its = foundIn(event.getPersister());
        for (Kept k : its.its()) {
            Object holder = k.holder(event.getEntity());
            if (holder != null && k.row(holder) != null) k.forget(holder);
        }
        for (List<Field> inside : its.lists()) {
            if (follow(event.getEntity(), inside) instanceof PersistentCollection<?> list && list.wasInitialized())
                settle(list, event.getSession().getPersistenceContext().getCollectionEntry(list), Set.of());
        }
    }

    @Override
    public boolean onPreUpdate(PreUpdateEvent event) {
        List<Kept> its = foundIn(event.getPersister()).its();
        // A StatelessSession of Hibernate 6.5 and 6.6 is not said: its update is as without this listener.
        if (its.isEmpty() || event.getSession() == null) return false;
        boolean written = false;
        Object[] state = event.getState();
        for (Kept k : its) {
            Object holder = k.holder(event.getEntity());
            Object named = holder == null || k.row(holder) != null ? null : named(event.getSession(), k, holder);
            if (named == null) continue;
            // What is written, and not the entity: that says null, as it was read. A value object is the entity's own.
            if (!k.inside().isEmpty()) {
                Type value = event.getPersister().getPropertyTypes()[k.at()];
                state[k.at()] = value.deepCopy(state[k.at()], event.getSession().getFactory());
            }
            note(k, state, named);
            written = true;
        }
        MODE.remove();
        CacheMode mode = event.getSession().getCacheMode();
        if (written && event.getPersister().canWriteToCache() && mode.isPutEnabled()) {
            // Not into the second-level cache: made from there, the row looks for the hidden one and is not found
            // itself.
            MODE.set(mode);
            event.getSession().setCacheMode(mode.isGetEnabled() ? CacheMode.GET : CacheMode.IGNORE);
        }
        return false;
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        List<Kept> its = foundIn(event.getPersister()).its();
        if (its.isEmpty() || event.getSession() == null) return;
        CacheMode mode = MODE.get();
        if (mode != null) event.getSession().setCacheMode(mode);
        MODE.remove();
        EntityEntry entry = event.getSession().getPersistenceContext().getEntry(event.getEntity());
        Object[] noted = entry == null ? null : entry.getLoadedState();
        for (Kept k : its) {
            Object holder = k.holder(event.getEntity());
            if (holder == null) continue;
            // Names a row that is read now: the hidden one is gone from it.
            if (k.row(holder) != null) k.forget(holder);
            // Noted as the entity says it, or the next flush would take the difference for a change.
            else if (noted != null) note(k, noted, null);
        }
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister type) {
        return false;
    }

    // ---- a list of values, read and written ------------------------------------------------------

    @Override
    public void onInitializeCollection(InitializeCollectionEvent event) {
        PersistenceContext context = event.getSession().getPersistenceContext();
        CollectionEntry entry = context.getCollectionEntry(event.getCollection());
        if (listedIn(entry).isEmpty()) return;
        settle(event.getCollection(), entry, Set.of());
        CollectionPersister type = entry.getLoadedPersister();
        if (type.getBatchSize() <= 1 && !type.isSubselectLoadable()) return;
        // Read with it, and not said.
        context.forEachCollectionEntry(
                (list, its) -> {
                    if (list.wasInitialized()) settle(list, its, Set.of());
                },
                true);
    }

    @Override
    public void onPreRecreateCollection(PreCollectionRecreateEvent event) {
        beforeWritten(event.getSession(), event.getCollection());
    }

    @Override
    public void onPreUpdateCollection(PreCollectionUpdateEvent event) {
        beforeWritten(event.getSession(), event.getCollection());
    }

    @Override
    public void onPostRecreateCollection(PostCollectionRecreateEvent event) {
        afterWritten(event.getSession(), event.getCollection());
    }

    @Override
    public void onPostUpdateCollection(PostCollectionUpdateEvent event) {
        afterWritten(event.getSession(), event.getCollection());
    }

    private void beforeWritten(SharedSessionContractImplementor session, PersistentCollection<?> list) {
        NAMED.remove();
        CollectionEntry entry =
                session == null ? null : session.getPersistenceContext().getCollectionEntry(list);
        List<Kept> its = listedIn(entry);
        if (its.isEmpty() || !list.wasInitialized()) return;
        Set<Object> named = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object value : valuesOf(list, entry)) {
            for (Kept k : its) {
                Object holder = k.holder(value);
                Object row = holder == null || k.row(holder) != null ? null : named(session, k, holder);
                if (row == null) continue;
                k.name(holder, row);
                named.add(row);
            }
        }
        NAMED.set(named);
    }

    private void afterWritten(SharedSessionContractImplementor session, PersistentCollection<?> list) {
        Set<Object> named = NAMED.get();
        NAMED.remove();
        if (named != null) settle(list, session.getPersistenceContext().getCollectionEntry(list), named);
    }

    /**
     * The values of a list say none for a hidden row, and no key for one that is read - and so does what Hibernate has
     * noted of them, or the next flush would take the difference for a change.
     */
    private void settle(PersistentCollection<?> list, CollectionEntry entry, Set<Object> named) {
        List<Kept> its = listedIn(entry);
        if (its.isEmpty()) return;
        List<Object> values = valuesOf(list, entry);
        if (entry.getSnapshot() instanceof Map<?, ?> noted) values.addAll(noted.values());
        else if (entry.getSnapshot() instanceof Collection<?> noted) values.addAll(noted);
        for (Object value : values) {
            for (Kept k : its) {
                Object holder = k.holder(value);
                Object row = holder == null ? null : k.row(holder);
                if (row == null) continue;
                if (named.contains(row)) k.name(holder, null);
                else k.forget(holder);
            }
        }
    }

    // ---- the hidden row --------------------------------------------------------------------------

    /**
     * The hidden row, for its key alone: a reference that no session knows, or a query after it would find this one in the
     * place of the null. Where Hibernate makes none of the class, an object with the key.
     */
    private static Object named(SharedSessionContractImplementor session, Kept k, Object holder) {
        EntityPersister target =
                session.getFactory().getMappingMetamodel().getEntityDescriptor(k.to().getAssociatedEntityName());
        Object key = null;
        Object row = null;
        boolean path = false;
        if (k.keys().size() == 1) {
            key = ReflectionUtils.getField(k.keys().get(0), holder);
            if (key == null) return null;
            path = suffix(k, k.keys().get(0)).indexOf(MARK) >= 0;
        }
        if (key == null || !target.hasProxy() || path) {
            row = rowOf(target.getMappedClass());
            if (row == null) return null;
            for (Field its : k.keys()) {
                Object part = ReflectionUtils.getField(its, holder);
                if (part == null || !setPath(row, suffix(k, its), part)) return null;
            }
        }
        if (!target.hasProxy()) return row;
        return target.createProxy(path ? row : key != null ? key : target.getIdentifier(row, session), session);
    }

    /** The field of the key's name after the reference: {@code cardId}, or {@code seat$kind} for a key that is a relation. */
    private static String suffix(Kept k, Field its) {
        return its.getName().substring(k.reference().getName().length() + 1);
    }

    /** Sets the value at the field, or at the fields a relation key is held by: seat$kind -> row.seat.kind. */
    private static boolean setPath(Object row, String path, Object value) {
        String[] parts = path.split(java.util.regex.Pattern.quote(String.valueOf(MARK)), -1);
        Object at = row;
        for (int i = 0; i < parts.length; i++) {
            Field f = field(at.getClass(), parts[i]);
            if (f == null) return false;
            if (i == parts.length - 1) {
                ReflectionUtils.setField(f, at, value);
                return true;
            }
            Object next = rowOf(f.getType());
            if (next == null) return false;
            ReflectionUtils.setField(f, at, next);
            at = next;
        }
        return false;
    }

    private static Object rowOf(Class<?> type) {
        try {
            Constructor<?> made = type.getDeclaredConstructor();
            ReflectionUtils.makeAccessible(made);
            return made.newInstance();
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
