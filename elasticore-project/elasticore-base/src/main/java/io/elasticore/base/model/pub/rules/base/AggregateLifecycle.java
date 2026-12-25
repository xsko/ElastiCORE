package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What JPA did for an aggregate by itself, said in the aggregate's code for a
 * store that has no such moments of its own: MyBatis (mybatis-ddd) and
 * MongoDB (mongo-ddd, issue 412).
 *
 * The domain rules write a root's moments as JPA marks them - {@code @PrePersist} and
 * {@code @PreUpdate} on its invariants listener, {@code @PreRemove} on the flag that tells its
 * members it is being deleted and on its lifecycle's delete guard, {@code @PostLoad}
 * and {@code @PostPersist} on the flag that seals its creation values, Spring Data's
 * {@code @DomainEvents} on the events it raised. Neither store calls them. So the
 * root implements io.elasticore.springboot3.domain.Lifecycle, whose methods
 * call the same code, and the generated repository adapter calls those where
 * JPA would; the annotations go, and with them every import of JPA (and,
 * for the events, of Spring Data) from the domain.
 */
public final class AggregateLifecycle {

    private AggregateLifecycle() {}

    /** The runtime interface a root implements. */
    public static final String LIFECYCLE = "io.elasticore.springboot3.domain.Lifecycle";

    /** The JPA callbacks a class body may carry, and the Lifecycle method that calls the method under each. */
    private static final Map<String, String> CALLBACKS = new LinkedHashMap<String, String>();

    static {
        CALLBACKS.put("PrePersist", "beforeInsert");
        CALLBACKS.put("PreUpdate", "beforeUpdate");
        CALLBACKS.put("PreRemove", "beforeDelete");
        CALLBACKS.put("PostLoad", "afterLoad");
        CALLBACKS.put("PostPersist", "afterInsert");
        CALLBACKS.put("DomainEvents", "pendingEvents");
        CALLBACKS.put("AfterDomainEventPublication", "eventsPublished");
    }

    private static final Pattern COMMA = Pattern.compile(",");

    private static final Pattern ANNOTATION = Pattern.compile(
            "^\\s*@((?:jakarta|javax)\\.persistence\\.|org\\.hibernate\\.[a-z.]*|org\\.springframework\\.data\\.[a-z.]*)?([A-Z][A-Za-z]*)(\\(.*\\))?\\s*$");
    private static final Pattern METHOD =
            Pattern.compile("^\\s*(?:public |protected |private )?[\\w.<>, ]+\\s(\\w+)\\(\\s*\\)\\s*\\{\\s*$");
    /** A Kotlin method without parameters: fun x() {, fun x(): T =, with any modifiers. */
    private static final Pattern KT_METHOD = Pattern.compile(
            "^\\s*(?:(?:public|protected|private|internal|open|override|final)\\s+)*fun\\s+(\\w+)\\(\\s*\\)(?:\\s*:\\s*[\\w.<>?, ]+)?\\s*[{=]\\s*$");

    /** The store a root is written for: which annotations and imports are the persistence API's. */
    public enum Store {
        /** MyBatis: no JPA, no Spring Data in the domain at all. */
        MYBATIS("mybatis"),
        /**
         * MongoDB: no JPA; Spring Data's mapping (@Id, @Version, @Document, @Transient) stays,
         * its event annotations go.
         */
        MONGO("mongo");

        private final String mode;

        Store(String mode) {
            this.mode = mode;
        }

        /** The word env.yml says the store with. */
        public String mode() {
            return mode;
        }

        /** Whether a type is the persistence API's, which this store's domain code does not have. */
        public boolean persistenceType(String fqcn) {
            if (fqcn.startsWith("jakarta.persistence.")
                    || fqcn.startsWith("javax.persistence.")
                    || fqcn.startsWith("org.hibernate.")
                    || fqcn.startsWith("native:")) {
                return true;
            }
            if (this == MYBATIS) return fqcn.startsWith("org.springframework.data.");
            return fqcn.startsWith("org.springframework.data.jpa.")
                    || fqcn.equals("org.springframework.data.domain.DomainEvents")
                    || fqcn.equals("org.springframework.data.domain.AfterDomainEventPublication");
        }

