package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.core.Items;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.model.repo.Method;

import java.util.ArrayList;
import java.util.List;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Base rules for the repository artifact, ported from RepositoryFilePublisher.
 * The class skeleton stays in repository.tmpl exactly as in 2.x; rules only
 * provide the variables.
 *
 * The importList and classAnnotationList slots are deliberately left unset,
 * as 2.x leaves them - their lines render blank in generated output.
 */
public class RepositoryBaseRules implements CodeRules {

    @Rule(value = "repo-vars", target = "repository", order = 10)
    void vars(EntitySpec e) {
        // Composite keys (@IdClass) use the generated <Entity>Identity class. An
        // @extend child without a key of its own is identified by the one it
        // inherits, as 2.x does (issue 475), and a composite one by its parent's
        // Identity class, the one written (issue 509).
        List<FieldSpec> keys = e.pkFieldsOrInherited();
        String identity = keys.size() > 1
                ? e.identityClassName()
                : ctx(e).syntax().typeName(keys.get(0).typeName());

        ctx(e).var("packageName", e.pkg("repository"))
              .var("entityPackageName", e.pkg("entity"))
              .var("targetModel", e.getName())
              .var("identity", identity)
              .var("className", "%sRepository", e.getName());
    }

    /**
     * The declared query methods, plus the DTO and enum imports they may
     * reference. 2.x adds those two imports only when the repository actually
     * declares methods, so a plain repository keeps a minimal import list.
     */
    @Rule(value = "repo-methods", target = "repository", order = 20)
    void methods(EntitySpec e) {
        SourceCode c = ctx(e);
        c.var("convertedReads", "");
        methodLines(c, e);
        if (!c.hasVarLines("methodList")) return;

        if (e.hasDtoModels()) ctx(e).var("dtoPackageName", e.pkg("dto"));
        if (e.pkg("enumeration") != null) ctx(e).var("enumPackageName", e.pkg("enumeration"));
    }

    /**
     * With {@code @deleted}, the reads Spring Data writes itself leave a deleted row out,
     * redeclared with a query (Spring Data runs a redeclared CRUD method's
     * {@code @Query}). The searches leave it out through the mapper's toSpec; the
     * delete is Hibernate's @SQLDelete on the entity. Nothing filters what
     * names such a row - an order line still reads the product it names.
     */
    @Rule(value = "repo-soft-delete", target = "repository", order = 21)
    void softDelete(EntitySpec e) {
        SourceCode c = ctx(e);
        if (c.compatible() || !SoftDelete.applies(e)) return;
        boolean kt = c.syntax() == Syntax.KOTLIN;
        String entity = e.getName();
        String live = "e." + SoftDelete.field(e).name() + " IS NULL";
        String byId = String.format(
                "FROM %s e WHERE e.%s = :id AND %s", entity, e.servedKeyField().name(), live);
        String all = String.format("FROM %s e WHERE %s", entity, live);
        String id = c.syntax().typeName(e.servedKeyField().typeName());
        c.varLine("methodList", "/** @deleted: a deleted row is not found by its key. */");
        query(
                c,
                kt,
                "SELECT e " + byId,
                kt
                        ? "override fun findById(@Param(\"id\") id: " + id + "): java.util.Optional<" + entity + ">"
                        : "java.util.Optional<" + entity + "> findById(@Param(\"id\") " + id + " id)");
        query(
                c,
                kt,
                "SELECT COUNT(e) > 0 " + byId,
                kt
                        ? "override fun existsById(@Param(\"id\") id: " + id + "): Boolean"
                        : "boolean existsById(@Param(\"id\") " + id + " id)");
        c.varLine("methodList", "/** @deleted: every row but the deleted ones. */");
        query(
                c,
                kt,
                "SELECT e " + all,
                kt ? "override fun findAll(): List<" + entity + ">" : "java.util.List<" + entity + "> findAll()");
        query(
                c,
                kt,
                "SELECT e " + all,
                kt
                        ? "override fun findAll(sort: org.springframework.data.domain.Sort): List<" + entity + ">"
                        : "java.util.List<" + entity + "> findAll(org.springframework.data.domain.Sort sort)");
        query(
                c,
                kt,
                "SELECT e " + all,
                kt
                        ? "override fun findAll(pageable: Pageable): Page<" + entity + ">"
                        : "Page<" + entity + "> findAll(Pageable pageable)");
        query(c, kt, "SELECT COUNT(e) " + all, kt ? "override fun count(): Long" : "long count()");
    }

