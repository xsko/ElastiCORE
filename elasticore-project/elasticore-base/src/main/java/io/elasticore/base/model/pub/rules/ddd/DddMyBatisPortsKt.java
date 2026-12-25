package io.elasticore.base.model.pub.rules.ddd;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.base.RuleText;
import io.elasticore.base.model.pub.rules.base.ServiceAccessRules;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisQueries;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisServiceFileRules;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;

import java.util.ArrayList;
import java.util.List;

/**
 * The repository adapter of a MyBatis domain in Kotlin (issue 411): the
 * adapter DddMyBatisPorts writes in Java - an INSERT or a versioned UPDATE,
 * the members against the rows stored, the Lifecycle, the events - in Kotlin.
 *
 * The mapper's existsById and a declared query's paging are extension
 * functions of the Kotlin mapper (MyBatisMapperRules), imported by name where
 * the adapter sits in another package.
 */
final class DddMyBatisPortsKt {

    private DddMyBatisPortsKt() {}

    static void adapter(SourceCode c, EntitySpec e) {
        c.template("mybatis_repositoryAdapter");
        Syntax syntax = c.syntax();
        String root = e.getName();
        String var = e.varName();
        FieldSpec pk = e.pkField();
        String keyType = syntax.typeName(pk.typeName());
        String id = syntax.getter(var, pk.name());
        String helperClass = e.domainClassName() + "RepositoryHelper";
        String mapper = mapperOf(syntax, root);
        String mapperClass = root + "Repository";
        String srch = e.searchDtoClassName();
        boolean auditor = MyBatisSql.recordsAuditor(e);

        c.addImport("java.util.Optional");
        c.addImport("org.springframework.stereotype.Repository");
        c.addImport("org.springframework.context.ApplicationEventPublisher");
        c.addImport("org.springframework.dao.OptimisticLockingFailureException");
        c.addImport("org.springframework.data.domain.Page");
        c.addImport("org.springframework.data.domain.PageImpl");
        c.addImport("org.springframework.data.domain.Pageable");
        c.addImport("org.springframework.data.domain.Sort");
        c.addImport("io.elasticore.springboot3.domain.Lifecycle");
        c.addImport("io.elasticore.springboot3.domain.Lookup");
        c.addImport("io.elasticore.springboot3.mybatis.Rows");
        c.addImport("%s.%s", e.pkg("entity"), root);
        c.addImport("%s.%s", e.pkg("dto"), srch);
        // The rows it reads with the root and the members it writes with it.
        for (FieldSpec f : MyBatisSql.fields(e)) {
            boolean read = MyBatisSql.backField(e, f) != null || MyBatisSql.isMemberReference(e, f);
            EntitySpec target = read ? e.related(f.coreItemType()) : null;
            if (target != null && target.pkg("entity") != null) {
                c.addImport("%s.%s", target.pkg("entity"), target.getName());
            }
        }
        String repositoryPkg = e.pkg("repository");
        String adapterPkg = DddRepositoryPortRules.adapterPackage(e);
        if (repositoryPkg != null && !repositoryPkg.equals(adapterPkg)) {
            c.addImport("%s.%s", repositoryPkg, helperClass);
            c.addImport("%s.%s", repositoryPkg, mapperClass);
            // The mappers' extension functions, by name.
            c.addImport("%s.existsById", repositoryPkg);
            for (String name : MyBatisQueries.kotlinExtensionNames(e)) c.addImport("%s.%s", repositoryPkg, name);
        }
        String portPkg = DddRepositoryPortRules.portPackage(e);
        if (portPkg != null && !portPkg.equals(adapterPkg)) {
            c.addImport("%s.%s", portPkg, DddRepositoryPortRules.portName(e));
        }
        String queryPkg = DddRepositoryPortRules.queryPortPackage(e);
        if (queryPkg != null && !queryPkg.equals(adapterPkg)) {
            c.addImport("%s.%s", queryPkg, DddRepositoryPortRules.queryPortName(e));
        }

        c.varLine("ctorList", "private val helper: %s,", helperClass)
                .varLine("ctorList", "private val events: ApplicationEventPublisher%s", auditor ? "," : "");
        if (auditor) {
            c.addImport("org.springframework.beans.factory.ObjectProvider");
            c.addImport("org.springframework.data.domain.AuditorAware");
            c.varLine("ctorList", "private val auditorAware: ObjectProvider<AuditorAware<*>>");
        }

        DddMongoPorts.Lines b = new DddMongoPorts.Lines();
        // ---- the domain's port
        b.add(
                        "override fun findById(%s: %s): Optional<%s> =",
                        RuleText.keyName(e, pk), syntax.typeName(pk.typeName()), root)
                .add("    %s.findById(%s).map { loaded(it) }", mapper, RuleText.keyName(e, pk))
                .add("")
                .add("/**")
                .add(" * Writes the aggregate: its row - an INSERT when it is new, an UPDATE that")
                .add(" * compares the version otherwise - and its members against the rows stored;")
                .add(" * then publishes what it raised.")
                .add(" */")
                .add("override fun save(%s: %s): %s {", var, root, root)
                .add("    val life = Lifecycle.of(%s)", var)
                .add("    val created = isNew(%s)", var);
        List<FieldSpec> singles = memberReferences(e);
        if (!singles.isEmpty()) b.add("    val membersBefore = if (created) null else storedMembers(%s)", var);
        b.add("    if (created) {");
        String genId = MyBatisSql.genIdExpression(pk);
        if (genId != null) b.add("        if (%s == null) Rows.set(%s, \"%s\", %s)", id, var, pk.name(), genId);
        FieldSpec version = MyBatisSql.version(e);
        boolean objectVersion = version != null && !version.hasDslAny("primitive", "prim");
        b.add("        life.beforeInsert()");
        if (!singles.isEmpty())
            b.add(
                    "        writeMemberReferences(%s%s)",
                    var, DddMyBatisPorts.givesAKey(e, singles) ? ", membersBefore" : "");
        stamps(b, syntax, e, var, true, "        ");
        b.add("        %s.insert(%s)", mapper, var);
        if (objectVersion) {
            b.add(
                    "        if (%s == null) Rows.set(%s, \"%s\", %s)",
                    syntax.getter(var, version.name()), var, version.name(), zero(version));
        }
        b.add("        writeMembers(%s, true)", var)
                .add("        life.afterInsert()")
                .add("    } else {")
                .add("        life.beforeUpdate()");
        if (!singles.isEmpty())
            b.add(
                    "        writeMemberReferences(%s%s)",
                    var, DddMyBatisPorts.givesAKey(e, singles) ? ", membersBefore" : "");
        stamps(b, syntax, e, var, false, "        ");
        if (MyBatisSql.hasColumnsToUpdate(e)) {
            b.add("        if (%s.update(%s) == 0)", mapper, var)
                    .add(
                            "            throw OptimisticLockingFailureException(\"%s \" + %s + \" was changed by someone else;"
                                    + " read it again\")",
                            root, id);
            bumpVersion(b, syntax, var, version, "        ");
        } else {
            b.add("        if (!%s.existsById(%s!!))", mapper, id)
                    .add(
                            "            throw jakarta.persistence.EntityNotFoundException(\"%s \" + %s + \" is not there\")",
                            root, id);
        }
        b.add("        writeMembers(%s, false)", var);
        if (!singles.isEmpty()) b.add("        dropReplacedMembers(%s, membersBefore!!)", var);
        b.add("    }")
                .add("    publish(life)")
                .add("    return %s", var)
                .add("}")
                .add("")
                .add(
                        "/** Removes it - its delete guard first, then its members, then its row; then publishes what it raised. */")
                .add("override fun delete(%s: %s) {", var, root)
                .add("    val life = Lifecycle.of(%s)", var)
                .add("    life.beforeDelete()");
        if (MyBatisSql.aggregatesBound() && e.aggregateRoot() && version != null) {
            // A stale copy is refused before anything is deleted, as JPA's remove
            // of one is; a row already gone is not. The row stays locked till the end.
            String ver = syntax.getter(var, version.name());
            b.add(
                            "    if (%s != null && %s.lockVersion(%s!!, %s) == null && %s.existsById(%s!!))",
                            ver, mapper, id, ver, mapper, id)
                    .add(
                            "        throw OptimisticLockingFailureException(\"%s \" + %s + \" was changed by someone else;"
                                    + " read it again\")",
                            root, id);
        }
        // The members the stored row holds, which may not be the ones held in memory.
        if (!singles.isEmpty()) b.add("    val membersBefore = storedMembers(%s)", var);
        for (FieldSpec f : MyBatisSql.collections(e)) {
            if (!MyBatisSql.isMemberCollection(e, f)) continue;
            FieldSpec back = MyBatisSql.backField(e, f);
            b.add(
                    "    %s.deleteAllBy%s(%s)",
                    mapperOf(syntax, e.related(f.coreItemType()).getName()), RuleText.capital(back.name()), id);
        }
        b.add("    %s.deleteById(%s!!)", mapper, id);
        // A member held by a to-one relation goes after the row that holds its key:
        // the stored one, and the one held in memory when it is another.
        for (int i = 0; i < singles.size(); i++) {
            FieldSpec f = singles.get(i);
            EntitySpec target = e.related(f.coreItemType());
            String memberKey = syntax.typeName(target.pkField().typeName());
            String held =
                    syntax.getter(syntax.getter(var, f.name()), target.pkField().name());
            String mm = mapperOf(syntax, target.getName());
            b.add("    val before%d = membersBefore[%d]", i, i)
                    .add("    if (before%d != null) %s.deleteById(before%d as %s)", i, mm, i, memberKey)
                    .add("    val held%d = %s", i, held)
                    .add("    if (held%d != null && held%d != before%d) %s.deleteById(held%d)", i, i, i, mm, i);
        }
        b.add("    publish(life)")
                .add("}")
                .add("")
                .add(
                        "override fun existsById(%s: %s): Boolean = %s.existsById(%s)",
                        RuleText.keyName(e, pk), syntax.typeName(pk.typeName()), mapper, RuleText.keyName(e, pk));

        // ---- the application's searches
        b.add("")
                .add("override fun findAll(): List<%s> = loaded(%s.findAll(null))", root, mapper)
                .add("")
                .add(
                        "override fun findAll(sort: Sort?): List<%s> = loaded(%s.findAll(%s.orderBy(sort)))",
                        root, mapper, mapperClass)
                .add("")
                .add(
                        "override fun findAll(search: %s?, owner: Any?, sort: Sort?, condition: Map<String, Any?>?): List<%s> =",
                        srch, root)
                .add(
                        "    loaded(%s.findBySearch(search, owner, %s.orderBy(sort), null, null, condition))",
                        mapper, mapperClass)
                .add("")
                .add("/** A count and a page of rows: two statements, and none for a page past the last. */")
                .add(
                        "override fun findAll(search: %s?, owner: Any?, pageable: Pageable?, condition: Map<String, Any?>?): Page<%s> {",
                        srch, root)
                .add("    if (pageable == null || pageable.isUnpaged) {")
                .add("        val all = findAll(search, owner, pageable?.sort ?: Sort.unsorted(), condition)")
                .add("        return PageImpl(all, pageable ?: Pageable.unpaged(), all.size.toLong())")
                .add("    }")
                .add("    val total = %s.countBySearch(search, owner, condition)", mapper)
                .add("    val rows: List<%s> = if (total <= pageable.offset) emptyList()", root)
                .add(
                        "            else loaded(%s.findBySearch(search, owner, %s.orderBy(pageable.sort),",
                        mapper, mapperClass)
                .add("                    pageable.offset, pageable.pageSize, condition))")
                .add("    return PageImpl(rows, pageable, total)")
                .add("}")
                .add("")
                .add("override fun count(search: %s?, owner: Any?, condition: Map<String, Any?>?): Long =", srch)
                .add("    %s.countBySearch(search, owner, condition)", mapper)
                .add("")
                .add("override fun narrows(search: %s?): Boolean = %s.hasCondition(search)", srch, mapperClass);
        String login = ServiceAccessRules.loginField(e);
        if (login != null) {
            b.add("")
                    .add(
                            "override fun findAllByLogin(%1$s: String): List<%2$s> = loaded(%3$s.findAllByLogin(%1$s))",
                            syntax.escapeName(login), root, mapper);
        }
        declared(b, c, e, syntax, mapper);

        // ---- Lookup.Source
        b.add("")
                .add("/** Whose rows this finds, for the application's Lookup. */")
                .add("override fun type(): Class<*> = %s::class.java", root)
                .add("")
                .add("override fun find(id: Any?): Any? =")
                // A deleted row (@deleted) still exists for the rows that name it.
                .add(
                        "    if (id == null) null else %s.%s(id as %s).map { loaded(it) }.orElse(null)",
                        mapper,
                        io.elasticore.base.model.pub.rules.base.SoftDelete.applies(e) ? "findAnyById" : "findById",
                        keyType);

        // ---- what save, delete and read do underneath
        b.add("")
                .add("/** New: never written - %s. */", DddMyBatisPorts.isNewSays(e, version))
                .add("private fun isNew(%s: %s): Boolean {", var, root);
        if (objectVersion) {
            b.add("    return %s == null", syntax.getter(var, version.name()));
        } else if (MyBatisSql.generatedKey(pk) && !pk.hasDslAny("primitive", "prim")) {
            b.add("    return %s == null", id);
        } else {
            b.add("    val key = %s", id).add("    return key == null || !%s.existsById(key)", mapper);
        }
        b.add("}");

        writeMembers(b, syntax, e, var);
        if (!singles.isEmpty()) memberReferences(b, syntax, e, var, singles);
        loaded(b, syntax, e);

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

    /** The mapper of an entity, as the Kotlin repository helper hands it: helper.order. */
    private static String mapperOf(Syntax syntax, String entity) {
        return syntax.getter("helper", RuleText.uncapital(entity));
    }

    /** The queries the repository DSL declares, each delegated to the mapper's function of the same name. */
    private static void declared(DddMongoPorts.Lines b, SourceCode c, EntitySpec e, Syntax syntax, String mapper) {
        String root = e.getName();
        for (DddRepositoryPortRules.Declared q : DddRepositoryPortRules.declared(e, syntax)) {
            q.importInto(c, true);
            String call = String.format("%s.%s(%s)", mapper, q.name, q.args);
            String r = q.returnType.trim();
            boolean rows = root.equals(q.itemType());
            boolean returns = !"void".equals(r);
            List<String> body = new ArrayList<String>();
            String head;
            if (MyBatisQueries.deletesRowByRow(e, q.name)) {
                // Each row deleted whole, as delete() deletes one - as Spring Data JPA's derived delete does.
                head = " {";
                body.add(String.format("val rows = loaded(%s.%sRows(%s))", mapper, q.name, q.args));
                body.add("for (row in rows) delete(row)");
                if (returns) {
                    body.add("long".equals(r) || "Long".equals(r) ? "return rows.size.toLong()" : "return rows.size");
                }
            } else if (!returns) {
                head = " {";
                body.add(call);
            } else if (!rows) {
                head = " =";
                body.add(
                        MyBatisQueries.kotlinNullable(r)
                                ? call + " ?: throw org.springframework.dao" + ".EmptyResultDataAccessException(1)"
                                : call);
            } else if (r.startsWith("Optional<")) {
                head = " =";
                body.add(call + ".map { loaded(it) }");
            } else if (r.startsWith("Page<")) {
                head = " {";
                body.add("val page = " + call);
                body.add("loaded(page.content)");
                body.add("return page");
            } else if (r.startsWith("List<")) {
                head = " =";
                body.add("loaded(" + call + ")");
            } else if (r.matches("(java\\.util\\.)?(Set|Collection)<.*")) {
                head = " {";
                body.add("val found = " + call);
                body.add("loaded(ArrayList(found))");
                body.add("return found");
            } else {
                head = " {";
                body.add("val row = " + call + " ?: throw org.springframework.dao.EmptyResultDataAccessException(1)");
                body.add("return loaded(row)");
            }
            b.add("").add("%s%s", q.signature("override"), head);
            for (String line : body) b.add("    %s", line);
            if (" {".equals(head)) b.add("}");
        }
    }

    private static String zero(FieldSpec version) {
        String t = RuleText.simpleName(version.typeName());
        return "Long".equals(t) || "long".equals(t)
                ? "0L"
                : "Short".equals(t) || "short".equals(t) ? "0.toShort()" : "0";
    }

    /** The version an UPDATE counted up, counted up in memory too, as JPA's merge hands it back. */
    private static void bumpVersion(
            DddMongoPorts.Lines b, Syntax syntax, String var, FieldSpec version, String indent) {
        if (version == null) return;
        String get = syntax.getter(var, version.name());
        String t = RuleText.simpleName(version.typeName());
        String next = "Short".equals(t) || "short".equals(t)
                ? String.format("((%s ?: 0).toInt() + 1).toShort()", get)
                : String.format("(%s ?: %s) + 1", get, zero(version));
        b.add("%sRows.set(%s, \"%s\", %s)", indent, var, version.name(), next);
    }

    /** A member just inserted holds the version the row was given (COALESCE(version, 0)). */
    private static void insertedVersion(
            DddMongoPorts.Lines b, Syntax syntax, String var, FieldSpec version, String indent) {
        if (version == null || version.hasDslAny("primitive", "prim")) return;
        b.add(
                "%sif (%s == null) Rows.set(%s, \"%s\", %s)",
                indent, syntax.getter(var, version.name()), var, version.name(), zero(version));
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
            if (!line.trim().isEmpty()) b.add("%s%s", indent, DddMongoPortsKt.assignmentToRows(line.trim(), var));
        }
    }