        /** Whether an annotation line (its qualifier, or null, and its name) is the persistence API's. */
        boolean annotation(String qualifier, String name) {
            if (this == MYBATIS) {
                if (qualifier != null) return true;
                return CALLBACKS.containsKey(name)
                        || "Transient".equals(name)
                        || "PostUpdate".equals(name)
                        || "PostRemove".equals(name);
            }
            if (qualifier != null && qualifier.startsWith("org.springframework.data.")) {
                return !qualifier.startsWith("org.springframework.data.mongodb.")
                        && !qualifier.startsWith("org.springframework.data.annotation.")
                        && (qualifier.startsWith("org.springframework.data.jpa.") || CALLBACKS.containsKey(name));
            }
            if (qualifier != null) return !"Transient".equals(name);
            return CALLBACKS.containsKey(name) || "PostUpdate".equals(name) || "PostRemove".equals(name);
        }

        /**
         * The line an annotation line becomes: unchanged, or - MongoDB - JPA's @Transient written as
         * Spring Data's, so a field JPA leaves out MongoDB leaves out too.
         */
        String rewrite(String line, String qualifier, String name) {
            if (this == MONGO
                    && "Transient".equals(name)
                    && (qualifier == null || !qualifier.startsWith("org.springframework.data."))) {
                return line.replaceFirst("@[\\w.]*Transient", "@org.springframework.data.annotation.Transient");
            }
            return line;
        }
    }