    private static void query(SourceCode c, boolean kt, String jpql, String signature) {
        if (!kt) c.varLine("methodList", "@Override");
        c.varLine("methodList", "@Query(%s)", RuleText.quote(jpql))
                .varLine("methodList", "%s%s", signature, kt ? "" : ";")
                .varLine("methodList", "");
    }

    /**
     * One entry per emitted line, mirroring getMethodInfo: a query that writes
     * is marked @Modifying and transactional, a declared query becomes a
     * @Query whose parameters are named, and every method is followed by a
     * blank separator entry.
     */
    private void methodLines(SourceCode c, EntitySpec e) {
        List<String[]> converted = new ArrayList<String[]>();
        for (Method method : e.queryMethods()) {
            if (!method.isEnable()) continue;

            boolean isSelect = c.compatible()
                    ? method.getQueryInfo() == null || method.getQueryInfo().isSelectQuery()
                    : reads(method);
            if (!isSelect) {
                c.varLine("methodList", "@org.springframework.data.jpa.repository.Modifying");
            }

            boolean namedParams = false;
            if (method.getQuery() != null && method.isNeedQueryAnnotation()) {
                // A conditional query is assembled at runtime, not declared here.
                if (method.getQuery().indexOf("/* if:") > 0) continue;

                if (!isSelect) {
                    c.varLine("methodList", "@jakarta.transaction.Transactional");
                }
                String query = io.elasticore.base.util.StringUtils
                        .splitByDoubleQuotation(method.getQuery());
                if (!c.compatible() && method.isNative() && isSelect) refused(e, method);
                c.varLine(
                        "methodList",
                        "@Query(nativeQuery=%s, value=%s%s)",
                        method.isNative(),
                        query,
                        countQuery(c, e, method));
                namedParams = true;
            }

            // A signature, so the language says how it is written: Java puts
            // the return type first and closes with a semicolon, Kotlin names
            // the function and puts the return type last.
            Syntax syntax = c.syntax();
            if (namedParams && isSelect && !c.compatible()) {
                String[] read = asRead(returnType(e, method), method);
                if (read != null) {
                    if (syntax == Syntax.JAVA) convertedLines(c, e, method, read);
                    else kotlinConverted(c, e, method, read, converted);
                    continue;
                }
            }
            c.varLine(
                            "methodList",
                            "%s",
                            syntax.statement(syntax.methodSignature(
                                    "",
                                    returnType(e, method),
                                    method.getName(),
                                    parameters(syntax, method, namedParams, takesPageable(c, e, method)))))
                    .varLine("methodList", "");
        }

        if (!converted.isEmpty()) convertedClass(c, e, converted);

        // A query a test declared with EntitySpec.query: written the way the
        // loaded ones are, so a rule's effect on it can be seen in the file.
        Syntax syntax = c.syntax();
        for (io.elasticore.base.model.pub.rules.QuerySpec q : e.declaredQueries()) {
            if (!q.isSelect()) {
                c.varLine("methodList", "@org.springframework.data.jpa.repository.Modifying");
            }
            if (q.sql() != null) {
                if (!q.isSelect()) c.varLine("methodList", "@jakarta.transaction.Transactional");
                c.varLine("methodList", "@Query(nativeQuery=%s, value=%s)", q.isNative(), RuleText.quote(q.sql()));
            }
            c.varLine("methodList", "%s", syntax.statement(syntax.methodSignature(
                            "", q.returnType(), q.name(), "")))
             .varLine("methodList", "");
        }
    }

    /** Value types a driver answers as others: what Spring Data turns one of into, it turns no list of into. */
    private static final java.util.Set<String> CONVERTED = new java.util.HashSet<String>(java.util.Arrays.asList(
            "LocalDate",
            "LocalTime",
            "LocalDateTime",
            "Instant",
            "java.time.LocalDate",
            "java.time.LocalTime",
            "java.time.LocalDateTime",
            "java.time.Instant",
            "io.elasticore.springboot3.domain.Money",
            "io.elasticore.springboot3.domain.Quantity",
            "byte[]"));

