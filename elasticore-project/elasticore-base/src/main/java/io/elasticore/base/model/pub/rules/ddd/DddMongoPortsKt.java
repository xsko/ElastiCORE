package io.elasticore.base.model.pub.rules.ddd;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.base.RuleText;
import io.elasticore.base.model.pub.rules.base.ServiceAccessRules;
import io.elasticore.base.model.pub.rules.base.SoftDelete;
import io.elasticore.base.model.pub.rules.mongo.MongoDddRules;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisServiceFileRules;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;

import java.util.ArrayList;
import java.util.List;

/**
 * The repository adapter of a MongoDB domain in Kotlin: the same adapter
 * DddMongoPorts writes in Java, in Kotlin.
 */
final class DddMongoPortsKt {

    private DddMongoPortsKt() {}

    static void adapter(SourceCode c, EntitySpec e) {
        c.template("mongo_repositoryAdapter");
        Syntax syntax = c.syntax();
        String root = e.getName();
        String var = e.varName();
        FieldSpec pk = e.pkField();
        String keyType = syntax.typeName(pk.typeName());
        String repositoryClass = root + "Repository";
        String srch = e.searchDtoClassName();
        boolean auditor = MyBatisSql.recordsAuditor(e) || DddMongoPorts.membersRecordAuditor(e);
        boolean transactional = MongoDddRules.transactional(e);
        FieldSpec deleted = SoftDelete.applies(e) ? SoftDelete.field(e) : null;
        String live =
                deleted == null ? "" : String.format(".filter { %s == null }", syntax.getter("it", deleted.name()));

        c.addImport("java.util.Optional");
        c.addImport("org.springframework.stereotype.Repository");
        c.addImport("org.springframework.context.ApplicationEventPublisher");
        c.addImport("org.springframework.data.domain.Page");
        c.addImport("org.springframework.data.domain.PageImpl");
        c.addImport("org.springframework.data.domain.Pageable");
        c.addImport("org.springframework.data.domain.Sort");
        c.addImport("org.springframework.data.mongodb.core.MongoTemplate");
        c.addImport("org.springframework.data.mongodb.core.query.Criteria");
        c.addImport("org.springframework.data.mongodb.core.query.Query");
        c.addImport("io.elasticore.springboot3.domain.Lifecycle");
        c.addImport("io.elasticore.springboot3.domain.Lookup");
        c.addImport("io.elasticore.springboot3.mybatis.Rows");
        c.addImport("%s.%s", e.pkg("entity"), root);
        c.addImport("%s.%s", e.pkg("dto"), srch);
        for (EntitySpec target : DddMongoPorts.memberEntities(e)) {
            if (target != null && target.pkg("entity") != null)
                c.addImport("%s.%s", target.pkg("entity"), target.getName());
        }
        String repositoryPkg = e.pkg("repository");
        String adapterPkg = DddRepositoryPortRules.adapterPackage(e);
        if (repositoryPkg != null && !repositoryPkg.equals(adapterPkg))
            c.addImport("%s.%s", repositoryPkg, repositoryClass);
        String portPkg = DddRepositoryPortRules.portPackage(e);
        if (portPkg != null && !portPkg.equals(adapterPkg))
            c.addImport("%s.%s", portPkg, DddRepositoryPortRules.portName(e));
        String queryPkg = DddRepositoryPortRules.queryPortPackage(e);
        if (queryPkg != null && !queryPkg.equals(adapterPkg)) {
            c.addImport("%s.%s", queryPkg, DddRepositoryPortRules.queryPortName(e));
        }

        c.varLine("ctorList", "private val repository: %s,", repositoryClass)
                .varLine("ctorList", "private val mongo: MongoTemplate,")
                .varLine(
                        "ctorList",
                        "private val events: ApplicationEventPublisher%s",
                        transactional || auditor ? "," : "");
        if (transactional) {
            c.addImport("org.springframework.transaction.PlatformTransactionManager");
            c.addImport("org.springframework.beans.factory.annotation.Qualifier");
            c.addImport("org.springframework.transaction.TransactionDefinition");
            c.addImport("org.springframework.transaction.support.TransactionTemplate");
            c.varLine(
                    "ctorList",
                    "@Qualifier(\"%s\") transactions: PlatformTransactionManager%s",
                    MongoDddRules.transactionManagerName(e),
                    auditor ? "," : "");
        }
        if (auditor) {
            c.addImport("org.springframework.beans.factory.ObjectProvider");
            c.addImport("org.springframework.data.domain.AuditorAware");
            c.varLine("ctorList", "private val auditorAware: ObjectProvider<AuditorAware<*>>");
        }

        DddMongoPorts.Lines b = new DddMongoPorts.Lines();
        if (transactional) {
            b.add("/** Draws a sequence's next number outside the outbox's transaction (next). */")
                    .add("private val outside = TransactionTemplate(transactions).apply {")
                    .add("    propagationBehavior = TransactionDefinition.PROPAGATION_NOT_SUPPORTED")
                    .add("}")
                    .add("");
        }

        // ---- the domain's port
        FieldSpec version = MyBatisSql.version(e);
        b.add(
                        "override fun findById(%s: %s): Optional<%s> =",
                        RuleText.keyName(e, pk), syntax.typeName(pk.typeName()), root)
                .add("    repository.findById(%s)%s.map { loaded(it) }", RuleText.keyName(e, pk), live)
                .add("")
                .add("/**")
                .add(" * Writes the aggregate - one document, its members inside it: an insert when")
                .add(" * it is new, otherwise a save that compares the version; then publishes what it")
                .add(" * raised.")
                .add(" */")
                .add("override fun save(%s: %s): %s {", var, root, root)
                .add("    val life = Lifecycle.of(%s)", var)
                .add("    val created = isNew(%s)", var)
                .add("    if (created) {");
        String nextKey = DddMongoPorts.keyExpression(pk, MongoDocs.collection(e));
        if (nextKey != null) {
            b.add(
                    "        if (%s == null) Rows.set(%s, \"%s\", %s)",
                    syntax.getter(var, pk.name()), var, pk.name(), kotlinKey(nextKey));
        }
        b.add("        life.beforeInsert()");
        stamps(b, syntax, e, var, true, "        ");
        b.add("    } else {").add("        life.beforeUpdate()");
        stamps(b, syntax, e, var, false, "        ");
        b.add("    }")
                .add("    prepareMembers(%s)", var)
                .add("    val saved = if (created) repository.insert(%s) else repository.save(%s)", var, var)
                .add("    if (created) Lifecycle.of(saved).afterInsert()");
        for (FieldSpec f : DddMongoPorts.members(e)) {
            if (!e.isSplitForBehavior(f.coreItemType())) continue;
            // Stored now, so it keeps what it was made with.
            b.add(
                    f.isList()
                            ? "    for (m in %s ?: emptyList()) Lifecycle.of(m).afterInsert()"
                            : "    %s?.let { Lifecycle.of(it).afterInsert() }",
                    syntax.getter("saved", f.name()));
        }
        b.add("    publish(life)")
                .add("    return saved")
                .add("}")
                .add("")
                .add(
                        "/** Removes it - its delete guard first - %s; then publishes what it raised. */",
                        deleted == null ? "with its members, which are inside it" : "by writing when (@deleted)")
                .add("override fun delete(%s: %s) {", var, root)
                .add("    val life = Lifecycle.of(%s)", var)
                .add("    life.beforeDelete()");
        if (deleted != null) {
            b.add("    Rows.set(%s, \"%s\", %s)", var, deleted.name(), MyBatisSql.nowType(deleted))
                    .add("    repository.save(%s)", var);
        } else {
            b.add("    repository.delete(%s)", var);
        }
        b.add("    publish(life)")
                .add("}")
                .add("")
                .add(
                        "override fun existsById(%s: %s): Boolean =",
                        RuleText.keyName(e, pk), syntax.typeName(pk.typeName()));
        if (deleted != null) {
            b.add("    repository.findById(%s)%s.isPresent", RuleText.keyName(e, pk), live);
        } else {
            b.add("    repository.existsById(%s)", RuleText.keyName(e, pk));
        }

        // ---- the application's searches
        b.add("")
                .add("override fun findAll(): List<%s> =", root)
                .add(
                        "    loaded(mongo.find(Query.query(%s.criteria(null, null)), %s::class.java))",
                        repositoryClass, root)
                .add("")
                .add("override fun findAll(sort: Sort?): List<%s> = findAll(null, null, sort, null)", root)
                .add("")
                .add(
                        "override fun findAll(search: %s?, owner: Any?, sort: Sort?, condition: Criteria?): List<%s> {",
                        srch, root)
                .add("    val query = query(search, owner, condition)")
                .add("    val order = %s.sort(sort)", repositoryClass)
                .add("    if (order != null) query.with(order)")
                .add("    return loaded(mongo.find(query, %s::class.java))", root)
                .add("}")
                .add("")
                .add("/** A count and a page of documents: two queries, and none for a page past the last. */")
                .add(
                        "override fun findAll(search: %s?, owner: Any?, pageable: Pageable?, condition: Criteria?): Page<%s> {",
                        srch, root)
                .add("    if (pageable == null || pageable.isUnpaged) {")
                .add("        val all = findAll(search, owner, pageable?.sort ?: Sort.unsorted(), condition)")
                .add("        return PageImpl(all, pageable ?: Pageable.unpaged(), all.size.toLong())")
                .add("    }")
                .add("    val total = count(search, owner, condition)")
                .add("    var rows: List<%s> = emptyList()", root)
                .add("    if (total > pageable.offset) {")
                .add("        val query = query(search, owner, condition)")
                .add("        val order = %s.sort(pageable.sort)", repositoryClass)
                .add("        query.with(order ?: Sort.by(\"%s\"))", pk.name())
                .add("        query.skip(pageable.offset).limit(pageable.pageSize)")
                .add("        rows = loaded(mongo.find(query, %s::class.java))", root)
                .add("    }")
                .add("    return PageImpl(rows, pageable, total)")
                .add("}")
                .add("")
                .add("override fun count(search: %s?, owner: Any?, condition: Criteria?): Long =", srch)
                .add("    mongo.count(query(search, owner, condition), %s::class.java)", root)
                .add("")
                .add("/** The search's own criteria, within the service's searchCondition where there is one. */")
                .add("private fun query(search: %s?, owner: Any?, condition: Criteria?): Query {", srch)
                .add("    val asked = %s.criteria(search, owner)", repositoryClass)
                .add(
                        "    return Query.query(if (condition == null) asked else Criteria().andOperator(asked, condition))")
                .add("}")
                .add("")
                .add("override fun narrows(search: %s?): Boolean = %s.hasCondition(search)", srch, repositoryClass);
        String login = ServiceAccessRules.loginField(e);
        if (login != null) {
            b.add("")
                    .add(
                            "override fun findAllByLogin(%s: String): List<%s> = loaded(repository.findAllByLogin(%s))",
                            login, root, login);
        }

        // ---- Lookup.Source
        b.add("")
                .add("/** Whose documents this finds, for the application's Lookup. */")
                .add("override fun type(): Class<*> = %s::class.java", root)
                .add("")
                .add("override fun find(id: Any?): Any? =")
                // A deleted document (@deleted) still exists for the documents that name it.
                .add(
                        "    if (id == null) null else repository.findById(id as %s).map { loaded(it) }.orElse(null)",
                        keyType);

        // ---- what save and read do underneath
        boolean objectVersion = version != null && !version.hasDslAny("primitive", "prim");
        b.add("")
                .add("/** New: never written - %s. */", DddMyBatisPorts.isNewSays(e, version))
                .add("private fun isNew(%s: %s): Boolean {", var, root);
        if (objectVersion) {
            b.add("    return %s == null", syntax.getter(var, version.name()));
        } else if (MyBatisSql.generatedKey(pk) && !pk.hasDslAny("primitive", "prim")) {
            b.add("    return %s == null", syntax.getter(var, pk.name()));
        } else {
            b.add("    val key = %s", syntax.getter(var, pk.name()))
                    .add("    return key == null || !repository.existsById(key)");
        }
        b.add("}");

        prepareMembers(b, syntax, e, var);
        loaded(b, syntax, e);

        boolean sequenced = (nextKey != null && MongoDocs.sequenced(pk)) || DddMongoPorts.membersSequenced(e);
        if (sequenced) {
            c.addImport("io.elasticore.springboot3.mongo.MongoSequences");
            b.add("")
                    .add("/**")
                    .add(
                            " * The next number of a sequence (MongoSequences)%s.",
                            transactional ? ", drawn outside the outbox's transaction: two writes at once" : "")
                    .add(
                            transactional
                                    ? " * do not conflict on its counter, and one rolled back leaves a gap, as a database sequence does."
                                    : " * The counter is a document of its own, raised by one atomically.")
                    .add(" */");
            if (transactional) {
                b.add("private fun next(sequence: String): Long =")
                        .add("    outside.execute { MongoSequences.next(mongo, sequence) }!!");
            } else {
                b.add("private fun next(sequence: String): Long = MongoSequences.next(mongo, sequence)");
            }
        }

        b.add("")
                .add("/** Publishes what the aggregate raised, once it is written, as Spring Data does on save. */")
                .add("private fun publish(life: Lifecycle) {")
                .add("    val raised = life.pendingEvents()")
                .add("    if (raised == null || raised.isEmpty()) return")
                .add("    for (event in ArrayList(raised)) events.publishEvent(event)")
                .add("    life.eventsPublished()")
                .add("}");
        if (auditor) {
            b.add("")
                    .add("/** Who is writing: the application's AuditorAware, when it has one. */")
                    .add("private fun currentAuditor(): Any? = auditorAware.ifAvailable?.currentAuditor?.orElse(null)");
        }

        for (String line : b.lines) c.varLine("bodyList", "%s", line);
        c.var("packageName", adapterPkg)
                .var("className", DddRepositoryPortRules.adapterName(e))
                .var(
                        "portName",
                        DddRepositoryPortRules.portName(e) + ", " + DddRepositoryPortRules.queryPortName(e)
                                + ", Lookup.Source")
                .var("classAnnotationList", c.renderClassAnnotations())
                .var("importList", RuleText.stripTrailing(c.renderImports()));
    }

