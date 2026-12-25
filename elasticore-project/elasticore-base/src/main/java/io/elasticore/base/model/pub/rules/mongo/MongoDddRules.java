package io.elasticore.base.model.pub.rules.mongo;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.DomainSpec;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.base.AggregateLifecycle;
import io.elasticore.base.model.pub.rules.ddd.DddCommandRules;
import io.elasticore.base.model.pub.rules.ddd.DddRepositoryPortRules;

import java.util.LinkedHashSet;
import java.util.Set;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The domain rules over MongoDB (bundles ddd-mongo-springboot,
 * hexagonal-mongo-springboot and their Kotlin twins, issue 412): what JPA
 * did for an aggregate by itself, said in the code, as mybatis-ddd says it
 * over MyBatis.
 *
 * The root implements io.elasticore.springboot3.domain.Lifecycle with the
 * methods the domain rules marked with JPA's callbacks (AggregateLifecycle),
 * and the generated repository adapter (DddMongoPorts) calls them. Spring
 * Data's mapping stays - @Document, @Id, @Version, @Transient - and its
 * event annotations go: the adapter publishes the events once the document
 * is written.
 *
 * A member of the aggregate is a nested document of its root (MongoDocs), so
 * a root is one document and its save is atomic by itself. Where the domain
 * writes an outbox (env.yml outbox: true), its services write in a MongoDB
 * transaction - the event is recorded with the change or not at all - which
 * needs a replica set; elsewhere nothing is transactional, as in the layered
 * MongoDB code.
 */
public class MongoDddRules implements CodeRules, io.elasticore.base.model.pub.rules.DomainArtifactContributor {

    /** Where the runner keeps an entity's listeners between the entity rules. */
    private static final String LISTENERS = "mongo.listeners";

    private static final java.util.regex.Pattern COMMA = java.util.regex.Pattern.compile(",");

    private static final String DATA = "org.springframework.data.annotation.";
    private static final String MAPPING = "org.springframework.data.mongodb.core.mapping.";

    /** Whether the aggregate has moments the adapter calls: a root of a MongoDB domain. */
    static boolean livesThroughLifecycle(EntitySpec e) {
        return MongoDocs.applies(e) && e.aggregateRoot() && !e.hasMeta("abstract") && !e.hasMeta("embeddable");
    }

    /**
     * Whether the services of a MongoDB domain write in a transaction: its env.yml turns the outbox on
     * (outbox: true), whose message is written in the transaction that raised the event.
     */
    public static boolean transactional(EntitySpec e) {
        return MongoDocs.applies(e) && on(e.config("outbox"));
    }

    /** As above, for a domain-level artifact. */
    public static boolean transactional(DomainSpec d) {
        return MongoDocs.applies(d) && on(d.config("outbox"));
    }

    private static boolean on(String value) {
        return value != null && "true".equalsIgnoreCase(value.trim());
    }

    /**
     * The bean name of the transaction manager a MongoDB domain's writes run in: named for the domain, and
     * named by every transaction of its generated code, so another store's manager is never taken for it.
     */
    public static String transactionManagerName(EntitySpec e) {
        return io.elasticore.base.model.pub.rules.base.RuleText.uncapital(e.domainClassName())
                + "MongoTransactionManager";
    }

    /** As above, for a domain-level artifact. */
    public static String transactionManagerName(DomainSpec d) {
        return io.elasticore.base.model.pub.rules.base.RuleText.uncapital(d.className()) + "MongoTransactionManager";
    }

    /**
     * The transaction manager of a domain whose writes are transactional, written with the rule set that
     * makes them so - whatever else the selection names - and a word at startup when the server cannot run a
     * transaction or another store's manager is left out.
     */
    @Override
    public java.util.List<io.elasticore.base.model.pub.rules.ContributedArtifact> artifactsFor(DomainSpec d) {
        if (!transactional(d)) return java.util.Collections.emptyList();
        String ns = io.elasticore.base.model.pub.rules.ddd.DddOutboxRules.placement(d);
        return java.util.Collections.singletonList(io.elasticore.base.model.pub.rules.ContributedArtifact.of(
                        "outboxTransactions", ns, d.className() + "OutboxTransactions")
                .orNamespace("entity"));
    }