    /**
     * Rewrites a root's (or a member's) body: the persistence annotations go - each callback's method is
     * remembered under the Lifecycle method that calls it - and the imports of them; a root of the store
     * implements Lifecycle with those methods, its invariants listener checked before an insert and an
     * update, and its blind indexes written then too.
     *
     * @param listeners the entity listeners the domain rules named, comma-separated, or null
     * @param root      whether the aggregate has moments the adapter calls: a root of the store's domain
     */
    // Empty parts, trailing ones included, are skipped or dropped anyway: split as it is.
    @SuppressWarnings("StringSplitter")
    public static void write(EntitySpec e, SourceCode c, Store store, String listeners, boolean root) {
        boolean kotlin = c.syntax() == Syntax.KOTLIN;
        final Map<String, List<String>> hooks = new LinkedHashMap<String, List<String>>();
        final String[] pending = {null};
        c.rewriteVarLines("fieldList", line -> {
            Matcher a = ANNOTATION.matcher(line);
            if (a.matches() && store.annotation(a.group(1), a.group(2))) {
                String hook = CALLBACKS.get(a.group(2));
                if (hook != null) pending[0] = hook;
                return null;
            }
            if (a.matches()) return store.rewrite(line, a.group(1), a.group(2));
            if (pending[0] != null) {
                Matcher m = (kotlin ? KT_METHOD : METHOD).matcher(line);
                if (m.matches()) {
                    String call = "pendingEvents".equals(pending[0])
                            ? (kotlin ? "return " + m.group(1) + "()" : "return " + m.group(1) + "();")
                            : (kotlin ? m.group(1) + "()" : m.group(1) + "();");
                    hooks.computeIfAbsent(pending[0], k -> new ArrayList<String>())
                            .add(call);
                    pending[0] = null;
                }
            }
            return line;
        });
        String imports = c.varValue("importList");
        if (imports != null) c.var("importList", withoutPersistence(imports, store));

        // A member with a behaviour class keeps what it was made with once it is stored, as over JPA: the adapter
        // says when it has read or written one. Its other moments are its root's.
        boolean member =
                !root && !e.aggregateRoot() && io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules.splits(e);
        if (!root && !member) return;
        if (member) {
            hooks.keySet().retainAll(java.util.Arrays.asList("afterLoad", "afterInsert"));
            listeners = null;
        }
        String name = e.getName();
        if (listeners != null && !listeners.isEmpty()) {
            for (String listener : COMMA.split(listeners)) {
                if (listener.equals(name + "Invariants")) {
                    String check = kotlin
                            ? String.format("%s().check(this as %s)", listener, name)
                            : String.format("new %s().check((%s) this);", listener, name);
                    hooks.computeIfAbsent("beforeInsert", k -> new ArrayList<String>())
                            .add(0, check);
                    hooks.computeIfAbsent("beforeUpdate", k -> new ArrayList<String>())
                            .add(0, check);
                } else if (!listener.equals("AuditingEntityListener")
                        // The blind index listener's moment is added below, from the fields themselves.
                        && !listener.equals(EncryptRules.LISTENER_NAME)) {
                    ModelCheck.warn(String.format(
                            "[%s] %s: the entity listener %s is JPA's to call; under mode: %s nothing calls it",
                            e.domainClassName(), name, listener, store.mode()));
                }
            }
        }
        if (!member && !EncryptRules.indexes(e).isEmpty()) {
            // The blind indexes, written just before the row is (EncryptRules), as JPA's listener does.
            String index = kotlin ? "indexEncrypted()" : "indexEncrypted();";
            hooks.computeIfAbsent("beforeInsert", k -> new ArrayList<String>()).add(index);
            hooks.computeIfAbsent("beforeUpdate", k -> new ArrayList<String>()).add(index);
        }
        // A class that extends this one calls its moments before its own (below), so it has them all.
        if (hooks.isEmpty() && !e.isExtendedEntity()) return;

        String declaration = c.varValue("classDeclaration");
        if (kotlin) {
            if (declaration != null) {
                c.var("classDeclaration", declaration.replaceFirst("\\s*\\{\\s*$", ", " + LIFECYCLE + " {"));
            }
        } else if (declaration != null && declaration.contains(" implements ")) {
            c.var("classDeclaration", declaration.replace(" implements ", " implements " + LIFECYCLE + ", "));
        } else if (declaration != null) {
            c.var("classDeclaration", declaration.replaceFirst("\\s*\\{\\s*$", " implements " + LIFECYCLE + " {"));
        }
        if (hooks.isEmpty()) return;
        c.varLine("fieldList", "")
                .varLine(
                        "fieldList",
                        String.format(
                                "// The moments JPA would mark; the %s repository adapter calls them.",
                                store == Store.MYBATIS ? "MyBatis" : "MongoDB"));
        for (Map.Entry<String, List<String>> h : hooks.entrySet()) {
            boolean events = "pendingEvents".equals(h.getKey());
            String signature;
            if (kotlin) {
                signature = events
                        ? "override fun pendingEvents(): MutableCollection<Any> {"
                        : "override fun " + h.getKey() + "() {";
            } else {
                signature = events
                        ? "public java.util.Collection<Object> pendingEvents() {"
                        : "public void " + h.getKey() + "() {";
            }
            c.varLine("fieldList", "");
            if (!kotlin) c.varLine("fieldList", "@Override");
            c.varLine("fieldList", "%s", signature);
            if (!events && e.entityAbove() != null) {
                // Kotlin asks which of the two a class has them from: the interface it declares, or its parent.
                String above = kotlin ? "super<" + e.parentName() + ">." : "super.";
                c.varLine("fieldList", "    %s%s()%s", above, h.getKey(), kotlin ? "" : ";");
            }
            for (String call : h.getValue()) {
                c.varLine("fieldList", "    %s", kotlin && events ? call + ".toMutableList()" : call);
            }
            c.varLine("fieldList", "}");
        }
    }

    /** A class whose body JPA called (an invariants class, a removal check): the check stays, its JPA marks go. */
    public static void plainBody(SourceCode c, Store store) {
        c.rewriteVarLines("bodyList", line -> {
            Matcher a = ANNOTATION.matcher(line);
            return a.matches() && store.annotation(a.group(1), a.group(2)) ? null : line;
        });
        String imports = c.varValue("importList");
        if (imports != null) c.var("importList", withoutPersistence(imports, store));
        String annotations = c.varValue("classAnnotationList");
        if (annotations != null) c.var("classAnnotationList", withoutPersistence(annotations, store));
    }

    /** Lines of text without those that import or name the persistence API the store does not have. */
    public static String withoutPersistence(String text, Store store) {
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\\r?\\n", -1)) {
            String t = line.trim();
            if (t.startsWith("import ")
                    && store.persistenceType(t.substring(7).replace(";", "").trim())) continue;
            if (t.startsWith("@jakarta.persistence.")
                    || t.startsWith("@javax.persistence.")
                    || t.startsWith("@org.hibernate.")
                    || t.startsWith("@EntityListeners")) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        return sb.toString();
    }
}
