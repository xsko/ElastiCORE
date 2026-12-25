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
import java.util.Locale;

/**
 * The repository ports of a MongoDB domain (ddd-mongo-springboot,
 * hexagonal-mongo-springboot and their Kotlin twins, issue 412), and the
 * adapter behind them.
 *
 * The domain port is the JPA one, word for word. The query port takes the
 * search DTO, as the MyBatis one does: a MongoDB search is the Criteria the
 * repository builds from it (MongoRepositoryRules).
 *
 * The aggregate is one document - its members are nested in it (MongoDocs) -
 * so Spring Data's save writes it whole, with its version compared; what JPA
 * did besides, the adapter does: the root's Lifecycle before and after, the
 * keys of the root and of new members (@sequence, @genid), the creation and
 * modification stamps, the events the root raised published once it is
 * written. It is also the Lookup.Source of its root.
 */
final class DddMongoPorts {

    /** The line breaks a block of generated statements is split at. */
    static final java.util.regex.Pattern NEWLINE = java.util.regex.Pattern.compile("\n");

    private DddMongoPorts() {}

    static boolean applies(EntitySpec e, SourceCode c) {
        return MongoDocs.applies(e) && (c.syntax() == Syntax.JAVA || c.syntax() == Syntax.KOTLIN);
    }

    // ---- the application's searches -----------------------------------------------

    static void queryPort(SourceCode c, EntitySpec e) {
        boolean kt = c.syntax() == Syntax.KOTLIN;
        String root = e.getName();
        String srch = e.searchDtoClassName();
        c.addImport("%s.%s", e.pkg("entity"), root);
        c.addImport("%s.%s", e.pkg("dto"), srch);
        c.addImport("org.springframework.data.domain.Page");
        c.addImport("org.springframework.data.domain.Pageable");
        c.addImport("org.springframework.data.domain.Sort");
        c.addImport("org.springframework.data.mongodb.core.query.Criteria");
        if (!kt) c.addImport("java.util.List");
        String[][] methods = kt
                ? new String[][] {
                    {"Every %1$s.", "fun findAll(): List<%1$s>"},
                    {"Every %1$s, sorted.", "fun findAll(sort: Sort?): List<%1$s>"},
                    {
                        "Those the search matches - the owner's only when owner is given - sorted.",
                        "fun findAll(search: %2$s?, owner: Any?, sort: Sort?): List<%1$s> =\n"
                                + "        findAll(search, owner, sort, null)"
                    },
                    {
                        "One page of those the search matches - the owner's only when owner is given.",
                        "fun findAll(search: %2$s?, owner: Any?, pageable: Pageable?): Page<%1$s> =\n"
                                + "        findAll(search, owner, pageable, null)"
                    },
                    {
                        "How many the search matches - the owner's only when owner is given.",
                        "fun count(search: %2$s?, owner: Any?): Long = count(search, owner, null)"
                    },
                    {
                        "The same list within the service's searchCondition.",
                        "fun findAll(search: %2$s?, owner: Any?, sort: Sort?, condition: Criteria?): List<%1$s>"
                    },
                    {
                        "The same page within the service's searchCondition.",
                        "fun findAll(search: %2$s?, owner: Any?, pageable: Pageable?, condition: Criteria?): Page<%1$s>"
                    },
                    {
                        "The same number within the service's searchCondition.",
                        "fun count(search: %2$s?, owner: Any?, condition: Criteria?): Long"
                    },
                    {
                        "Whether the search names a condition at all: an update by condition needs one.",
                        "fun narrows(search: %2$s?): Boolean"
                    },
                }
                : new String[][] {
                    {"Every %1$s.", "List<%1$s> findAll();"},
                    {"Every %1$s, sorted.", "List<%1$s> findAll(Sort sort);"},
                    {
                        "Those the search matches - the owner's only when owner is given - sorted.",
                        "default List<%1$s> findAll(%2$s search, Object owner, Sort sort) {\n"
                                + "    return findAll(search, owner, sort, null);\n}"
                    },
                    {
                        "One page of those the search matches - the owner's only when owner is given.",
                        "default Page<%1$s> findAll(%2$s search, Object owner, Pageable pageable) {\n"
                                + "    return findAll(search, owner, pageable, null);\n}"
                    },
                    {
                        "How many the search matches - the owner's only when owner is given.",
                        "default long count(%2$s search, Object owner) {\n"
                                + "    return count(search, owner, null);\n}"
                    },
                    {
                        "The same list within the service's searchCondition.",
                        "List<%1$s> findAll(%2$s search, Object owner, Sort sort, Criteria condition);"
                    },
                    {
                        "The same page within the service's searchCondition.",
                        "Page<%1$s> findAll(%2$s search, Object owner, Pageable pageable, Criteria condition);"
                    },
                    {
                        "The same number within the service's searchCondition.",
                        "long count(%2$s search, Object owner, Criteria condition);"
                    },
                    {
                        "Whether the search names a condition at all: an update by condition needs one.",
                        "boolean narrows(%2$s search);"
                    },
                };
        DddMyBatisPorts.portMethods(c, methods, root, srch);
        String login = ServiceAccessRules.loginField(e);
        if (login != null) {
            c.varLine("bodyList", "")
                    .varLine("bodyList", "/** Those whose %s is the one given: signing in reads it. */", login)
                    .varLine(
                            "bodyList",
                            kt
                                    ? "fun findAllByLogin(%2$s: String): List<%1$s>"
                                    : "List<%1$s> findAllByLogin(String %2$s);",
                            root,
                            login);
        }
        c.var("packageName", DddRepositoryPortRules.queryPortPackage(e))
                .var("className", DddRepositoryPortRules.queryPortName(e))
                .var("classAnnotationList", c.renderClassAnnotations())
                .var("importList", RuleText.stripTrailing(c.renderImports()));
    }