    /** The members of the aggregate against the rows stored: gone ones deleted, kept ones updated, new ones inserted. */
    // Empty parts, trailing ones included, are skipped or dropped anyway: split as it is.
    @SuppressWarnings("StringSplitter")
    private static void writeMembers(DddMongoPorts.Lines b, Syntax syntax, EntitySpec e, String var) {
        FieldSpec pk = e.pkField();
        b.add("")
                .add("/**")
                .add(" * Writes the members of the aggregate - JPA's cascade and orphan removal,")
                .add(" * said out loud: every one when the root is new; otherwise each row stored")
                .add(" * that the root no longer holds is deleted, each it still holds updated,")
                .add(" * and each it did not hold before inserted.")
                .add(" */")
                .add("private fun writeMembers(%s: %s, created: Boolean) {", var, e.getName());
        for (FieldSpec f : MyBatisSql.collections(e)) {
            if (!MyBatisSql.isMemberCollection(e, f)) continue;
            FieldSpec back = MyBatisSql.backField(e, f);
            EntitySpec target = e.related(f.coreItemType());
            String item = target.getName();
            FieldSpec mpk = target.pkField();
            String mkey = syntax.typeName(mpk.typeName());
            String mm = mapperOf(syntax, item);
            String mid = syntax.getter("m", mpk.name());
            FieldSpec backId = MyBatisSql.joinedBy(target, back);
            String backSet = backId != null
                    ? String.format("Rows.set(m, \"%s\", %s)", backId.name(), syntax.getter(var, pk.name()))
                    : String.format("Rows.set(m, \"%s\", %s)", back.name(), var);
            b.add("    run {")
                    .add("        val members: List<%s> = %s ?: emptyList()", item, syntax.getter(var, f.name()))
                    .add("        val stored = HashSet<%s>()", mkey)
                    .add("        if (!created) {")
                    .add(
                            "            for (row in %s.findAllBy%sIn(listOf(%s!!))) %s?.let { stored.add(it) }",
                            mm,
                            RuleText.capital(back.name()),
                            syntax.getter(var, pk.name()),
                            syntax.getter("row", mpk.name()))
                    .add("        }")
                    .add("        val kept = HashSet<%s>()", mkey)
                    .add("        for (m in members) {")
                    .add("            val key = %s", mid)
                    .add("            if (key != null && key in stored) kept.add(key)")
                    .add("        }")
                    .add("        for (key in stored) {")
                    .add("            if (key !in kept) %s.deleteById(key)", mm)
                    .add("        }")
                    .add("        for (m in members) {")
                    .add("            %s", backSet)
                    .add("            val key = %s", mid)
                    .add("            if (key != null && key in kept) {");
            StringBuilder created = new StringBuilder();
            StringBuilder updated = new StringBuilder();
            MyBatisServiceFileRules.stamps(syntax, target, "m", "\n", created, updated);
            for (String line : DddMongoPorts.NEWLINE.split(updated.toString())) {
                if (!line.trim().isEmpty())
                    b.add("                %s", DddMongoPortsKt.assignmentToRows(line.trim(), "m"));
            }
            FieldSpec mVersion = MyBatisSql.version(target);
            if (MyBatisSql.hasColumnsToUpdate(target)) {
                b.add("                if (%s.update(m) == 0)", mm)
                        .add(
                                "                    throw OptimisticLockingFailureException(\"%s \" + %s + \" was changed by"
                                        + " someone else; read it again\")",
                                item, mid);
                bumpVersion(b, syntax, "m", mVersion, "                ");
            }
            b.add("            } else {");
            if (MyBatisSql.generatedKey(mpk) && !mpk.hasDslAny("primitive", "prim")) {
                b.add("                Rows.set(m, \"%s\", null)", mpk.name());
            }
            String genId = MyBatisSql.genIdExpression(mpk);
            if (genId != null) b.add("                if (%s == null) Rows.set(m, \"%s\", %s)", mid, mpk.name(), genId);
            if (mVersion != null && !mVersion.hasDslAny("primitive", "prim")) {
                b.add("                Rows.set(m, \"%s\", null)", mVersion.name());
            }
            for (String line : DddMongoPorts.NEWLINE.split(created.toString())) {
                if (!line.trim().isEmpty())
                    b.add("                %s", DddMongoPortsKt.assignmentToRows(line.trim(), "m"));
            }
            b.add("                %s.insert(m)", mm);
            insertedVersion(b, syntax, "m", mVersion, "                ");
            if (e.isSplitForBehavior(item)) b.add("                Lifecycle.of(m).afterInsert()");
            b.add("            }").add("        }").add("    }");
        }
        b.add("}");
    }