    /** A key expression of DddMongoPorts as Kotlin writes it: no Math.toIntExact, no Java generators' parentheses aside. */
    private static String kotlinKey(String expression) {
        if (expression.startsWith("Math.toIntExact(")) {
            return expression.substring("Math.toIntExact(".length(), expression.length() - 1) + ".toInt()";
        }
        return expression;
    }

    /** The creation or modification stamps, set through the fields (the setters may be the aggregate's). */
    // Empty parts, trailing ones included, are skipped or dropped anyway: split as it is.
    @SuppressWarnings("StringSplitter")
    private static void stamps(
            DddMongoPorts.Lines b, Syntax syntax, EntitySpec e, String var, boolean create, String indent) {
        StringBuilder created = new StringBuilder();
        StringBuilder updated = new StringBuilder();
        MyBatisServiceFileRules.stamps(syntax, e, var, "\n", created, updated);
        for (String line : DddMongoPorts.NEWLINE.split((create ? created : updated).toString())) {
            if (!line.trim().isEmpty()) b.add("%s%s", indent, assignmentToRows(line.trim(), var));
        }
    }

    /** var.field = value, written through Rows: the property's setter may be the aggregate's. */
    static String assignmentToRows(String statement, String var) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                        "^(.*?)" + java.util.regex.Pattern.quote(var) + "\\.(\\w+) = (.*)$")
                .matcher(statement);
        if (!m.matches()) return statement;
        return String.format("%sRows.set(%s, \"%s\", %s)", m.group(1), var, m.group(2), m.group(3));
    }

    private static void prepareMembers(DddMongoPorts.Lines b, Syntax syntax, EntitySpec e, String var) {
        b.add("")
                .add(
                        "/** The members the document holds: a key and the creation stamps for a new one, the modification stamps for each. */")
                .add("private fun prepareMembers(%s: %s) {", var, e.getName());
        List<String> path = new ArrayList<String>();
        path.add(e.getName());
        prepareMembers(b, syntax, e, var, "    ", path);
        b.add("}");
    }

    /** Those of one holder, and the ones they hold in turn, as the Java adapter's (DddMongoPorts). */
    // Empty parts, trailing ones included, are skipped or dropped anyway: split as it is.
    @SuppressWarnings("StringSplitter")
    private static void prepareMembers(
            DddMongoPorts.Lines b, Syntax syntax, EntitySpec holder, String ref, String indent, List<String> path) {
        String n = path.size() == 1 ? "" : String.valueOf(path.size());
        String m = "m" + n;
        String in = indent + "    ";
        for (FieldSpec f : DddMongoPorts.members(holder)) {
            EntitySpec target = holder.related(f.coreItemType());
            if (path.contains(target.getName())) continue;
            FieldSpec mpk = target.pkField();
            String held = syntax.getter(ref, f.name());
            if (f.isList()) {
                b.add("%sfor (%s in %s ?: emptyList()) {", indent, m, held);
            } else {
                b.add("%s%s?.let { %s ->", indent, held, m);
            }
            String nextKey = DddMongoPorts.keyExpression(mpk, MongoDocs.collection(target));
            if (nextKey != null) {
                b.add("%sval added%s = %s == null", in, n, syntax.getter(m, mpk.name()));
                b.add("%sif (added%s) Rows.set(%s, \"%s\", %s)", in, n, m, mpk.name(), kotlinKey(nextKey));
            }
            StringBuilder created = new StringBuilder();
            StringBuilder updated = new StringBuilder();
            MyBatisServiceFileRules.stamps(syntax, target, m, "\n", created, updated);
            for (String line : DddMongoPorts.NEWLINE.split(created.toString())) {
                if (line.trim().isEmpty()) continue;
                String set = assignmentToRows(line.trim(), m);
                boolean once = nextKey != null && !updated.toString().contains(line.trim());
                b.add("%s%s%s", in, once ? "if (added" + n + ") " : "", set);
            }
            path.add(target.getName());
            prepareMembers(b, syntax, target, m, in, path);
            path.remove(path.size() - 1);
            b.add("%s}", indent);
        }
    }

    private static void loaded(DddMongoPorts.Lines b, Syntax syntax, EntitySpec e) {
        String root = e.getName();
        b.add("")
                .add(
                        "/** Tells each document it was loaded, and hands its members the way back to it, which is not stored. */")
                .add("private fun loaded(read: List<%s>): List<%s> {", root, root)
                .add("    for (row in read) loaded(row)")
                .add("    return read")
                .add("}")
                .add("")
                .add("private fun loaded(row: %s): %s {", root, root);
        List<String> path = new ArrayList<String>();
        path.add(root);
        loadedMembers(b, syntax, e, "row", "    ", path);
        b.add("    Lifecycle.of(row).afterLoad()").add("    return row").add("}");
    }

    /** What one member is told when its document was read, and the members it holds in turn. */
    private static void loadedMembers(
            DddMongoPorts.Lines b, Syntax syntax, EntitySpec holder, String ref, String indent, List<String> path) {
        String m = path.size() == 1 ? "m" : "m" + path.size();
        for (FieldSpec f : DddMongoPorts.members(holder)) {
            EntitySpec target = holder.related(f.coreItemType());
            if (path.contains(target.getName())) continue;
            String held = syntax.getter(ref, f.name());
            DddMongoPorts.Lines each = new DddMongoPorts.Lines();
            FieldSpec back = DddMongoPorts.backOf(holder, target);
            if (back != null) each.add("Rows.set(%s, \"%s\", %s)", m, back.name(), ref);
            if (holder.isSplitForBehavior(target.getName())) each.add("Lifecycle.of(%s).afterLoad()", m);
            path.add(target.getName());
            loadedMembers(each, syntax, target, m, "", path);
            path.remove(path.size() - 1);
            if (each.lines.isEmpty()) continue;
            if (each.lines.size() == 1 && f.isList()) {
                b.add("%sfor (%s in %s ?: emptyList()) %s", indent, m, held, each.lines.get(0));
                continue;
            }
            if (each.lines.size() == 1 && back != null) {
                b.add("%s%s?.let { Rows.set(it, \"%s\", %s) }", indent, held, back.name(), ref);
                continue;
            }
            if (f.isList()) {
                b.add("%sfor (%s in %s ?: emptyList()) {", indent, m, held);
            } else {
                b.add("%s%s?.let { %s ->", indent, held, m);
            }
            for (String line : each.lines) b.add("%s    %s", indent, line);
            b.add("%s}", indent);
        }
    }
}