    /**
     * What Spring Data is asked for in place of a result it cannot answer, and the value's class; null where it can. A
     * native query's DATE is a java.sql.Date and its CLOB a locator: a list of LocalDate, or a long text, failed when
     * the method was called.
     */
    private static String[] asRead(String returned, Method method) {
        if (!method.isNative() || returned == null) return null;
        String item = typeArgument(returned);
        String type = (item == null ? returned : item).trim();
        boolean text = method.isLongText() && "String".equals(type);
        // One of the others is converted by Spring Data or Hibernate; of an Instant Hibernate 7 answers a
        // LocalDateTime.
        boolean instant = "Instant".equals(type) || "java.time.Instant".equals(type);
        if (!text && !instant && (item == null || !CONVERTED.contains(type))) return null;
        if (item == null) return new String[] {"Object", type};
        String holder = returned.substring(0, returned.indexOf('<')).trim();
        String simple = RuleText.simpleName(holder);
        if ("Optional".equals(simple)) return new String[] {"Object", type};
        if ("Page".equals(simple) || "Slice".equals(simple)) return new String[] {holder + "<Object>", type};
        return java.util.Arrays.asList("List", "Set", "Collection").contains(simple)
                ? new String[] {"java.util.List<Object>", type}
                : null;
    }

    /** A name of the query as it is read that no other method of the repository has. */
    private static String valuesName(EntitySpec e, Method method) {
        java.util.Set<String> taken = new java.util.HashSet<String>();
        for (Method other : e.queryMethods()) taken.add(other.getName());
        String values = method.getName() + "Values";
        while (taken.contains(values)) values += "_";
        return values;
    }

    /**
     * The same in Kotlin. A body in an interface is no default method of the JVM's before Kotlin 2.2, and Spring Data
     * takes it for a query: the declared method is one of a fragment (convertedClass), which the repository extends.
     */
    private void kotlinConverted(SourceCode c, EntitySpec e, Method method, String[] read, List<String[]> converted) {
        Syntax syntax = c.syntax();
        String values = valuesName(e, method);
        String returned = returnType(e, method);
        boolean pageable = takesPageable(c, e, method);
        boolean optional = "Object".equals(read[0]) && typeArgument(returned) != null;
        StringBuilder call =
                new StringBuilder("repository.getObject().").append(values).append('(');
        if (method.getParams() != null) {
            for (Field f : method.getParams().getItemList())
                call.append(call.charAt(call.length() - 1) == '(' ? "" : ", ").append(syntax.escapeName(f.getName()));
        }
        if (pageable)
            call.append(call.charAt(call.length() - 1) == '(' ? "" : ", ").append("pageable");
        call.append(')');
        String type = syntax.typeName(read[1]) + "::class.java";
        String rows = "io.elasticore.springboot3.bean.PortRows";
        String asked = read[0].startsWith("java.util.List<") ? "List<Object>" : read[0];
        String answer;
        if ("Object".equals(read[0])) {
            answer = rows + ".value(" + call + ", " + type + ")";
            if (optional) answer = "java.util.Optional.ofNullable(" + answer + ")";
        } else if (!read[0].startsWith("java.util.List<"))
            answer = call + ".map { value -> " + rows + ".value(value, " + type + ") }";
        else {
            answer = rows + ".values(" + call + ", " + type + ")";
            if (returned.contains("Set<")) answer += ".toSet()";
        }
        c.varLine(
                        "methodList",
                        "%s%s",
                        syntax.methodSignature("", asked, values, parameters(syntax, method, true, pageable)),
                        // None is an empty Optional; where a value is declared, Spring Data refuses to answer none.
                        optional ? "?" : "")
                .varLine("methodList", "");
        converted.add(new String[] {
            syntax.methodSignature("", returned, method.getName(), parameters(syntax, method, false, pageable)),
            answer,
            values
        });
    }

