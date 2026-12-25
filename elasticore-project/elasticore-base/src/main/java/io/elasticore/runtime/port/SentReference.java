package io.elasticore.runtime.port;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A relation in what an HTTP port sends, and what goes out of the row it refers to: its key and its plain fields. The
 * generator writes one for each relation the bodies of the port reach; the port runtime reads them when it writes a body.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(SentReference.List.class)
public @interface SentReference {

    /** The class that has the relation. */
    Class<?> of();

    /** The relation's field, of one row or of a list. */
    String field();

    /** The key of the row: what goes out of one that is not read from the database yet. */
    String[] key();

    /** What goes out of the row, the key with it. */
    String[] sends();

    /** Several of them on one port. */
    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @interface List {
        SentReference[] value();
    }
}