    @Rule(value = "mongo-ddd-transactions", target = "outboxTransactions", order = 10)
    void transactions(DomainSpec d) {
        SourceCode c = ctx(d);
        c.requireSyntaxAnyOf("mongo-ddd", Syntax.JAVA, Syntax.KOTLIN);
        c.template("mongo_outboxTransactions");
        c.var("packageName", io.elasticore.base.model.pub.rules.ddd.DddOutboxRules.outboxPackage(d))
                .var("className", d.className() + "OutboxTransactions")
                .var("domainName", d.className())
                .var("transactionManagerName", transactionManagerName(d))
                .var(
                        "checkName",
                        io.elasticore.base.model.pub.rules.base.RuleText.uncapital(d.className())
                                + "OutboxReplicaSetCheck");
    }

    /** Before the MongoDB entity rules take JPA's annotations off (80): the listeners named so far. */
    @Rule(value = "mongo-ddd-listeners-first", target = "entity", order = 79, phase = Rule.Phase.TAIL)
    void listenersFirst(EntitySpec e) {
        if (!MongoDocs.applies(e)) return;
        remember(ctx(e));
    }

    /**
     * Before the file shell renders the class annotations (90): the listeners named since, and every JPA
     * annotation the domain rules wrote after the MongoDB entity rules took theirs off. Spring Data's
     * mapping stays.
     */
    @Rule(value = "mongo-ddd-listeners", target = "entity", order = 89, phase = Rule.Phase.TAIL)
    void listeners(EntitySpec e) {
        if (!MongoDocs.applies(e)) return;
        SourceCode c = ctx(e);
        remember(c);
        c.removeAnnotations(new java.util.function.Predicate<String>() {
            @Override
            public boolean test(String fqcn) {
                return AggregateLifecycle.Store.MONGO.persistenceType(fqcn);
            }
        });
    }

    private static void remember(SourceCode c) {
        Set<String> all = new LinkedHashSet<String>();
        String before = c.varValue(LISTENERS);
        if (before != null && !before.isEmpty()) {
            all.addAll(java.util.Arrays.asList(COMMA.split(before)));
        }
        all.addAll(c.entityListeners());
        c.var(LISTENERS, String.join(",", all));
    }

    /**
     * Another aggregate referenced by its identity (orderItem.productId, IdReferences): the id is stored,
     * and the object is read with the document - lazily, by the id - as JPA joins it read-only. After the
     * MongoDB mapping (85), which leaves such a relation out (@Transient).
     */
    @Rule(value = "mongo-ddd-reference", target = "entity", order = 86, phase = Rule.Phase.TAIL)
    void referenceById(EntitySpec e) {
        if (!MongoDocs.applies(e)) return;
        SourceCode c = ctx(e);
        for (FieldSpec f : e.ownFields()) {
            String id = f.dslValue("idref");
            if (id == null || id.isEmpty() || f.isList() || !MongoDocs.ownCollection(f.coreItemType())) continue;
            FieldSpec idField = MongoRepositoryRules.field(e, id.trim());
            if (idField == null) continue;
            c.field(f).removeAnnotation(DATA + "Transient");
            c.field(f).ensure(AnnoCode.of(DATA + "ReadOnlyProperty"));
            // A proxy of a final class cannot be made: Kotlin's classes are final, so read at once there.
            c.field(f)
                    .ensure(AnnoCode.of(MAPPING + "DocumentReference")
                            .valIf(c.syntax() == Syntax.JAVA, "lazy", true)
                            .val("lookup", "{ '_id' : ?#{#self." + MongoRepositoryRules.stored(e, idField) + "} }"));
        }
    }