    /** The to-one relations of the root to members of its aggregate, written with it (DddMyBatisPorts). */
    private static List<FieldSpec> memberReferences(EntitySpec e) {
        return DddMyBatisPorts.memberReferences(e);
    }

    /**
     * A member the root holds by a to-one relation: written before the root,
     * which then holds its key - inserted when it is new, updated in place
     * otherwise - and deleted once the root lets it go. A row that has a key the
     * request gave is the root's only if the root held it (DddMyBatisPorts).
     */
    // Empty parts, trailing ones included, are skipped or dropped anyway: split as it is.
    @SuppressWarnings("StringSplitter")
    private static void memberReferences(
            DddMongoPorts.Lines b, Syntax syntax, EntitySpec e, String var, List<FieldSpec> singles) {
        String root = e.getName();
        b.add("")
                .add(
                        "/** The members the root holds by a to-one relation, before the root is written: it holds their keys. */")
                .add(
                        "private fun writeMemberReferences(%s: %s%s) {",
                        var, root, DddMyBatisPorts.givesAKey(e, singles) ? ", before: Array<Any?>?" : "");
        for (int i = 0; i < singles.size(); i++) {
            FieldSpec f = singles.get(i);
            EntitySpec target = e.related(f.coreItemType());
            FieldSpec mpk = target.pkField();
            String item = target.getName();
            String mm = mapperOf(syntax, item);
            String getKey = syntax.getter("m", mpk.name());
            // also, not let: the lambda's last statement is an if without an else.
            b.add("    %s?.also { m ->", syntax.getter(var, f.name())).add("        val key = %s", getKey);
            // The key this relation held, not any of the root's: a permit's number is no licence of the root.
            if (DddMyBatisPorts.givesTheKey(e, f)) b.add("        if (key != null && key == before?.get(%d)) {", i);
            else b.add("        if (key != null && %s.existsById(key)) {", mm);
            StringBuilder created = new StringBuilder();
            StringBuilder updated = new StringBuilder();
            MyBatisServiceFileRules.stamps(syntax, target, "m", "\n", created, updated);
            for (String line : DddMongoPorts.NEWLINE.split(updated.toString())) {
                if (!line.trim().isEmpty()) b.add("            %s", DddMongoPortsKt.assignmentToRows(line.trim(), "m"));
            }
            FieldSpec mVersion = MyBatisSql.version(target);
            if (MyBatisSql.hasColumnsToUpdate(target)) {
                b.add("            if (%s.update(m) == 0)", mm)
                        .add(
                                "                throw OptimisticLockingFailureException(\"%s \" + %s + \" was changed by"
                                        + " someone else; read it again\")",
                                item, getKey);
                bumpVersion(b, syntax, "m", mVersion, "            ");
            }
            b.add("        } else {");
            if (MyBatisSql.generatedKey(mpk) && !mpk.hasDslAny("primitive", "prim")) {
                b.add("            Rows.set(m, \"%s\", null)", mpk.name());
            }
            String genId = MyBatisSql.genIdExpression(mpk);
            if (genId != null) b.add("            if (%s == null) Rows.set(m, \"%s\", %s)", getKey, mpk.name(), genId);
            if (mVersion != null && !mVersion.hasDslAny("primitive", "prim")) {
                b.add("            Rows.set(m, \"%s\", null)", mVersion.name());
            }
            for (String line : DddMongoPorts.NEWLINE.split(created.toString())) {
                if (!line.trim().isEmpty()) b.add("            %s", DddMongoPortsKt.assignmentToRows(line.trim(), "m"));
            }
            b.add("            %s.insert(m)", mm);
            insertedVersion(b, syntax, "m", mVersion, "            ");
            b.add("        }").add("    }");
        }
        b.add("}")
                .add("")
                .add("/** The keys of the members the stored row holds, before this save changes them. */")
                .add("private fun storedMembers(%s: %s): Array<Any?> {", var, root)
                .add(
                        "    val stored = %s.findStoredById(%s!!).orElse(null) ?: return arrayOfNulls(%d)",
                        mapperOf(syntax, root), syntax.getter(var, e.pkField().name()), singles.size())
                .add("    return arrayOf(");
        for (int i = 0; i < singles.size(); i++) {
            FieldSpec f = singles.get(i);
            EntitySpec target = e.related(f.coreItemType());
            b.add(
                    "        %s%s",
                    syntax.getter(
                            syntax.getter("stored", f.name()), target.pkField().name()),
                    i < singles.size() - 1 ? "," : "");
        }
        b.add("    )")
                .add("}")
                .add("")
                .add(
                        "/** A member the root held before and holds no longer: deleted, as JPA's orphan removal deletes it. */")
                .add("private fun dropReplacedMembers(%s: %s, before: Array<Any?>) {", var, root);
        for (int i = 0; i < singles.size(); i++) {
            FieldSpec f = singles.get(i);
            EntitySpec target = e.related(f.coreItemType());
            String held =
                    syntax.getter(syntax.getter(var, f.name()), target.pkField().name());
            String key = syntax.typeName(target.pkField().typeName());
            b.add("    val before%d = before[%d]", i, i)
                    .add(
                            "    if (before%d != null && before%d != %s) %s.deleteById(before%d as %s)",
                            i, i, held, mapperOf(syntax, target.getName()), i, key);
        }
        b.add("}");
    }