    // ---- what the application service is handed -------------------------------------

    static void serviceTakesPorts(SourceCode c, EntitySpec e) {
        boolean kt = c.syntax() == Syntax.KOTLIN;
        String port = DddRepositoryPortRules.portName(e);
        String query = DddRepositoryPortRules.queryPortName(e);
        List<String> imports = new ArrayList<String>();
        imports.add(String.format(kt ? "import %s.%s" : "import %s.%s;", DddRepositoryPortRules.portPackage(e), port));
        imports.add(String.format(
                kt ? "import %s.%s" : "import %s.%s;", DddRepositoryPortRules.queryPortPackage(e), query));
        c.varLines("dependencyImportList", imports);

        if (kt) {
            c.var(
                    "ctorParams",
                    "protected val repository: %s,\n"
                            + "    protected val query: %s,\n"
                            + "    protected val lookup: io.elasticore.springboot3.domain.Lookup",
                    port,
                    query);
        } else {
            List<String> lines = new ArrayList<String>();
            lines.add("/** The aggregate's own life - find one, save it, remove it - as the domain owns it. */");
            lines.add(String.format("protected final %s repository;", port));
            lines.add("");
            lines.add("/** Searching and paging: the application's business, through its own port. */");
            lines.add(String.format("protected final %s query;", query));
            lines.add("");
            lines.add("/** Finds what an aggregate refers to by identity, for its checks and snapshots. */");
            lines.add("protected final io.elasticore.springboot3.domain.Lookup lookup;");
            lines.add("");
            lines.add(String.format(
                    "public %sCoreService(%s repository, %s query, io.elasticore.springboot3.domain.Lookup lookup) {",
                    e.getName(), port, query));
            lines.add("    this.repository = repository;");
            lines.add("    this.query = query;");
            lines.add("    this.lookup = lookup;");
            lines.add("}");
            c.varLines("dependencyList", lines);
        }
        c.var("cmdRef", "repository").var("qryRef", "query").var("emRef", "lookup");
    }

    static void extensionHandsPortsOn(SourceCode c, EntitySpec e) {
        boolean kt = c.syntax() == Syntax.KOTLIN;
        String port = DddRepositoryPortRules.portName(e);
        String query = DddRepositoryPortRules.queryPortPackage(e) + "." + DddRepositoryPortRules.queryPortName(e);
        c.var("extendImport", "%s.%s", DddRepositoryPortRules.portPackage(e), port)
                .var(
                        "extendCtorParams",
                        kt
                                ? String.format(
                                        "repository: %s, query: %s, lookup: io.elasticore.springboot3.domain.Lookup",
                                        port, query)
                                : String.format(
                                        "%s repository, %s query, io.elasticore.springboot3.domain.Lookup lookup",
                                        port, query))
                .var("extendSuperArgs", "repository, query, lookup");
    }