    /**
     * After every rule that writes the class body (the lifecycle's delete guard is the last, at 99): the
     * JPA annotations and Spring Data's event annotations go from the body and the imports, and a root
     * implements Lifecycle with the methods they marked.
     */
    @Rule(value = "mongo-ddd-lifecycle", target = "entity", order = 120, phase = Rule.Phase.TAIL)
    void lifecycle(EntitySpec e) {
        if (!MongoDocs.applies(e)) return;
        SourceCode c = ctx(e);
        AggregateLifecycle.write(e, c, AggregateLifecycle.Store.MONGO, c.varValue(LISTENERS), livesThroughLifecycle(e));
    }

    /**
     * The application service of a root with ports: the domain's port for its life, the application's for
     * its searches, the Lookup for what it refers to (mongo_port_service). After the MongoDB service's
     * variables (10), before the ports are handed over (15). The reply to a write is the aggregate read
     * back, with the aggregates it refers to.
     */
    @Rule(value = "mongo-ddd-service", target = "service", order = 11)
    void portService(EntitySpec e) {
        if (!MongoDocs.applies(e) || !DddRepositoryPortRules.applies(e)) return;
        SourceCode c = ctx(e);
        boolean kotlin = c.syntax() == Syntax.KOTLIN;
        c.template("mongo_port_service");
        boolean tx = transactional(e);
        // Written before each write method's head, at its indentation.
        String annotation = "@Transactional(\"" + transactionManagerName(e) + "\")";
        c.var("transactional", tx ? annotation + "\n    " : "");
        c.var(DddCommandRules.TRANSACTIONAL, tx ? annotation : "");
        // The adapter draws the key of a new document itself, where it has none: here one the client sent for a
        // @sequence is cleared, and nothing is drawn.
        FieldSpec pk = e.pkField();
        boolean cleared = MongoDocs.sequenced(pk) && !pk.hasDslAny("primitive", "prim");
        c.var(
                "createIdReset",
                cleared ? "\n        " + c.syntax().statement(c.syntax().setter("entity", pk.name(), "null")) : "");
        String root = e.getName();
        c.var("readBackOpen", "readBack(").var("readBackClose", ")");
        String id = c.syntax().getter("saved", e.pkField().name());
        if (kotlin) {
            c.addMethod(String.format(
                            "    /** The aggregate as stored, read again after a save: with the aggregates it refers to. */%n"
                                    + "    private fun readBack(saved: %1$s): %1$s =%n"
                                    + "        repository.findById(%2$s!!).orElse(saved)",
                            root, id)
                    .replace("\r\n", "\n"));
        } else {
            c.addMethod(String.format(
                            "    /** The aggregate as stored, read again after a save: with the aggregates it refers to. */%n"
                                    + "    private %1$s readBack(%1$s saved) {%n"
                                    + "        return repository.findById(%2$s).orElse(saved);%n"
                                    + "    }",
                            root, id)
                    .replace("\r\n", "\n"));
        }
    }

    /** The concrete class of a split root, written once: its document is mapped on the base it extends. */
    @Rule(value = "mongo-ddd-behavior", target = "behavior", order = 20)
    void behavior(EntitySpec e) {
        if (!MongoDocs.applies(e)) return;
        SourceCode c = ctx(e);
        c.var("classAnnotationList", "").var("importList", "");
    }

    /** The invariants class: the check stays, its JPA marks go - the root calls it. */
    @Rule(value = "mongo-ddd-invariants", target = "invariants", order = 120)
    void invariants(EntitySpec e) {
        plainBody(e);
    }

    /** A member's removal check: the root's invariants, checked by the adapter on every save. */
    @Rule(value = "mongo-ddd-removal", target = "removalCheck", order = 120)
    void removalCheck(EntitySpec e) {
        plainBody(e);
    }

    private static void plainBody(EntitySpec e) {
        if (!MongoDocs.applies(e)) return;
        AggregateLifecycle.plainBody(ctx(e), AggregateLifecycle.Store.MONGO);
    }
}
