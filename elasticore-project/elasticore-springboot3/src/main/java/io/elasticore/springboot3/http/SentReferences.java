package io.elasticore.springboot3.http;

import io.elasticore.runtime.port.SentReference;
import io.elasticore.springboot3.entity.Proxies;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The relations in the bodies of one port, as its interface declares them ({@link SentReference}). A body is a request:
 * its own fields go out as they are. A row it refers to is not: of it the port sends what the declaration names.
 * HttpCodecs, of which there is one for each Jackson, asks here while it writes.
 */
final class SentReferences {

    private final SentReference[] references;

    private SentReferences(SentReference[] references) {
        this.references = references;
    }

    static SentReferences of(Class<?> port) {
        return new SentReferences(port.getAnnotationsByType(SentReference.class));
    }

    boolean isEmpty() {
        return references.length == 0;
    }

    /** The relation a getter or a field reads, by the class that declares it; null for any other. */
    SentReference readBy(Class<?> declaring, String member) {
        for (SentReference reference : references) {
            // Declared in a class above it, or again in one below: a lazy proxy, a class of the project's own.
            boolean there =
                    declaring.isAssignableFrom(reference.of()) || reference.of().isAssignableFrom(declaring);
            if (there && (member.equals(reference.field()) || member.equals(getter(reference.field())))) {
                return reference;
            }
        }
        return null;
    }

    private static String getter(String field) {
        return "get" + Character.toUpperCase(field.charAt(0)) + field.substring(1);
    }

    /** What goes out of a row: of one that is not read yet the key alone, which it has without a query. */
    static Set<String> names(SentReference reference, Object row) {
        return new LinkedHashSet<>(Arrays.asList(Proxies.isUnread(row) ? reference.key() : reference.sends()));
    }
}
