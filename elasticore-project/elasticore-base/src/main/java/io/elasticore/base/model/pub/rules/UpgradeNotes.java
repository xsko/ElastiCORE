package io.elasticore.base.model.pub.rules;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What a generation run found that 3.1 writes differently from 3.0 in this
 * project (issue 406): the rules that write it say so here as they run, and
 * elcoreMigrationCheck lists it in its report. Facts only - recording changes
 * nothing that is generated. Cleared at the start of each run.
 */
public final class UpgradeNotes {

    /** The kinds of change a rule records. */
    public enum Kind {
        /** A DTO field that carries a whole row for the holder's readers (issue 321): key Holder.field. */
        CARRIED_ROW,
        /**
         * A layered JPA DTO field that holds an embedded value as its embeddable's DTO, which 3.0 left out (issue
         * 484): key [domain] Dto.field, value the DTO it holds.
         */
        EMBEDDED_DTO,
        /** A CoreService method an owned service may clash with (issue 217): key Entity#method, value the row type. */
        CLEAN_PAIR,
        /**
         * A method every CoreService has for its extension service to override (ServiceHooks), which an owned service
         * may have already: key Entity#method, value its signature.
         */
        SERVICE_HOOK,
        /** An @OneToOne(mappedBy) side the v3 JPA code maps without a column (issue 407). */
        INVERSE_ONE_TO_ONE,
        /**
         * An enumeration field whose @column 3.0 did not read: key [domain] Entity.field, value the column it was in
         * TAB the one it is in now.
         */
        NAMED_COLUMN,
        /** A layered entity whose states: are written in its CoreService (issue 320). */
        LAYERED_LIFECYCLE,
        /** A search DTO field whose @search(words: ...) MyBatis or MongoDB now applies (issue 410): value mode TAB paths. */
        WORDS_SEARCH,
        /**
         * A field marked @transient, which the 3.0 code stored over JPA and MongoDB: key [Domain] Entity.field, value
         * where, "table" or "document".
         */
        TRANSIENT,
        /**
         * A gRPC client method that takes or returns a dto: class, or takes no parameter, where 3.0 used the
         * messages (issue 485): key Client.rpc, value the DTO taken (empty: the message; "-": no parameter) TAB the
         * DTO returned (empty: the message).
         */
        GRPC_CLIENT
    }

    private static final Map<Kind, Map<String, String>> NOTES = new EnumMap<Kind, Map<String, String>>(Kind.class);

    private UpgradeNotes() {}

    /** Records one finding; the first value said for a key is kept. */
    public static synchronized void record(Kind kind, String key, String value) {
        Map<String, String> notes = NOTES.get(kind);
        if (notes == null) {
            notes = new LinkedHashMap<String, String>();
            NOTES.put(kind, notes);
        }
        if (!notes.containsKey(key)) notes.put(key, value == null ? "" : value);
    }

    /** The findings of a kind, by key, in the order they were recorded. */
    public static synchronized Map<String, String> of(Kind kind) {
        Map<String, String> notes = NOTES.get(kind);
        return notes == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<String, String>(notes);
    }

    /** Forgets every finding: a run starts with none. */
    public static synchronized void reset() {
        NOTES.clear();
    }
}