    /** The fragment of a Kotlin repository: what its native queries read, as the types the model declares. */
    private static void convertedClass(SourceCode c, EntitySpec e, List<String[]> converted) {
        String repository = e.getName() + "Repository";
        String fragment = repository + "Values";
        c.var("convertedReads", ", " + fragment);
        c.varLine("convertedReadsList", "")
                .varLine(
                        "convertedReadsList",
                        "/** What native queries of %s read, as the types the model declares. */",
                        repository)
                .varLine("convertedReadsList", "interface %s {", fragment);
        for (String[] one : converted) {
            c.varLine("convertedReadsList", "")
                    .varLine(
                            "convertedReadsList", "    /** The values of %s as the type the model declares. */", one[2])
                    .varLine(
                            "convertedReadsList",
                            "    @org.springframework.transaction.annotation.Transactional(readOnly = true)")
                    .varLine("convertedReadsList", "    %s", one[0]);
        }
        c.varLine("convertedReadsList", "}")
                .varLine("convertedReadsList", "")
                .varLine("convertedReadsList", "/** Found by Spring Data, by its name. */")
                // Open: Spring makes a class of it, for its transaction.
                .varLine("convertedReadsList", "open class %sImpl(", fragment)
                .varLine(
                        "convertedReadsList",
                        "    private val repository: org.springframework.beans.factory.ObjectProvider<%s>",
                        repository)
                .varLine("convertedReadsList", ") : %s {", fragment);
        for (String[] one : converted) {
            c.varLine("convertedReadsList", "")
                    .varLine("convertedReadsList", "    override %s =", one[0])
                    .varLine("convertedReadsList", "        %s", one[1]);
        }
        c.varLine("convertedReadsList", "}");
    }

    /** The query's method as it is read, and the declared one, which answers its values as the declared type. */
    private void convertedLines(SourceCode c, EntitySpec e, Method method, String[] read) {
        String values = valuesName(e, method);
        String returned = returnType(e, method);
        boolean pageable = takesPageable(c, e, method);
        StringBuilder given = new StringBuilder();
        if (method.getParams() != null) {
            for (Field f : method.getParams().getItemList())
                given.append(given.length() == 0 ? "" : ", ").append(f.getName());
        }
        if (pageable) given.append(given.length() == 0 ? "" : ", ").append("pageable");
        String call = values + "(" + given + ")";
        String type = read[1] + ".class";
        String rows = "io.elasticore.springboot3.bean.PortRows";
        String answer;
        if ("Object".equals(read[0])) {
            answer = rows + ".value(" + call + ", " + type + ")";
            if (typeArgument(returned) != null) answer = "java.util.Optional.ofNullable(" + answer + ")";
        } else if (!read[0].startsWith("java.util.List<"))
            answer = call + ".map(value -> " + rows + ".value(value, " + type + "))";
        else {
            answer = rows + ".values(" + call + ", " + type + ")";
            if ("Set"
                    .equals(RuleText.simpleName(
                            returned.substring(0, returned.indexOf('<')).trim())))
                answer = "new java.util.LinkedHashSet<>(" + answer + ")";
        }
        Syntax syntax = c.syntax();
        String signature =
                syntax.methodSignature("", returned, method.getName(), parameters(syntax, method, false, pageable));
        c.varLine(
                        "methodList",
                        "%s",
                        syntax.statement(syntax.methodSignature(
                                "", read[0], values, parameters(syntax, method, true, pageable))))
                .varLine("methodList", "")
                .varLine("methodList", "/** The values of %s as the type the model declares. */", values)
                .varLine("methodList", "@org.springframework.transaction.annotation.Transactional(readOnly = true)")
                .varLine("methodList", "default %s {", signature.trim())
                .varLine("methodList", "    return %s;", answer)
                .varLine("methodList", "}")
                .varLine("methodList", "");
    }

    /**
     * A query that projects onto a DTO cannot be typed as that DTO: JPA hands
     * back raw tuples, so 2.x declares the row shape instead.
     */
    private String returnType(EntitySpec e, io.elasticore.base.model.repo.Method method) {
        boolean compatible = ctx(e).compatible();
        if (compatible) return projectionType(e, method.getReturnType(), true);
        String returned = projectionType(e, pageableOrList(e, method, answers(e.getName(), method)), false);
        // The repository imports the Page; a Slice is named in full.
        return isSlice(returned) ? "org.springframework.data.domain." + returned : returned;
    }

    /** Whether the declared type is a Slice: rows and whether there are more, without a count of them all. */
    public static boolean isSlice(String declared) {
        return declared != null && declared.startsWith("Slice<");
    }

