package io.elasticore.base.model.pub.rules.ddd;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.ValueReference;
import io.elasticore.base.model.pub.rules.base.RuleText;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * What a reference across an aggregate boundary may do.
 *
 * The rule an aggregate exists to enforce is that one transaction changes one
 * aggregate. A reference to another root is where that gets broken, and it
 * gets broken two ways: by cascading a write through it, and by loading the
 * other aggregate eagerly so that having it in hand invites the write.
 *
 * Both are annotations on the field, so both can be answered here.
 *
 * Which references cross a boundary needs nothing new to be declared. Inside
 * an aggregate the DSL already says so with a cascading relation - that is
 * what {@link EntitySpec#aggregateRoot()} reads - so a relation WITHOUT
 * cascade is, by the same reading, a reference to something outside.
 *
 * A collection of things outside the aggregate is answered the same way and
 * for the same reason. Holding other roots is what invites loading a dozen
 * aggregates and changing them together, so the way to change them is taken
 * away: the list can be read, and each of its elements is written through the
 * root that owns it. Reading is left alone, because a view that spans
 * aggregates is what a read model is for.
 *
 * What this deliberately does not do is replace the reference with the other
 * root's identity, which is the form the pattern is usually stated in. That
 * changes the field's type, and the mapper, the DTO and the Q class are
 * generated from the same spec by rules that would still see the old one. It
 * is a spec-level change, not a source-level one, and is left out rather than
 * half-done. Severing the write path is the part that carries the guarantee;
 * the identity field is the part that makes it obvious.
 *
 * Ordered before the file shell, which renders the field block at 90.
 */
public class DddReferenceRules implements CodeRules, io.elasticore.base.model.pub.rules.ReferencesById {

    private static final String JPA = "jakarta.persistence.%s";

    /**
     * A relation into another domain is a relation into another bounded
     * context: the two models then share a table's shape and change together,
     * which is what separating them was meant to stop. It still generates -
     * a model mid-migration has such references - but it is said, once per
     * field, with the way out: keep the other context's identity in a column
     * of its own and ask that context through a port (the port DSL), which is
     * where its language is translated into this one.
     */
    @Rule(value = "ddd-reference-context", target = "entity", order = 3)
    void crossContextReference(EntitySpec e) {
        for (FieldSpec f : e.ownFields()) {
            String type = f.coreItemType();
            if (type == null || f.isBaseType() || e.isKnownEntity(type) || !f.isEntityRef()) continue;
            // A value object has no identity to keep: it is a value both contexts write the same way.
            if (e.isEmbeddableType(type)) continue;
            String key = e.domainClassName() + "." + e.getName() + "." + f.name();
            if (!SourceCode.firstInRun("context", key)) continue;
            io.elasticore.base.util.ConsoleLog.printDslWarn(String.format(
                    "[ddd] %s.%s refers to %s of another domain - another bounded context. Keep its identity"
                            + " in a column (e.g. %sId) and reach it through a port, which translates its model"
                            + " into this one; a direct relation couples the two models.",
                    e.getName(), f.name(), type, Character.toLowerCase(type.charAt(0)) + type.substring(1)));
        }
    }

    @Rule(value = "ddd-reference", target = "entity", order = 82, phase = Rule.Phase.TAIL)
    void crossAggregateReference(EntitySpec e) {
        if (e.hasMeta("embeddable")) return;

        SourceCode c = ctx(e);
        for (FieldSpec f : e.ownFields()) {
            if (!crossesBoundary(e, f)) continue;

            if (f.isList()) {
                sealCollectionOfOthers(c, e, f);
                continue;
            }

            c.addImport(JPA, "FetchType");
            String byId = f.dslValue("idref");
            if (byId != null && !byId.isEmpty()) {
                // The reference is the id field; this is the same column,
                // joined read-only, for queries and for reading.
                c.field(f)
                 .merge(AnnoCode.of(JPA, relationOf(f)).valRaw("fetch", "FetchType.LAZY"))
                 .comment("Another aggregate, to read. The reference is %s; change that to point elsewhere.", byId);
                if (e.isMappedSuperclass()) keyIsReadWhenStored(e, c, byId);
                if (e.isMappedSuperclass() && c.syntax() == Syntax.KOTLIN) keepSetterKt(e, c, f, byId);
                else readOnly(c, e, f);
                continue;
            }
            c.field(f)
             .merge(AnnoCode.of(JPA, relationOf(f)).valRaw("fetch", "FetchType.LAZY"))
             .comment("Another aggregate: referenced, never written through.");
        }
    }

    /**
     * The row the code sets may be a new one, whose key the database gives when it is saved - before this row or after
     * it. So the key's getter answers with the one the row has by then (keepSetter), and each store reads the getter:
     * MyBatis does, the other two are told to.
     */
    private static void keyIsReadWhenStored(EntitySpec e, SourceCode c, String byId) {
        FieldSpec id = own(e, byId);
        if (id == null || io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)) return;
        if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) {
            c.field(id)
                    .ensure(AnnoCode.of("org.springframework.data.annotation.AccessType")
                            .valRaw("value", "AccessType.Type.PROPERTY"));
            return;
        }
        c.field(id)
                .ensure(AnnoCode.of("org.hibernate.annotations.AttributeAccessor")
                        .valRaw("strategy", c.syntax().classLiteral("io.elasticore.springboot3.entity.ReadByGetter")));
    }

    private static FieldSpec own(EntitySpec e, String name) {
        for (FieldSpec f : e.ownFields()) if (f.name().equals(name)) return f;
        return null;
    }

    /**
     * Before 3.1 a relation of an @abstract class stayed an object, and the application's own code sets it: that code goes
     * on compiling, and what it sets is the reference. After the file shell (90), in Java; Kotlin's is the property's own.
     */
    @Rule(value = "ddd-reference-inherited-setter", target = "entity", order = 94, phase = Rule.Phase.TAIL)
    void keepSetter(EntitySpec e) {
        SourceCode c = ctx(e);
        if (!e.isMappedSuperclass() || c.syntax() != Syntax.JAVA) return;
        for (FieldSpec f : e.ownFields()) {
            String byId = f.dslValue("idref");
            if (byId == null || byId.isEmpty() || !crossesBoundary(e, f)) continue;
            String id = cap(byId);
            c.varLine("fieldList", "")
                    .varLine("fieldList", "/**")
                    .varLine("fieldList", " * Points at another %s.", f.typeName())
                    .varLine(
                            "fieldList", " * @deprecated since 3.1 the reference is %s: call {@link #set%s}.", byId, id)
                    .varLine("fieldList", " */")
                    .varLine("fieldList", "@Deprecated")
                    .varLine("fieldList", "public void set%s(%s %s) {", f.capitalName(), f.typeName(), f.name())
                    .varLine("fieldList", "    this.%s = %s;", f.name(), f.name())
                    .varLine(
                            "fieldList",
                            "    this.%s = %s == null ? null : %s.get%s();",
                            byId,
                            f.name(),
                            f.name(),
                            cap(e.keyFieldOf(f.coreItemType())))
                    .varLine("fieldList", "}");
            FieldSpec key = own(e, byId);
            if (key == null) continue;
            String given = f.name() + ".get" + cap(e.keyFieldOf(f.coreItemType())) + "()";
            c.varLine("fieldList", "")
                    .varLine(
                            "fieldList",
                            "/** The key of the %s; of one that was set as an object, the key it has by now. */",
                            f.name())
                    .varLine("fieldList", "public %s get%s() {", key.typeName(), id)
                    .varLine(
                            "fieldList",
                            "    return %1$s != null || %2$s == null ? %1$s : %3$s;",
                            byId,
                            f.name(),
                            given)
                    .varLine("fieldList", "}")
                    .varLine("fieldList", "")
                    .varLine("fieldList", "public void set%s(%s %s) {", id, key.typeName(), byId)
                    .varLine("fieldList", "    this.%1$s = %1$s;", byId)
                    .varLine(
                            "fieldList",
                            "    if (%1$s != null && !java.util.Objects.equals(%2$s, %3$s)) this.%1$s = null;",
                            f.name(),
                            byId,
                            given)
                    .varLine("fieldList", "}");
        }
    }

    private static void keepSetterKt(EntitySpec e, SourceCode c, FieldSpec f, String byId) {
        c.field(f)
                .modifier("var")
                .accessor(String.format(
                        "    @Deprecated(\"Since 3.1 the reference is %1$s: set that.\")%n    set(value) {%n"
                                + "        field = value%n        %1$s = value?.%2$s%n    }",
                        byId, e.keyFieldOf(f.coreItemType())));
        FieldSpec id = own(e, byId);
        if (id == null) return;
        // The relation's setter sets the key, so it goes first.
        c.field(id)
                .accessor(String.format(
                        "    get() = field ?: %1$s?.%2$s%n    set(value) {%n"
                                + "        if (%1$s != null && %1$s?.%2$s != value) %1$s = null%n        field = value%n    }",
                        f.name(), e.keyFieldOf(f.coreItemType())));
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** No setter: nothing writes the object, only its id. */
    private void readOnly(SourceCode c, EntitySpec e, FieldSpec f) {
        if (c.syntax() == Syntax.KOTLIN) {
            c.field(f).modifier("final var").accessor("    private set");
        } else if (c.syntax() == Syntax.JAVA) {
            c.addImport("lombok.AccessLevel");
            c.field(f).ensure(withheldSetter(e));
        }
    }

    /**
     * No setter for a field that is not to be written from outside. A value object that extends the class takes the field
     * in its constructor (DddValueObjectRules) and writes it by the setter: that one is for the classes below alone.
     */
    static AnnoCode withheldSetter(EntitySpec e) {
        return AnnoCode.raw(
                "lombok.Setter",
                "@Setter(AccessLevel.%s)",
                e.hasMeta("abstract") && e.isAboveValue() ? "PROTECTED" : "NONE");
    }

    /**
     * A reference by identity is joined read-only, so a row just saved holds
     * the id and not yet the other aggregate: the reply would show no partner
     * name until the next read. The service reads the row back first - one
     * query, only for entities that reference another by id. After the
     * service's variables (10) and ports (15).
     */
    @Rule(value = "ddd-reference-read-back", target = "service", order = 16)
    void readBackAfterSave(EntitySpec e) {
        if (!readsBack(e)) return;
        // A MyBatis or MongoDB service reads every write back through its port (mybatis-ddd-service,
        // mongo-ddd-service).
        if (io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                || io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return;
        SourceCode c = ctx(e);
        String em = c.varValue("emRef") == null ? "entityManager" : c.varValue("emRef");
        c.var("readBackOpen", "readBack(").var("readBackClose", ")");
        // A request may hide the row itself (gone: 1): it is written, and there is nothing to read back.
        String shown = e.mayBeHidden(e.getName())
                ? String.format("if (io.elasticore.springboot3.entity.HiddenRows.isShown(%s, saved)) ", em)
                : "";
        if (c.syntax() == Syntax.KOTLIN) {
            c.addMethod(String.format(
                            "    /** Read back after a save: the reference by id is joined read-only, and the reply shows what it points at. */%n"
                                    + "    private fun readBack(saved: %1$s): %1$s {%n"
                                    + "        try {%n"
                                    + "            %2$s.flush()%n"
                                    + "        } catch (ex: RuntimeException) {%n"
                                    + "            throw org.springframework.orm.jpa.vendor.HibernateJpaDialect().translateExceptionIfPossible(ex) ?: ex%n"
                                    + "        }%n"
                                    + "        %3$s%2$s.refresh(saved)%n"
                                    + "        return saved%n"
                                    + "    }",
                            e.getName(), em, shown)
                    .replace("\r\n", "\n"));
        } else {
            c.addMethod(String.format(
                            "    /** Read back after a save: the reference by id is joined read-only, and the reply shows what it points at. */%n"
                                    + "    private %1$s readBack(%1$s saved) {%n"
                                    + "        try {%n"
                                    + "            %2$s.flush();%n"
                                    + "        } catch (RuntimeException ex) {%n"
                                    + "            // As the commit would have said it: a duplicate key is a 409, not a 500.%n"
                                    + "            RuntimeException translated = new org.springframework.orm.jpa.vendor.HibernateJpaDialect().translateExceptionIfPossible(ex);%n"
                                    + "            throw translated != null ? translated : ex;%n"
                                    + "        }%n"
                                    + "        %3$s%2$s.refresh(saved);%n"
                                    + "        return saved;%n"
                                    + "    }",
                            e.getName(), em, shown)
                    .replace("\r\n", "\n"));
        }
    }

    /**
     * The service test, when the service reads back through the repository
     * helper: the mocked helper answers null for its entity manager, so it is
     * handed a mocked one. Lenient, because only the tests that save touch it.
     * Tests given ports already mock the entity manager. After the ports (15).
     */
    @Rule(value = "ddd-reference-read-back-test", target = "service_test", order = 16)
    void readBackInTheServiceTest(EntitySpec e) {
        if (!readsBack(e)) return;
        SourceCode c = ctx(e);
        if (c.syntax() != Syntax.KOTLIN || !"repository".equals(c.varValue("queryMock"))) return;
        c.varLine("mockDeclarationList", "")
         .varLine("mockDeclarationList", "    @Mock")
         .varLine("mockDeclarationList", "    private lateinit var entityManager: jakarta.persistence.EntityManager");
        c.var("entityManagerMock", "true");
        String setUp = c.varValue("mockSetUp");
        c.var("mockSetUp", "%s\n        org.mockito.Mockito.lenient().`when`(helper.entityManager).thenReturn(entityManager)",
                setUp == null ? "" : setUp);
    }

    /**
     * An entity that holds another by id, itself or through a member, and is
     * saved through its own service: a read-only one has no save to follow.
     * One that joins it on a field of its own (@joinBy) holds the row before
     * until it is read again, too.
     */
    private boolean readsBack(EntitySpec e) {
        if (e.hasMeta("readonly")) return false;
        if (e.aggregateReferencesById(e.getName())) return true;
        for (FieldSpec f : e.allFields()) {
            if (f.dslValue("idref") != null || (f.hasDslAny("joinby", "joinfield") && !f.isList())) return true;
        }
        return false;
    }

    /**
     * The mapper does not write an aggregate referenced by id: the id field
     * carries the reference. Before the mapper's own fields (20).
     */
    @Rule(value = "ddd-reference-by-id-mapper", target = "mapper", order = 11)
    void mapperWritesTheId(EntitySpec e) {
        SourceCode c = ctx(e);
        for (FieldSpec f : e.allFields()) {
            if (f.dslValue("idref") != null) c.systemManaged(f.name());
        }
    }

    /**
     * A collection of things this aggregate does not own.
     *
     * The relation is rewritten rather than merged because the base rule
     * emits a to-many as one line, leaving no attribute to merge into. It is
     * rewritten to exactly what the boundary allows: lazy, and no cascade -
     * a write travelling out of an aggregate is the thing being prevented,
     * whatever the model happened to declare.
     *
     * The setter goes with it, so the list cannot be swapped wholesale. That
     * part is Lombok's and so Java's; Kotlin's generated property is a var
     * because Hibernate writes it, and sealing it needs the type changed.
     */
    private void sealCollectionOfOthers(SourceCode c, EntitySpec e, FieldSpec f) {
        String relation = f.hasDsl("manytomany") ? "ManyToMany" : "OneToMany";
        String mappedBy = f.dslProperty("onetomany", "mappedBy");
        if (mappedBy == null) mappedBy = f.dslProperty("manytomany", "mappedBy");

        c.addImport(JPA, "FetchType");
        c.field(f)
         .replace(AnnoCode.raw(String.format(JPA, relation),
                 "@%s(fetch = FetchType.LAZY%s)", relation,
                 mappedBy == null ? "" : String.format(", mappedBy = \"%s\"", mappedBy)))
         .comment("Other aggregates. Read from here; each is changed through its own root.");

        if (c.syntax() != Syntax.JAVA) return;
        c.addImport("lombok.AccessLevel");
        c.field(f).add(withheldSetter(e));
    }

    /**
     * A relation to an entity this one does not own, of either arity.
     *
     * An embedded value has no life of its own and so no boundary to cross.
     */
    public static boolean crossesBoundary(EntitySpec e, FieldSpec f) {
        if (!f.isEntityRef()) return false;
        if (f.hasDsl("embedded")) return false;
        if (e.isEmbeddableType(f.coreItemType())) return false;

        // The model's answer where it has one; the relation's otherwise.
        return e.knowsAggregateOf(f.coreItemType())
                ? !e.sameAggregate(f.coreItemType())
                : !f.hasDsl("cascade");
    }

    private String relationOf(FieldSpec f) {
        return f.hasDsl("onetoone") ? "OneToOne" : "ManyToOne";
    }

    // ---- the rows a reference names must exist -------------------------------

    /**
     * A reference held by its identity (loan.memberId, line.itemId) can name a
     * row that is not there. The insert then failed on the foreign key - a 409
     * that says "conflicts with stored data" - and every project wrote the
     * lookup by hand to answer 404. The entity checks it instead, and its
     * members' references with it:
     *
     * <pre>
     * public void requireReferences(Lookup lookup) {
     *     if (this.memberId != null &amp;&amp; lookup.find(Member.class, this.memberId) == null)
     *         throw new InvariantViolationException("reference.Loan.member", "Member " + ... + " does not exist", ...);
     * }
     * </pre>
     *
     * The code reference.&lt;Entity&gt;.&lt;relation&gt; is the one @snapshot refuses
     * a missing source with; the generated API answers both with 404.
     *
     * A reference in a value object is there as an object, with the key the request
     * gave it: reference.&lt;Entity&gt;.home.cell. So is one to another aggregate that
     * says @cascade, which a @ManyToOne does not read.
     *
     * <p>What the entity takes over from an @abstract class is checked here with its own, by its own name; that class
     * has no rows.
     */
    @Rule(value = "ddd-reference-exists", target = "entity", order = 97, phase = Rule.Phase.TAIL)
    void requireReferences(EntitySpec e) {
        if (e.hasMeta("embeddable") || e.isMappedSuperclass() || !e.references(e.getName())) return;
        SourceCode c = ctx(e);
        boolean kt = c.syntax() == Syntax.KOTLIN;
        java.util.List<String> body = new java.util.ArrayList<String>();
        for (FieldSpec id : e.rowFields()) {
            String relation = id.dslValue("idof");
            if (relation == null) continue;
            FieldSpec rel = field(e, relation);
            if (rel == null || rel.typeName() == null) continue;
            String type = rel.typeName().replace("?", "").trim();
            String held = e.held(id, kt);
            String code = missingCode(e, relation);
            recordMissing(e, relation, type);
            // One it is stored with may be a row the filter of its entity hides by now.
            String stored =
                    e.mayBeHidden(type) ? String.format(" && !lookup.stored(this, \"%s\", %s)", id.name(), held) : "";
            if (kt) {
                body.add(String.format(
                        "if (%s != null && lookup.find(%s::class.java, %s) == null%s)", held, type, held, stored));
                body.add(String.format(
                        "    throw io.elasticore.springboot3.validation.InvariantViolationException(\"%s\", \"%s \" + %s + \" does not exist\", %s.toString())",
                        code, type, held, held));
            } else {
                body.add(String.format(
                        "if (%s != null && lookup.find(%s.class, %s) == null%s)", held, type, held, stored));
                body.add(String.format(
                        "    throw new io.elasticore.springboot3.validation.InvariantViolationException(\"%s\", \"%s \" + %s + \" does not exist\", String.valueOf(%s));",
                        code, type, held, held));
            }
        }
        // By a field of the entity's own (@joinBy), marked by IdReferences.
        for (FieldSpec rel : e.rowFields()) {
            String by = rel.dslValue("joinkey");
            if (by == null) continue;
            recordMissing(e, rel.name(), rel.coreItemType());
            body.add(byItsKey(
                    c.syntax(),
                    missingCode(e, rel.name()),
                    rel.coreItemType(),
                    c.syntax().getter("this", by),
                    by));
        }
        for (FieldSpec f : e.rowFields()) {
            for (ValueReference reference : e.valueReferences(f.name()))
                body.addAll(asAnObject(e, reference, c.syntax()));
            ValueReference own = saysCascade(f) ? e.rowReference(f.name()) : null;
            if (own == null || savedWithTheHolder(e, f)) continue;
            body.addAll(foundByItsClass(e) ? asAnObject(e, own, c.syntax()) : withItsKey(own, e, c.syntax()));
        }
        for (FieldSpec f : e.rowFields()) {
            // The same members SpecFactory.registerReferencing counted: owned, or cascaded to.
            if (!f.isList() || !f.isEntityRef() || !e.references(f.coreItemType())) continue;
            if (!DddCollectionRules.owns(e, f) && !f.hasDsl("cascade")) continue;
            String held = e.held(f, kt);
            if (kt) {
                body.add(String.format("%s?.forEach { it.requireReferences(lookup) }", held));
            } else {
                body.add(String.format(
                        "if (%s != null) for (%s member : %s) member.requireReferences(lookup);",
                        held, f.coreItemType(), held));
            }
        }
        // A class above with rows of its own (@extend) may check references itself:
        // the model counts an entity as referencing by every field it has, those
        // included, while the body above leaves them out. With nothing to add, the
        // parent's method is this class's - one written here would replace it. With
        // something to add, the parent's checks run first.
        boolean inherits = inheritsReferences(e);
        if (body.isEmpty() && inherits) return;
        if (inherits) body.add(0, kt ? "super.requireReferences(lookup)" : "super.requireReferences(lookup);");
        // Otherwise written even with nothing to check: whatever holds this entity,
        // and its service, call it because the model says it references - a method
        // that is missing would not compile, one that is empty costs nothing.
        c.varLine("fieldList", "")
         .varLine("fieldList", "/**")
         .varLine("fieldList", " * Refuses an identity that names no row: each row this one refers to by its")
         .varLine("fieldList", " * identity must exist (the API answers 404). Called by the service before")
         .varLine("fieldList", " * each save.")
         .varLine("fieldList", " */");
        if (inherits && !kt) c.varLine("fieldList", "@Override");
        c.varLine("fieldList", kt
                        ? (inherits ? "override fun requireReferences(lookup: %s) {" : "fun requireReferences(lookup: %s) {")
                        : "public void requireReferences(%s lookup) {",
                "io.elasticore.springboot3.domain.Lookup");
        for (String line : body) c.varLine("fieldList", "    %s", line);
        c.varLine("fieldList", "}");
    }

    /** The lookup of a row by the key a field of the entity, or of a value of it, holds: that it is stored with passes. */
    private static String byItsKey(Syntax syntax, String code, String type, String read, String path) {
        return syntax.statement(String.format(
                "io.elasticore.springboot3.domain.ReferencedRows.requireKey(lookup, this, %s, %s, %s, %s)",
                RuleText.quote(code), syntax.javaClassLiteral(type), read, RuleText.quote(path)));
    }

    private static boolean saysCascade(FieldSpec f) {
        String said = f.dslProperty("manytoone", "cascade");
        return f.hasDsl("cascade") || (said != null && !said.trim().isEmpty());
    }

    /** The EntityManager finds a row of any class; MyBatis and MongoDB one that has a repository, which not each has. */
    private static boolean foundByItsClass(EntitySpec e) {
        return !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                && !io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e);
    }

    /** The key alone is asked for, of the object there: whether the row is there is the store's to say. */
    public static java.util.List<String> withItsKey(ValueReference reference, String from, Syntax syntax) {
        return reference.read(syntax, from, askedForItsKey(reference, syntax));
    }

    private static java.util.List<String> withItsKey(ValueReference reference, EntitySpec e, Syntax syntax) {
        return reference.read(syntax, askedForItsKey(reference, syntax), e);
    }

    private static String askedForItsKey(ValueReference reference, Syntax syntax) {
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (String name : reference.keys()) names.add(RuleText.quote(name));
        return syntax.statement(String.format(
                "io.elasticore.springboot3.domain.ReferencedRows.requireKey(%s, %s, %%s, %s, %s)",
                RuleText.quote(reference.path()),
                syntax.javaClassLiteral(reference.type()),
                syntax.lambdaSpaced("row", reference.keyOf(syntax, "row")),
                String.join(", ", names)));
    }

    /**
     * A member of the same aggregate goes with the row that holds it (DddCollectionRules), and a member's way back is
     * the root being saved. A root that refers to its own kind refers to another row.
     */
    private static boolean savedWithTheHolder(EntitySpec e, FieldSpec f) {
        String type = f.coreItemType();
        if (type.equals(e.ownAggregate())) return !type.equals(e.getName());
        return e.knowsAggregateOf(type) && e.sameAggregate(type);
    }

    /** The lookup of the row a reference held as an object names, by the key of the object there (ReferencedRows). */
    private static java.util.List<String> asAnObject(EntitySpec e, ValueReference reference, Syntax syntax) {
        String code = missingCode(e, reference.path());
        recordMissing(e, reference.path(), reference.simpleType());
        if (reference.joined())
            return reference.read(syntax, byItsKey(syntax, code, reference.type(), "%s", reference.heldPath()), e);
        // One the row is stored with may be hidden by now.
        boolean orStored = e.mayBeHidden(reference.simpleType());
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (String name : reference.keys()) names.add(RuleText.quote(name));
        return reference.read(
                syntax,
                String.format(
                                "io.elasticore.springboot3.domain.ReferencedRows.%s, %s, %s, %%s,%n        %s, %s)%s",
                                orStored ? "requireOrStored(lookup, this" : "require(lookup",
                                RuleText.quote(code),
                                syntax.javaClassLiteral(reference.type()),
                                syntax.lambdaSpaced("row", reference.keyOf(syntax, "row")),
                                String.join(", ", names),
                                syntax == Syntax.KOTLIN ? "" : ";")
                        .replace("\r\n", "\n"),
                e);
    }

    /**
     * Whether a class above already has requireReferences: the first one with rows of its own is itself counted as
     * referencing (and so has the method, or inherits it the same way). Kotlin's all-open plugin opens the parent's
     * method, so the child overrides it.
     */
    static boolean inheritsReferences(EntitySpec e) {
        return e.rowsAbove() != null && e.references(e.rowsAbove());
    }

    /**
     * The service test saves a fixture whose references name ids no mocked
     * entity manager has: each lookup answers a mock of the class asked for,
     * so the check passes and a @snapshot reads a row of the right type.
     * Lenient, because only the tests that save look anything up. After the
     * ports (15) and the read-back mocks (16), which declare the manager.
     */
    @Rule(value = "ddd-reference-exists-test", target = "service_test", order = 17)
    void referencesExistInTheServiceTest(EntitySpec e) {
        if (e.hasMeta("embeddable") || !e.references(e.getName())) return;
        SourceCode c = ctx(e);
        if (c.syntax() != Syntax.KOTLIN) return;
        if (!"true".equals(c.varValue("entityManagerMock"))) {
            c.varLine("mockDeclarationList", "")
             .varLine("mockDeclarationList", "    @Mock")
             .varLine("mockDeclarationList", "    private lateinit var entityManager: jakarta.persistence.EntityManager");
            c.var("entityManagerMock", "true");
            if ("repository".equals(c.varValue("queryMock"))) {
                String setUp = c.varValue("mockSetUp");
                c.var("mockSetUp", "%s\n        org.mockito.Mockito.lenient().`when`(helper.entityManager).thenReturn(entityManager)",
                        setUp == null ? "" : setUp);
            }
        }
        String setUp = c.varValue("mockSetUp");
        String stub = "        org.mockito.Mockito.lenient().`when`(entityManager.find(org.mockito.ArgumentMatchers.any<Class<Any>>(),"
                + " org.mockito.ArgumentMatchers.any<Any>()))\n"
                + "            .thenAnswer(org.mockito.stubbing.Answer<Any> { call -> org.mockito.Mockito.mock(call.getArgument<Class<Any>>(0)) })";
        c.var("mockSetUp", "%s", setUp == null || setUp.isEmpty() ? stub : setUp + "\n" + stub);
    }

    /** The service checks before it derives values and before beforeSave: ahead of anything that reads them. */
    @Rule(value = "ddd-reference-exists-service", target = "service", order = 35)
    void requireReferencesBeforeSave(EntitySpec e) {
        if (e.hasMeta("embeddable") || !e.references(e.getName())) return;
        SourceCode c = ctx(e);
        String em = c.varValue("emRef");
        if (em == null || em.isEmpty()) em = "entityManager";
        if (io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e) && e.pkField() != null) {
            c.varLine("deriveBeforeSave", "%s", storedReferences(c, e, em));
            return;
        }
        if (e.checksHidden(e.getName())) {
            c.varLine(
                    "deriveBeforeSave",
                    "%s",
                    c.syntax().statement(String.format("entity.requireReferences(%s)", asked(em))));
            return;
        }
        c.varLine("deriveBeforeSave", "%s", c.syntax() == Syntax.KOTLIN
                ? String.format("entity.requireReferences { type, id -> %s.find(type, id) }", em)
                : String.format("entity.requireReferences(%s::find);", em));
    }

    /**
     * Over MyBatis the mapper of a row it names is the application's to narrow: one it is stored with passes, found or not.
     */
    private static String storedReferences(SourceCode c, EntitySpec e, String lookup) {
        Syntax s = c.syntax();
        boolean kt = s == Syntax.KOTLIN;
        return s.statement(String.format(
                "entity.requireReferences(io.elasticore.springboot3.mybatis.StoredReferences.over(%s, %s, %s, %s))",
                lookup,
                s.getter("entity", e.pkField().name()),
                kt ? "{ key -> repository.findById(key!!) }" : "repository::findById",
                kt ? "{ stored, named -> stored.requireReferences(named) }" : e.getName() + "::requireReferences"));
    }

    /** The EntityManager as an entity asks it that names rows a filter may hide. */
    static String asked(String em) {
        return String.format("io.elasticore.springboot3.entity.HiddenRows.lookup(%s)", em);
    }

    /** The message code of a reference to a row that does not exist: reference.<Entity>.<relation>. */
    static String missingCode(EntitySpec e, String relation) {
        return "reference." + e.getName() + "." + relation;
    }

    /** Records the code with its wording, so the domain's message bundle (and a translation of it) has it. */
    static void recordMissing(EntitySpec e, String relation, String type) {
        io.elasticore.base.model.pub.rules.ErrorCatalog.record(missingCode(e, relation), type + " {0} does not exist");
    }

    private static FieldSpec field(EntitySpec e, String name) {
        for (FieldSpec f : e.allFields()) {
            if (f.name().equals(name)) return f;
        }
        return null;
    }
}