    /** The rows with their collections, read for all of them at once, each told it was loaded. */
    private static void loaded(DddMongoPorts.Lines b, Syntax syntax, EntitySpec e) {
        String root = e.getName();
        FieldSpec pk = e.pkField();
        String key = syntax.typeName(pk.typeName());
        String rowKey = syntax.getter("row", pk.name());
        b.add("")
                .add("/**")
                .add(" * Hands each row the rows of its collections, read for all of them at once -")
                .add(" * one statement per collection, whatever the number of rows - and tells it")
                .add(" * it was loaded. A row this transaction handed out before is the same")
                .add(" * object, which may have changed since: it is left as it is.")
                .add(" */")
                .add("private fun loaded(read: List<%s>): List<%s> {", root, root)
                .add("    val rows = read.filter { io.elasticore.springboot3.mybatis.LoadedRows.first(it) }")
                .add("    if (rows.isEmpty()) return read");
        List<FieldSpec> collections = MyBatisSql.collections(e);
        if (!collections.isEmpty()) {
            b.add("    val byKey = LinkedHashMap<%s, %s>()", key, root)
                    .add("    for (row in rows) %s?.let { byKey[it] = row }", rowKey)
                    .add("    val keys = ArrayList(byKey.keys)");
            for (FieldSpec f : collections) {
                FieldSpec back = MyBatisSql.backField(e, f);
                EntitySpec target = e.related(f.coreItemType());
                String item = target.getName();
                FieldSpec backId = MyBatisSql.joinedBy(target, back);
                String backKey = backId != null
                        ? syntax.getter("m", backId.name())
                        : syntax.getter(syntax.getter("m", back.name()), pk.name());
                b.add("    run {")
                        .add("        val found = HashMap<%s, MutableList<%s>>()", key, item)
                        .add("        for (k in keys) found[k] = ArrayList()")
                        .add("        for (part in keys.chunked(500)) {")
                        .add(
                                "            for (m in %s.findAllBy%sIn(part)) {",
                                mapperOf(syntax, item), RuleText.capital(back.name()))
                        .add("                val k = %s ?: continue", backKey)
                        .add("                val row = byKey[k] ?: continue");
                if (backId == null) b.add("                Rows.set(m, \"%s\", row)", back.name());
                if (root.equals(e.aggregateOf(item)) && e.isSplitForBehavior(item)) {
                    b.add("                Lifecycle.of(m).afterLoad()");
                }
                b.add("                found[k]?.add(m)")
                        .add("            }")
                        .add("        }")
                        .add("        for (row in rows) Rows.set(row, \"%s\", %s?.let { found[it] })", f.name(), rowKey)
                        .add("    }");
            }
        }
        b.add("    for (row in rows) Lifecycle.of(row).afterLoad()")
                .add("    return read")
                .add("}")
                .add("")
                .add("private fun loaded(row: %s): %s {", root, root)
                .add("    loaded(listOf(row))")
                .add("    return row")
                .add("}");
    }
}