    /**
     * Whether the method takes a Pageable: pageable: true says so, and a Page or
     * a Slice says it as well - it is the answer to a request for one, and
     * Spring Data starts no application whose method answers one without. A
     * query that changes rows takes none, and one whose params name a Pageable
     * has it.
     */
    public static boolean takesPageable(EntitySpec e, Method method) {
        if (!reads(method)) return false;
        if (method.getParams() != null) {
            for (Field f : method.getParams().getItemList()) {
                if ("Pageable".equals(f.getTypeInfo().getDefaultTypeName())) return false;
            }
        }
        String returned = pageableOrList(e, method, answers(e.getName(), method));
        return method.isPageable() || isSlice(returned) || (returned != null && returned.startsWith("Page<"));
    }

    /** The same in the 2.x-compatible output, where a native query takes none. */
    private static boolean takesPageable(SourceCode c, EntitySpec e, Method method) {
        return c.compatible() ? !method.isNative() && method.isPageable() : takesPageable(e, method);
    }

    /** A native query Hibernate or a database of the project would refuse is said, with what to write instead. */
    private static void refused(EntitySpec e, Method method) {
        java.util.Set<String> own = new java.util.LinkedHashSet<String>();
        for (FieldSpec f : e.rowFields()) {
            if (MyBatisSql.isValue(e, f)) own.add(MyBatisSql.column(f).toLowerCase(java.util.Locale.ROOT));
        }
        String returned = pageableOrList(e, method, answers(e.getName(), method));
        String item = returned == null ? null : typeArgument(returned);
        String row = item == null ? returned : item.trim();
        java.util.List<String> all = new ArrayList<String>();
        String twice = NativeCount.twice(method.getQuery(), e.tableName().toLowerCase(java.util.Locale.ROOT), own);
        if (twice != null && row != null && e.isKnownEntity(row)) {
            all.add("the SQL answers two columns called " + twice + ", and Hibernate reads no " + row
                    + " from such a row (NonUniqueDiscoveredSqlAliasException). Answer the columns of its table alone,"
                    + " or give the other a name of its own (AS).");
        }
        if (takesPageable(e, method)) all.addAll(NativeCount.refused(method.getQuery(), returned, databases(e)));
        for (String why : all) {
            String said =
                    String.format("[%s] repository %s.%s: %s", e.domainClassName(), e.getName(), method.getName(), why);
            if (SourceCode.firstInRun("page", said)) io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", said);
        }
    }

    /** The databases the domain's DDL is written for; none when it says none, or one wrongly (said elsewhere). */
    private static java.util.List<Database> databases(EntitySpec e) {
        try {
            return DdlConfig.forDomain(DdlConfig.global(), e::config).databases;
        } catch (IllegalArgumentException wrong) {
            return java.util.Collections.emptyList();
        }
    }

    /** The count of a native query that answers a Page (NativeCount), as the annotation's last argument. */
    private static String countQuery(SourceCode c, EntitySpec e, Method method) {
        if (c.compatible() || !method.isNative()) return "";
        String returned = pageableOrList(e, method, answers(e.getName(), method));
        if (returned == null || !returned.startsWith("Page<")) return "";
        return ", countQuery="
                + io.elasticore.base.util.StringUtils.splitByDoubleQuotation(NativeCount.of(method.getQuery()));
    }

    /** What a statement begins with, its hints, comments and opening parentheses left out. */
    private static final java.util.regex.Pattern FIRST_WORD =
            java.util.regex.Pattern.compile("^(?:\\s++|\\(|--[^\\n]*+|/\\*(?s:.*?)\\*/)*+(\\w+)");

    /** The statement a WITH leads to: the first of these words outside its parentheses that is no name (merge AS (...)). */
    private static final java.util.regex.Pattern AFTER_WITH =
            java.util.regex.Pattern.compile("\\b(select|insert|update|delete|merge)\\b(?!\\s+as\\b)");

    /**
     * Whether the method answers rows rather than changing them; one without a query always does. The parser says it,
     * and where it gave up on a statement - FOR UPDATE SKIP LOCKED, a word of one database - the statement's first
     * word does: SELECT, or a WITH that leads to one. SqlQueryInfo.isSelectQuery is the parser's answer alone, which
     * the 2.x output is written by.
     */
    public static boolean reads(Method method) {
        if (method.getQueryInfo() == null || method.getQueryInfo().isSelectQuery()) return true;
        String sql = method.getQuery() == null ? "" : method.getQuery().toLowerCase(java.util.Locale.ROOT);
        java.util.regex.Matcher first = FIRST_WORD.matcher(sql);
        if (!first.find()) return false;
        if (!"with".equals(first.group(1))) return "select".equals(first.group(1));
        java.util.regex.Matcher then = AFTER_WITH.matcher(
                io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.topLevel(sql.substring(first.start(1))));
        return then.find() && "select".equals(then.group(1));
    }