    // ---- the adapter ----------------------------------------------------------------

    static void adapter(SourceCode c, EntitySpec e) {
        if (c.syntax() == Syntax.KOTLIN) {
            DddMongoPortsKt.adapter(c, e);
            return;
        }
        c.template("mongo_repositoryAdapter");
        Syntax syntax = c.syntax();
        String root = e.getName();
        String var = e.varName();
        FieldSpec pk = e.pkField();
        String key = syntax.nullableType(pk.typeName());
        String repositoryClass = root + "Repository";
        String srch = e.searchDtoClassName();
        boolean auditor = MyBatisSql.recordsAuditor(e) || membersRecordAuditor(e);
        boolean transactional = MongoDddRules.transactional(e);
        FieldSpec deleted = SoftDelete.applies(e) ? SoftDelete.field(e) : null;
        String live = deleted == null
                ? ""
                : String.format(".filter(row -> %s == null)", syntax.getter("row", deleted.name()));

        c.addImport("java.util.Optional");
        c.addImport("java.util.List");
        c.addImport("java.util.ArrayList");
        c.addImport("java.util.Collections");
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
        for (EntitySpec target : memberEntities(e)) {
            if (target.pkg("entity") != null) c.addImport("%s.%s", target.pkg("entity"), target.getName());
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

        Lines b = new Lines();
        b.add("private final %s repository;", repositoryClass)
                .add("private final MongoTemplate mongo;")
                .add("private final ApplicationEventPublisher events;");
        if (transactional) {
            c.addImport("org.springframework.transaction.PlatformTransactionManager");
            c.addImport("org.springframework.beans.factory.annotation.Qualifier");
            c.addImport("org.springframework.transaction.TransactionDefinition");
            c.addImport("org.springframework.transaction.support.TransactionTemplate");
            b.add("/** Draws a sequence's next number outside the outbox's transaction (next). */")
                    .add("private final TransactionTemplate outside;");
        }
        if (auditor) {
            c.addImport("org.springframework.beans.factory.ObjectProvider");
            c.addImport("org.springframework.data.domain.AuditorAware");
            b.add("private final ObjectProvider<AuditorAware<?>> auditorAware;");
        }
        b.add("")
                .add(
                        "public %s(%s repository, MongoTemplate mongo, ApplicationEventPublisher events%s%s) {",
                        DddRepositoryPortRules.adapterName(e),
                        repositoryClass,
                        transactional
                                ? ", @Qualifier(\"" + MongoDddRules.transactionManagerName(e)
                                        + "\") PlatformTransactionManager transactions"
                                : "",
                        auditor ? ", ObjectProvider<AuditorAware<?>> auditorAware" : "")
                .add("    this.repository = repository;")
                .add("    this.mongo = mongo;")
                .add("    this.events = events;");
        if (transactional) {
            b.add("    this.outside = new TransactionTemplate(transactions);")
                    .add("    this.outside.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);");
        }
        if (auditor) b.add("    this.auditorAware = auditorAware;");
        b.add("}");

        // ---- the domain's port
        FieldSpec version = MyBatisSql.version(e);
        boolean objectVersion = version != null && !version.hasDslAny("primitive", "prim");
        b.add("")
                .add("@Override")
                .add("public Optional<%s> findById(%s %s) {", root, pk.typeName(), RuleText.keyName(e, pk))
                .add("    return repository.findById(%s)%s.map(this::loaded);", RuleText.keyName(e, pk), live)
                .add("}")
                .add("")
                .add("/**")
                .add(" * Writes the aggregate - one document, its members inside it: an insert when")
                .add(" * it is new, otherwise a save that compares the version; then publishes what it")
                .add(" * raised.")
                .add(" */")
                .add("@Override")
                .add("public %s save(%s %s) {", root, root, var)
                .add("    Lifecycle life = Lifecycle.of(%s);", var)
                .add("    boolean created = isNew(%s);", var)
                .add("    if (created) {");
        String nextKey = keyExpression(pk, MongoDocs.collection(e));
        if (nextKey != null) {
            b.add(
                    "        if (%s == null) Rows.set(%s, \"%s\", %s);",
                    syntax.getter(var, pk.name()), var, pk.name(), nextKey);
        }
        b.add("        life.beforeInsert();");
        stamps(b, syntax, e, var, true, "        ");
        b.add("    } else {").add("        life.beforeUpdate();");
        stamps(b, syntax, e, var, false, "        ");
        b.add("    }")
                .add("    prepareMembers(%s);", var)
                .add("    %s saved = created ? repository.insert(%s) : repository.save(%s);", root, var, var)
                .add("    if (created) Lifecycle.of(saved).afterInsert();");
        for (FieldSpec f : members(e)) {
            if (!e.isSplitForBehavior(f.coreItemType())) continue;
            String held = syntax.getter("saved", f.name());
            // Stored now, so it keeps what it was made with.
            b.add(
                    f.isList()
                            ? "    if (%1$s != null) for (%2$s m : %1$s) Lifecycle.of(m).afterInsert();"
                            : "    if (%1$s != null) Lifecycle.of(%1$s).afterInsert();",
                    held,
                    f.coreItemType());
        }
        b.add("    publish(life);")
                .add("    return saved;")
                .add("}")
                .add("")
                .add(
                        "/** Removes it - its delete guard first - %s; then publishes what it raised. */",
                        deleted == null ? "with its members, which are inside it" : "by writing when (@deleted)")
                .add("@Override")
                .add("public void delete(%s %s) {", root, var)
                .add("    Lifecycle life = Lifecycle.of(%s);", var)
                .add("    life.beforeDelete();");
        if (deleted != null) {
            b.add("    Rows.set(%s, \"%s\", %s);", var, deleted.name(), MyBatisSql.nowType(deleted))
                    .add("    repository.save(%s);", var);
        } else {
            b.add("    repository.delete(%s);", var);
        }
        b.add("    publish(life);")
                .add("}")
                .add("")
                .add("@Override")
                .add("public boolean existsById(%s %s) {", pk.typeName(), RuleText.keyName(e, pk));
        if (deleted != null) {
            b.add("    return repository.findById(%s)%s.isPresent();", RuleText.keyName(e, pk), live);
        } else {
            b.add("    return repository.existsById(%s);", RuleText.keyName(e, pk));
        }
        b.add("}");

        // ---- the application's searches
        b.add("")
                .add("@Override")
                .add("public List<%s> findAll() {", root)
                .add(
                        "    return loaded(mongo.find(Query.query(%s.criteria(null, null)), %s.class));",
                        repositoryClass, root)
                .add("}")
                .add("")
                .add("@Override")
                .add("public List<%s> findAll(Sort sort) {", root)
                .add("    return findAll(null, null, sort, null);")
                .add("}")
                .add("")
                .add("@Override")
                .add("public List<%s> findAll(%s search, Object owner, Sort sort, Criteria condition) {", root, srch)
                .add("    Query query = query(search, owner, condition);")
                .add("    Sort order = %s.sort(sort);", repositoryClass)
                .add("    if (order != null) query.with(order);")
                .add("    return loaded(mongo.find(query, %s.class));", root)
                .add("}")
                .add("")
                .add("/** A count and a page of documents: two queries, and none for a page past the last. */")
                .add("@Override")
                .add(
                        "public Page<%s> findAll(%s search, Object owner, Pageable pageable, Criteria condition) {",
                        root, srch)
                .add("    if (pageable == null || pageable.isUnpaged()) {")
                .add("        Sort sort = pageable == null ? Sort.unsorted() : pageable.getSort();")
                .add("        List<%s> all = findAll(search, owner, sort, condition);", root)
                .add(
                        "        return new PageImpl<>(all, pageable == null ? Pageable.unpaged() : pageable, all.size());")
                .add("    }")
                .add("    long total = count(search, owner, condition);")
                .add("    List<%s> rows = Collections.emptyList();", root)
                .add("    if (total > pageable.getOffset()) {")
                .add("        Query query = query(search, owner, condition);")
                .add("        Sort order = %s.sort(pageable.getSort());", repositoryClass)
                .add("        query.with(order != null ? order : Sort.by(\"%s\"));", pk.name())
                .add("        query.skip(pageable.getOffset()).limit(pageable.getPageSize());")
                .add("        rows = loaded(mongo.find(query, %s.class));", root)
                .add("    }")
                .add("    return new PageImpl<>(rows, pageable, total);")
                .add("}")
                .add("")
                .add("@Override")
                .add("public long count(%s search, Object owner, Criteria condition) {", srch)
                .add("    return mongo.count(query(search, owner, condition), %s.class);", root)
                .add("}")
                .add("")
                .add("/** The search's own criteria, within the service's searchCondition where there is one. */")
                .add("private static Query query(%s search, Object owner, Criteria condition) {", srch)
                .add("    Criteria asked = %s.criteria(search, owner);", repositoryClass)
                .add(
                        "    return Query.query(condition == null ? asked : new Criteria().andOperator(asked, condition));")
                .add("}")
                .add("")
                .add("@Override")
                .add("public boolean narrows(%s search) {", srch)
                .add("    return %s.hasCondition(search);", repositoryClass)
                .add("}");
        String login = ServiceAccessRules.loginField(e);
        if (login != null) {
            b.add("")
                    .add("@Override")
                    .add("public List<%s> findAllByLogin(String %s) {", root, login)
                    .add("    return loaded(repository.findAllByLogin(%s));", login)
                    .add("}");
        }

        // ---- Lookup.Source
        b.add("")
                .add("/** Whose documents this finds, for the application's Lookup. */")
                .add("@Override")
                .add("public Class<?> type() {")
                .add("    return %s.class;", root)
                .add("}")
                .add("")
                .add("@Override")
                .add("public Object find(Object id) {")
                // A deleted document (@deleted) still exists for the documents that name it.
                .add("    return id == null ? null : repository.findById((%s) id).map(this::loaded).orElse(null);", key)
                .add("}");

        // ---- what save and read do underneath
        b.add("")
                .add("/** New: never written - %s. */", DddMyBatisPorts.isNewSays(e, version))
                .add("private boolean isNew(%s %s) {", root, var);
        if (objectVersion) {
            b.add("    return %s == null;", syntax.getter(var, version.name()));
        } else if (MyBatisSql.generatedKey(pk) && !pk.hasDslAny("primitive", "prim")) {
            b.add("    return %s == null;", syntax.getter(var, pk.name()));
        } else {
            b.add("    %s key = %s;", key, syntax.getter(var, pk.name()))
                    .add("    return key == null || !repository.existsById(key);");
        }
        b.add("}");

        prepareMembers(b, syntax, e, var);
        loaded(b, syntax, e);

        boolean sequenced = (nextKey != null && MongoDocs.sequenced(pk)) || membersSequenced(e);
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
                    .add(" */")
                    .add("private long next(String sequence) {");
            if (transactional) {
                b.add("    Long next = outside.execute(status -> MongoSequences.next(mongo, sequence));")
                        .add("    return next;");
            } else {
                b.add("    return MongoSequences.next(mongo, sequence);");
            }
            b.add("}");
        }

        b.add("")
                .add("/** Publishes what the aggregate raised, once it is written, as Spring Data does on save. */")
                .add("private void publish(Lifecycle life) {")
                .add("    java.util.Collection<Object> raised = life.pendingEvents();")
                .add("    if (raised == null || raised.isEmpty()) return;")
                .add("    for (Object event : new ArrayList<>(raised)) events.publishEvent(event);")
                .add("    life.eventsPublished();")
                .add("}");
        if (auditor) {
            b.add("")
                    .add("/** Who is writing: the application's AuditorAware, when it has one. */")
                    .add("private Object currentAuditor() {")
                    .add("    AuditorAware<?> aware = auditorAware.getIfAvailable();")
                    .add("    return aware == null ? null : aware.getCurrentAuditor().orElse(null);")
                    .add("}");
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

    /** The expression a new key is drawn with - a @sequence number or a @genid - or null when the key is given. */
    static String keyExpression(FieldSpec pk, String sequence) {
        if (pk == null) return null;
        if (MongoDocs.sequenced(pk)) {
            String call = String.format("next(%s)", RuleText.quote(sequence));
            String t = RuleText.simpleName(pk.typeName()).toLowerCase(Locale.ROOT);
            return t.equals("int") || t.equals("integer") ? "Math.toIntExact(" + call + ")" : call;
        }
        return MyBatisSql.genIdExpression(pk);
    }

    /** The members the document holds: a collection of them, or one. */
    static List<FieldSpec> members(EntitySpec e) {
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (FieldSpec f : MyBatisSql.fields(e)) {
            if (MongoDocs.isEmbeddedMember(e, f) && e.related(f.coreItemType()) != null) out.add(f);
        }
        return out;
    }

    /** The entities the document holds: its members, and theirs - each once. */
    static List<EntitySpec> memberEntities(EntitySpec e) {
        List<EntitySpec> out = new ArrayList<EntitySpec>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        seen.add(e.getName());
        List<EntitySpec> todo = new ArrayList<EntitySpec>();
        todo.add(e);
        while (!todo.isEmpty()) {
            EntitySpec holder = todo.remove(0);
            for (FieldSpec f : members(holder)) {
                EntitySpec target = holder.related(f.coreItemType());
                if (!seen.add(target.getName())) continue;
                out.add(target);
                todo.add(target);
            }
        }
        return out;
    }

    /** The field of a member that points back at the document holding it, or null. */
    static FieldSpec backOf(EntitySpec e, EntitySpec member) {
        for (FieldSpec f : MyBatisSql.fields(member)) {
            if (f.isEntityRef()
                    && !f.isList()
                    && e.getName().equals(f.coreItemType())
                    && MongoDocs.isBackReference(member, f)) {
                return f;
            }
        }
        return null;
    }

    static boolean membersSequenced(EntitySpec e) {
        for (EntitySpec target : memberEntities(e)) {
            if (target.pkField() != null && MongoDocs.sequenced(target.pkField())) return true;
        }
        return false;
    }

    static boolean membersRecordAuditor(EntitySpec e) {
        for (EntitySpec target : memberEntities(e)) {
            for (FieldSpec mf : MyBatisSql.fields(target)) {
                if (MyBatisSql.isValue(target, mf) && (MyBatisSql.createdBy(mf) || MyBatisSql.lastModifiedBy(mf)))
                    return true;
            }
        }
        return false;
    }

    /** The creation or modification stamps of a document, set through its fields (the setters may be the aggregate's). */
    // Empty parts, trailing ones included, are skipped or dropped anyway: split as it is.
    @SuppressWarnings("StringSplitter")
    private static void stamps(Lines b, Syntax syntax, EntitySpec e, String var, boolean create, String indent) {
        StringBuilder created = new StringBuilder();
        StringBuilder updated = new StringBuilder();
        MyBatisServiceFileRules.stamps(syntax, e, var, "\n", created, updated);
        for (String line : NEWLINE.split((create ? created : updated).toString())) {
            if (!line.trim().isEmpty()) b.add("%s%s", indent, DddMyBatisPorts.setterToRows(line.trim(), var));
        }
    }

    /** The members the document holds: a key for a new one, its creation stamps then, its modification stamps always. */
    private static void prepareMembers(Lines b, Syntax syntax, EntitySpec e, String var) {
        b.add("")
                .add(
                        "/** The members the document holds: a key and the creation stamps for a new one, the modification stamps for each. */")
                .add("private void prepareMembers(%s %s) {", e.getName(), var);
        List<String> path = new ArrayList<String>();
        path.add(e.getName());
        prepareMembers(b, syntax, e, var, "    ", path);
        b.add("}");
    }

    /** Those of one holder, and the ones they hold in turn - a member below one of its own kind ends there. */
    // Empty parts, trailing ones included, are skipped or dropped anyway: split as it is.
    @SuppressWarnings("StringSplitter")
    private static void prepareMembers(
            Lines b, Syntax syntax, EntitySpec holder, String ref, String indent, List<String> path) {
        String n = path.size() == 1 ? "" : String.valueOf(path.size());
        String m = "m" + n;
        for (FieldSpec f : members(holder)) {
            EntitySpec target = holder.related(f.coreItemType());
            if (path.contains(target.getName())) continue;
            FieldSpec mpk = target.pkField();
            String item = target.getName();
            String held = syntax.getter(ref, f.name());
            if (f.isList()) {
                b.add("%sif (%s != null) for (%s %s : %s) {", indent, held, item, m, held);
            } else {
                b.add("%s{", indent)
                        .add("%s    %s %s = %s;", indent, item, m, held)
                        .add("%s    if (%s != null) {", indent, m);
            }
            String in = indent + (f.isList() ? "    " : "        ");
            String nextKey = keyExpression(mpk, MongoDocs.collection(target));
            // A key the request gives says nothing about when the member came: its creation stamps fill an empty one.
            if (nextKey != null) {
                b.add("%sboolean added%s = %s == null;", in, n, syntax.getter(m, mpk.name()));
                b.add("%sif (added%s) Rows.set(%s, \"%s\", %s);", in, n, m, mpk.name(), nextKey);
            }
            StringBuilder created = new StringBuilder();
            StringBuilder updated = new StringBuilder();
            MyBatisServiceFileRules.stamps(syntax, target, m, "\n", created, updated);
            for (String line : NEWLINE.split(created.toString())) {
                if (line.trim().isEmpty()) continue;
                String set = DddMyBatisPorts.setterToRows(line.trim(), m);
                boolean once = nextKey != null && !updated.toString().contains(line.trim());
                b.add("%s%s%s", in, once ? "if (added" + n + ") " : "", set);
            }
            path.add(item);
            prepareMembers(b, syntax, target, m, in, path);
            path.remove(path.size() - 1);
            if (!f.isList()) b.add("%s    }", indent);
            b.add("%s}", indent);
        }
    }

    /** The documents read, each told it was loaded, its members handed the way back to it. */
    private static void loaded(Lines b, Syntax syntax, EntitySpec e) {
        String root = e.getName();
        b.add("")
                .add(
                        "/** Tells each document it was loaded, and hands its members the way back to it, which is not stored. */")
                .add("private List<%s> loaded(List<%s> read) {", root, root)
                .add("    for (%s row : read) loaded(row);", root)
                .add("    return read;")
                .add("}")
                .add("")
                .add("private %s loaded(%s row) {", root, root);
        List<String> path = new ArrayList<String>();
        path.add(root);
        loadedMembers(b, syntax, e, "row", "    ", path);
        b.add("    Lifecycle.of(row).afterLoad();").add("    return row;").add("}");
    }

    /** What one member is told when its document was read, and the members it holds in turn. */
    private static void loadedMembers(
            Lines b, Syntax syntax, EntitySpec holder, String ref, String indent, List<String> path) {
        String m = path.size() == 1 ? "m" : "m" + path.size();
        for (FieldSpec f : members(holder)) {
            EntitySpec target = holder.related(f.coreItemType());
            if (path.contains(target.getName())) continue;
            String held = syntax.getter(ref, f.name());
            String it = f.isList() ? m : held;
            Lines each = new Lines();
            FieldSpec back = backOf(holder, target);
            if (back != null) each.add("Rows.set(%s, \"%s\", %s);", it, back.name(), ref);
            if (holder.isSplitForBehavior(target.getName())) each.add("Lifecycle.of(%s).afterLoad();", it);
            path.add(target.getName());
            loadedMembers(each, syntax, target, it, "", path);
            path.remove(path.size() - 1);
            if (each.lines.isEmpty()) continue;
            String head = f.isList()
                    ? String.format("if (%s != null) for (%s %s : %s)", held, target.getName(), m, held)
                    : String.format("if (%s != null)", held);
            if (each.lines.size() == 1) {
                b.add("%s%s %s", indent, head, each.lines.get(0));
                continue;
            }
            b.add("%s%s {", indent, head);
            for (String line : each.lines) b.add("%s    %s", indent, line);
            b.add("%s}", indent);
        }
    }

    /** Lines of a class body, written with format arguments. */
    static final class Lines {
        final List<String> lines = new ArrayList<String>();

        // A line of generated code, written as String.format writes it; the Java 8 build has no FormatMethod on its
        // classpath.
        @SuppressWarnings("AnnotateFormatMethod")
        Lines add(String format, Object... args) {
            lines.add(args.length == 0 ? format : String.format(format, args));
            return this;
        }
    }
}
