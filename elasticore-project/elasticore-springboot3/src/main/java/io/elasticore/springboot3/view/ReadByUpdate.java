package io.elasticore.springboot3.view;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the request of an update said in the fields a create and an update do not read alike, by the DTO it said it in:
 * whether that DTO is a member the root holds or a new one is known later, to the mapper ({@link RequestView#asNew}).
 *
 * <p>By the object itself, not by its equals, and no longer than the object: the DTO is held weakly, and what it said is
 * no way back to it - a request is a tree.
 */
final class ReadByUpdate {

    /** What a DTO said, and whether the request has read it as a new one already: an entry of a list replaced whole. */
    private record Said(Map<Field, Object> values, boolean asNew) {}

    private static final Map<Key, Said> SAID = new ConcurrentHashMap<>();

    private static final ReferenceQueue<Object> GONE = new ReferenceQueue<>();

    private ReadByUpdate() {}

    static void keep(Object dto, Map<Field, Object> said, boolean asNew) {
        for (Object gone = GONE.poll(); gone != null; gone = GONE.poll()) SAID.remove(gone);
        SAID.put(new Key(dto, GONE), new Said(said, asNew));
    }

    /** What the DTO said, once; null for one no update's request brought, or that is read the other way. */
    static Map<Field, Object> take(Object dto, boolean asNew) {
        Key key = new Key(dto, null);
        Said said = SAID.get(key);
        if (said == null || said.asNew() != asNew) return null;
        SAID.remove(key);
        return said.values();
    }

    private static final class Key extends WeakReference<Object> {

        private final int hash;

        Key(Object dto, ReferenceQueue<Object> gone) {
            super(dto, gone);
            this.hash = System.identityHashCode(dto);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        // The DTO itself, not one that says the same: two entries of a list may be equal.
        @SuppressWarnings("ReferenceEquality")
        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            Object dto = get();
            return dto != null && other instanceof Key key && key.get() == dto;
        }
    }
}