    /**
     * What the method answers: its return:, and without one what the loader takes from the query. For a SELECT the
     * parser could not read that is the count a write answers, so there it is the rows of the entity, as for any
     * native query.
     */
    public static String answers(String entity, Method method) {
        boolean unread = method.getQueryInfo() != null
                && !method.getQueryInfo().isSelectQuery()
                && !method.getQueryInfo().isReturnTypeSet();
        return unread && reads(method) ? "List<" + entity + ">" : method.getReturnType();
    }

    /**
     * A page of a projection is only what Spring Data can count: a JPQL
     * query without GROUP BY, from which it derives the count query. For a
     * native or grouping one it would count wrongly or refuse to start, so
     * the rows come back as a list - still paged by the Pageable when one is
     * passed - and the DSL is told why.
     */
    public static String pageableOrList(EntitySpec e, io.elasticore.base.model.repo.Method m, String declared) {
        if (declared == null || !declared.startsWith("Page<")) return declared;
        String item = typeArgument(declared);
        if (item == null || !e.isKnownDto(item.trim())) return declared;
        String query = m.getQuery();
        boolean grouped = query != null && query.toLowerCase(java.util.Locale.ROOT).matches("(?s).*\\bgroup\\s+by\\b.*");
        if (!m.isNative() && !grouped) return declared;
        String key = e.getName() + "." + m.getName();
        if (SourceCode.firstInRun("page", key)) {
            io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                    "[%s] repository %s.%s: a %s projection cannot be counted for a Page; it is returned as"
                            + " List<%s>. Page it yourself or drop %s.",
                    e.domainClassName(), e.getName(), m.getName(), m.isNative() ? "native" : "grouped",
                    item.trim(), m.isNative() ? "nativeQuery" : "GROUP BY"));
        }
        return "List<" + item.trim() + ">";
    }

    /**
     * What the repository returns for a declared type. A DTO projection is
     * raw rows: Object[] as 2.x declares it, or - in v3 and Kotlin - named
     * Tuples, which TupleMapper turns into the DTO by column alias, so the
     * layer above can be typed with the DTO the DSL named.
     */
    /**
     * The type argument of a one-argument generic - List, Page, Optional -
     * or null for a plain type. StringUtils.findParameterType reads List only,
     * which is what 2.x asks of it and must go on answering.
     */
    public static String typeArgument(String type) {
        if (type == null) return null;
        String t = type.trim();
        int open = t.indexOf('<');
        if (open < 0 || !t.endsWith(">")) return null;
        return t.substring(open + 1, t.length() - 1).trim();
    }

    public static String projectionType(EntitySpec e, String declared, boolean compatible) {
        String param = compatible ? io.elasticore.base.util.StringUtils.findParameterType(declared)
                : typeArgument(declared);
        String item = param != null ? param : declared;
        if (item == null || !e.isKnownDto(item.trim())) return declared;
        if (compatible) return param != null ? "List<Object[]>" : declared;
        return param != null ? declared.replace(param, "jakarta.persistence.Tuple") : "jakarta.persistence.Tuple";
    }

    /**
     * Parameter list of one method. A declared query binds its parameters by
     * name, and the Pageable is a trailing one.
     * The separator is " ," as 2.x writes it.
     */
    private String parameters(Syntax syntax, Method method, boolean namedParams, boolean pageable) {
        StringBuilder sb = new StringBuilder();
        Items<Field> params = method.getParams();
        if (params != null) {
            for (Field f : params.getItemList()) {
                if (sb.length() > 0) sb.append(" ,");
                if (namedParams) {
                    sb.append(String.format("@Param(%s) ", RuleText.quote(f.getName())));
                }
                sb.append(syntax.parameter(f.getTypeInfo().getDefaultTypeName(), f.getName()));
            }
        }
        if (pageable) {
            if (sb.length() > 0) sb.append(",");
            sb.append(" ").append(syntax.parameter("Pageable", "pageable"));
        }
        return sb.toString();
    }
}
