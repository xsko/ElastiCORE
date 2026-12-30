package io.elasticore.base.model.pub.rules.lang.java;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.ValueReference;
import io.elasticore.base.model.pub.rules.base.RuleText;
import io.elasticore.base.model.pub.rules.ddd.DddReferenceRules;

import java.util.ArrayList;
import java.util.List;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * CoreService rendering for the 3.0 clean mode (v3/service.tmpl).
 *
 * The v3 service skeleton keeps every method shape in the template, and
 * MethodSections recognizes each method (javadoc section + signature name)
 * so endpoint selection stays consistent across artifacts: an entity marked
 * @readonly loses its write methods in the CONTROLLER and in the SERVICE,
 * leaving no dead service code behind.
 *
 * Method ids equal the method names; overloads share one id:
 *   findAll, findById, findBySearch, listBySearch, countBySearch,
 *   save, update, batchUpdate, delete, deleteById, updateBySpecification
 *
 * This is the isExposeOutput shape of 2.x's ServiceSrcPublisher - the only
 * one that applies here, since RulesGenRunner only emits a v3 CoreService
 * for an entity that is @expose or @service to begin with. 2.x's plain
 * isListOutput/isPageOutput branches exist for entities that get a service
 * without either meta, which v3 never does.
 *
 * The JOIN FETCH of 2.x (withJoinFetches(), for @fetchjoin and
 * table.autoJoin) is written for an entity that asks for it (joinFetchVars).
 * Not ported: the custom cb.construct(...) projection overloads
 * (isCustomListOutput/isCustomPageOutput), a query-shape optimization layered
 * on top of the same public method surface.
 */
public class JpaServiceFileRules implements CodeRules {

    private static final String WRITTEN_ROW = "io.elasticore.springboot3.entity.WrittenRow";

    /** How the saved row a command answers ends, with a place for the command's name; readBackClose where it has none. */
    private static final String ANSWERS_A_COMMAND = "readBackCommand";

    /** What stands behind the save of a command: the row is flushed for the answer in a transaction of that method. */
    public static String closeOf(SourceCode c, String command) {
        String close = c.varValue(ANSWERS_A_COMMAND);
        if (close != null && !close.isEmpty()) return String.format(close, command);
        return c.varValue("readBackClose") == null ? "" : c.varValue("readBackClose");
    }

    /**
     * The relations fetched with the root - @fetchjoin, or every relation to
     * an entity under table.autoJoin - chosen by the rule 2.x's CoreService
     * uses (JpaServiceCompatFileRules.fetchedRelations), and fetched where 2.x
     * fetches them: the paged search, findBySearch.
     *
     * Until 3.0.261028-rc3 this service had no JOIN FETCH: each listed
     * row loaded those relations with a query of its own (N+1), and an
     * extension service calling withJoinFetches() did not compile. The method
     * is written only for an entity that asks for a fetch, so every other
     * service is unchanged.
     */
    private void joinFetchVars(SourceCode c, EntitySpec e) {
        c.slot("joinFetchMethod");
        List<FieldSpec> fetched = JpaServiceCompatFileRules.fetchedRelations(e, e.allFields());
        if (fetched.isEmpty()) {
            c.var("fetchSpec", "");
            return;
        }
        c.var("fetchSpec", ".and(withJoinFetches())");
        String joinType = "jakarta.persistence.criteria.JoinType.LEFT";
        boolean kotlin = c.syntax() == Syntax.KOTLIN;
        StringBuilder names = new StringBuilder();
        for (FieldSpec f : fetched) {
            if (names.length() > 0) names.append(", ");
            names.append(f.name());
        }
        c.varLine("joinFetchMethod", "")
                .varLine("joinFetchMethod", "/**")
                .varLine(
                        "joinFetchMethod",
                        " * Fetches %s with each %s in one query, rather than a query per row;",
                        names,
                        e.getName())
                .varLine("joinFetchMethod", " * not for the count query a page also runs.");
        boolean distinct = comparable(e.getName(), 0);
        for (FieldSpec f : fetched)
            distinct &= comparable(
                    f.raw() == null ? f.coreItemType() : f.raw().getTypeInfo().getCoreItemType(), 0);
        if (!distinct) {
            c.varLine(
                            "joinFetchMethod",
                            " * Without DISTINCT: not every database compares the long text, JSON or binary columns read here.")
                    .varLine(
                            "joinFetchMethod",
                            " * A condition of your own on the rows of a list asks for them with exists, not with a join.");
        }
        c.varLine("joinFetchMethod", " */");
        if (kotlin) {
            c.varLine("joinFetchMethod", "protected fun withJoinFetches(): Specification<%s> = Specification { root, query, _ ->",
                    e.getName())
             .varLine("joinFetchMethod", "    if (query != null && query.resultType != Long::class.javaObjectType) {");
            for (FieldSpec f : fetched) {
                c.varLine("joinFetchMethod", "        root.fetch<%s, Any>(\"%s\", %s)", e.getName(), f.name(), joinType);
            }
            if (distinct) c.varLine("joinFetchMethod", "        query.distinct(true)");
            c.varLine("joinFetchMethod", "    }")
                    .varLine("joinFetchMethod", "    null")
                    .varLine("joinFetchMethod", "}");
        } else {
            c.varLine("joinFetchMethod", "protected Specification<%s> withJoinFetches() {", e.getName())
             .varLine("joinFetchMethod", "    return (root, query, cb) -> {")
             .varLine("joinFetchMethod", "        if (query != null && !Long.class.equals(query.getResultType())) {");
            for (FieldSpec f : fetched) {
                c.varLine("joinFetchMethod", "            root.fetch(\"%s\", %s);", f.name(), joinType);
            }
            if (distinct) c.varLine("joinFetchMethod", "            query.distinct(true);");
            c.varLine("joinFetchMethod", "        }")
                    .varLine("joinFetchMethod", "        return null;")
                    .varLine("joinFetchMethod", "    };")
                    .varLine("joinFetchMethod", "}");
        }
    }

    /** Column types a database has no equality for, so that SELECT DISTINCT over them is refused: json, a CLOB, XML. */
    private static final java.util.regex.Pattern NO_EQUALITY =
            java.util.regex.Pattern.compile("(?i)json|xml|[bn]?clob|blob|(tiny|medium|long|n)?text|image|long( raw)?");

    /**
     * Whether every database can compare the rows of the type, as SELECT DISTINCT does. Oracle refuses a CLOB (ORA-00932),
     * PostgreSQL a json, SQL Server a text. The query answers each row once without it: Hibernate gives a root whose list
     * it fetched once.
     */
    private static boolean comparable(String type, int depth) {
        io.elasticore.base.model.entity.Entity entity = type == null || depth > 4 ? null : entityOf(type);
        if (entity == null) return true;
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        if (fields == null) return true;
        for (Field f : fields.getList()) {
            if (f.hasAnnotation("transient") || f.hasAnnotation("formula")) continue;
            if (f.hasAnnotation("text") || f.hasAnnotation("longtext") || f.hasAnnotation("lob")) return false;
            String definition = f.getAnnotationValue("columndef");
            if (definition != null
                    && NO_EQUALITY
                            .matcher(definition.replaceAll("[\"']|\\(.*", "").trim())
                            .matches()) return false;
            io.elasticore.base.model.entity.Entity value =
                    entityOf(f.getTypeInfo().getCoreItemType());
            if (value != null
                    && value.getMetaInfo().hasMetaAnnotation("embeddable")
                    && !comparable(f.getTypeInfo().getCoreItemType(), depth + 1)) return false;
        }
        return true;
    }

    private static io.elasticore.base.model.entity.Entity entityOf(String type) {
        io.elasticore.base.ECoreModelContext context = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
        return context == null ? null : context.findModelComponent(type, io.elasticore.base.model.entity.Entity.class);
    }

    @Rule(value = "v3-service-vars", target = "service", order = 10)
    void vars(EntitySpec e) {
        SourceCode c = ctx(e);

        // The access and password slots: empty unless the DSL asks for them
        // (ServiceAccessRules), and an empty paragraph takes its line with it.
        for (String slot : io.elasticore.base.model.pub.rules.base.ServiceAccessRules.SLOTS) c.slot(slot);
        c.slot("deriveBeforeSave");
        for (String slot : io.elasticore.base.model.pub.rules.base.HtmlRules.SLOTS) c.slot(slot);
        for (String inline : io.elasticore.base.model.pub.rules.base.ServiceAccessRules.INLINE) c.var(inline, "");

        // A dedicated search-result DTO takes precedence over the plain one,
        // the same fallback ControllerBaseRules and ServiceTestBaseRules use.
        String searchResultDto = e.searchResultDtoName();
        boolean hasCustomResult = searchResultDto != null;
        if (searchResultDto == null) searchResultDto = String.format("%sDTO", e.getName());
        String toSearchListMappingName = hasCustomResult
                ? String.format("to%s", searchResultDto) : "toDTO";

        // dynamicupdate defaults on; only an explicit @dynamicupdate(false)
        // turns off skip-null merging in the mapper's update path.
        boolean isSkipNull = !"false".equals(e.metaValue("dynamicupdate"));

        c.var("packageName", e.pkg("service"))
                .var("entityPackageName", e.pkg("entity"))
                .var("dtoPackageName", e.pkg("dto"))
                .var("repositoryPackageName", e.pkg("repository"))
                .var("j2eePkgName", "jakarta")
                .var("entityClassName", e.getName())
                .var("isAbstractEntity", String.valueOf(e.isAbstractEntity()))
                .var("className", "%sCoreService", e.getName())
                .var("domainName", e.domainClassName())
                .var("mapperName", "%sMapper", e.domainClassName())
                .var("dtoClassName", "%sDTO", e.getName())
                .var("keyDtoClassName", "%sKeyDTO", e.getName())
                .var("searchDTOClassName", e.searchDtoClassName())
                .var("searchResultDTOClassName", searchResultDto)
                .var("toSearchListMappingName", toSearchListMappingName)
                .var("isSkipNull", String.valueOf(isSkipNull))
                // The helper holds its repositories as fields with generated
                // accessors in Java and as properties in Kotlin, so how the service
                // reaches one is the language's business.
                .var(
                        "repositoryRef",
                        c.syntax()
                                .getter(
                                        "helper",
                                        io.elasticore.base.model.pub.rules.base.RuleText.uncapital(e.getName())));

        io.elasticore.base.model.pub.rules.base.ServiceHooks.vars(
                c,
                e,
                searchResultDto,
                c.syntax() == Syntax.KOTLIN
                        ? "Specification<" + e.getName() + ">?"
                        : "Specification<" + e.getName() + ">");

        // What tells that an update by a search asks for nothing: no predicate at all. Where every search leaves the
        // deleted rows out (@deleted), that condition alone - a single one lists no conjuncts, two of them do.
        String asksNothing = "own == null";
        if (io.elasticore.base.model.pub.rules.base.SoftDelete.applies(e)) {
            asksNothing += " || " + c.syntax().getter("own", "expressions") + ".isEmpty()";
        }
        c.var("asksNothing", asksNothing);

        String pkFromDto = pkVars(c, e);
        dependencyVars(c, e);
        joinFetchVars(c, e);
        writeGuardVars(c, e, isSkipNull, pkFromDto);
        // A masked field sent back unchanged keeps its stored value (MaskedFields); nothing without one.
        c.var(
                "maskKeep",
                io.elasticore.base.model.pub.rules.base.MaskedFields.keepStatements(c.syntax(), e, "        "));
        eachVars(c, e);
    }

    /** What a row keeps of an update by a search, and what the loop calls the DTO it writes. */
    public static void eachVars(SourceCode c, EntitySpec e) {
        eachVars(c, e, false);
    }

    /**
     * What a row keeps of an update by a search.
     *
     * @param once whether the DTO is what keeps an {@code @updatable(false)} field, as over MongoDB, and no column
     */
    public static void eachVars(SourceCode c, EntitySpec e, boolean once) {
        c.var(
                        "maskEach",
                        io.elasticore.base.model.pub.rules.base.MaskedFields.eachStatements(
                                c.syntax(), e, "            ", once))
                .var("eachDto", io.elasticore.base.model.pub.rules.base.MaskedFields.eachDto(c.syntax(), e, once));
    }

    /**
     * What the service is handed, and how its methods reach it.
     *
     * The default is the domain's repository helper, as it always was: one
     * Spring Data repository answers both the aggregate's own life (find one,
     * save, delete) and the searches. The names the methods use - cmdRef for
     * the first, qryRef for the second, emRef for the EntityManager the
     * mapper resolves references with - are separate so a composed rule set
     * can hand the service ports instead without owning the template; the
     * hexagonal one does (DddRepositoryPortRules).
     */
    private void dependencyVars(SourceCode c, EntitySpec e) {
        Syntax syntax = c.syntax();
        boolean kotlin = syntax == Syntax.KOTLIN;
        String helper = String.format("%sRepositoryHelper", e.domainClassName());
        String repository = syntax.getter("helper",
                io.elasticore.base.model.pub.rules.base.RuleText.uncapital(e.getName()));

        c.varLine("dependencyImportList", kotlin ? "import %s.*" : "import %s.*;", e.pkg("repository"));
        if (kotlin) {
            c.var("ctorParams", "protected val helper: %s", helper);
        } else {
            c.varLine("dependencyList", "protected final %s helper;", helper)
             .varLine("dependencyList", "")
             .varLine("dependencyList", "public %sCoreService(%s helper) {", e.getName(), helper)
             .varLine("dependencyList", "    this.helper = helper;")
             .varLine("dependencyList", "}");
        }
        c.var("cmdRef", repository)
                .var("qryRef", repository)
                .var("emRef", syntax.getter("helper", "entityManager"))
                // What a saved row is passed through before the reply is made from
                // it: nothing, unless a rule set needs the row read back.
                .var("readAhead", "")
                .var("readBackOpen", "")
                .var("readBackClose", "")
                // What is said to JPA of new members before the root is saved: nothing, unless their keys are
                // the request's (DddCollectionRules).
                .var("insertMembers", "")
                .var("insertMembersUpdate", "")
                .var("insertMembersEach", "");
    }

    /**
     * What a write answers is the row as the next read has it (WrittenRow): its new version, the digits of its columns, the
     * rows it refers to by their ids. The MyBatis and MongoDB services read it through their own repositories. After the
     * ports (15), which bring an EntityManager of their own.
     */
    @Rule(value = "service-written-row", target = "service", order = 16)
    void writtenRow(EntitySpec e) {
        SourceCode c = ctx(e);
        if (c.compatible()
                || io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                || io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return;
        c.var("readBackOpen", "%s.of(%s, this, ", WRITTEN_ROW, c.varValue("emRef"))
                .var("readBackClose", ")")
                .var(ANSWERS_A_COMMAND, ", \"%s\")");
        // One field for a key, and a findById that JPA answers from the rows it has: not the query of @deleted.
        if (e.servedKey().size() != 1 || io.elasticore.base.model.pub.rules.base.SoftDelete.applies(e)) return;
        Syntax s = c.syntax();
        String key = s.getter("dto", e.servedKey().get(0).name());
        c.var(
                "readAhead",
                "\n        %s",
                s.statement(String.format(
                        "%s.ahead(%s, %s, %s)",
                        WRITTEN_ROW,
                        c.varValue("emRef"),
                        s.javaClassLiteral(e.getName()),
                        s == Syntax.KOTLIN
                                ? "dtoList.map { dto -> " + key + " }"
                                : "dtoList.stream().map(dto -> " + key + ").toList()")));
    }

    /**
     * The one row a save cascades to is inserted first where the request gives its key (MembersByKey). After the
     * domain rules' own (41), which say it for the members of an aggregate.
     */
    @Rule(value = "service-insert-cascaded", target = "service", order = 42)
    void insertCascadedRow(EntitySpec e) {
        SourceCode c = ctx(e);
        String said = c.varValue("insertMembers");
        if (c.compatible() || said == null || !said.isEmpty()) return;
        if (io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                || io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return;
        if (io.elasticore.base.model.pub.rules.base.MembersByKey.cascadesToAGivenKey(e)) {
            io.elasticore.base.model.pub.rules.ddd.DddCollectionRules.insertFirst(c);
        }
    }

    /**
     * The layered code: a request that points at a row without the row's key is refused (400) before the save, which
     * JPA refuses as an unsaved row (500). After beforeSave, where the application may save the row itself. The domain
     * rules ask in the entity, and whether the row is there with it (requireReferences).
     */
    @Rule(value = "service-reference-keys", target = "service", order = 43)
    void referencesHaveTheirKeys(EntitySpec e) {
        SourceCode c = ctx(e);
        if (c.compatible() || c.varValue("insertMembers") == null || c.hasRule("ddd-reference-exists-service")) return;
        List<String> lines = new ArrayList<String>();
        for (FieldSpec f : e.allFields()) {
            List<ValueReference> held = new ArrayList<ValueReference>();
            // One joined on a field of the value (@joinBy) has its key there, not in an object.
            for (ValueReference reference : e.valueReferences(f.name())) if (!reference.joined()) held.add(reference);
            // The entity's own only where the request carries the row: by its key field alone it has the key.
            if (e.rowReference(f.name()) != null && carriesTheRow(e, f)) held.add(e.rowReference(f.name()));
            for (ValueReference reference : held)
                lines.addAll(DddReferenceRules.withItsKey(reference, "entity", c.syntax()));
        }
        if (lines.isEmpty()) return;
        String indent = "\n        ";
        for (String slot : new String[] {"insertMembers", "insertMembersUpdate", "insertMembersEach"}) {
            StringBuilder said = new StringBuilder();
            for (String line : lines) said.append(indent).append(line);
            c.var(slot, said + c.varValue(slot));
            indent += "    ";
        }
    }

    /** Whether the DTO has the relation as an object, not its key field alone. */
    private static boolean carriesTheRow(EntitySpec e, FieldSpec f) {
        for (FieldSpec d : e.dtoFields()) if (d.name().equals(f.name())) return !d.isBaseType();
        return false;
    }

    /**
     * Whether the entity's field is a primitive. The mark @primitive does not make it one: it is of the DTO, whose
     * key and version are 0 where the request has none, and that 0 is not the row's.
     */
    private static boolean primitive(FieldSpec f) {
        String type = f.typeName();
        return type != null && !type.isEmpty() && Character.isLowerCase(type.charAt(0));
    }

    private static boolean numeric(String typeName) {
        String t = io.elasticore.base.model.pub.rules.base.RuleText.simpleName(typeName)
                .toLowerCase(java.util.Locale.ROOT);
        return t.equals("long") || t.equals("integer") || t.equals("int") || t.equals("short");
    }

    /**
     * A key the database generates is the database's on a create.
     *
     * A client that sends one for a row that does not exist would otherwise
     * reach persist() with the key set, which JPA refuses as a detached
     * entity. An existing one is refused before this (DuplicateKeyException).
     */
    private void idResetVar(SourceCode c, EntitySpec e) {
        StringBuilder reset = new StringBuilder();
        for (FieldSpec pk : e.servedKey()) {
            String gen = pk.generationType();
            boolean generated = (gen != null && !gen.isEmpty()) || pk.hasDsl("sequence") || pk.hasDsl("identity");
            if (!generated) continue;
            if (primitive(pk)) continue;
            reset.append("\n        ").append(c.syntax().statement(c.syntax().setter("entity", pk.name(), "null")));
        }
        c.var("createIdReset", reset.toString());
    }

    /**
     * The checks a write makes before it touches a row.
     *
     * Validation: a create is checked whole, as the controller's @Valid would;
     * an update only for what it sends, because a skip-null merge leaves
     * every absent field as it was (BeanValidation.validatePresent).
     *
     * The optimistic lock: when the entity declares a version, the version
     * the request carries is compared with the row's before the merge. The
     * DTO's version is read by name at run time, so a DTO declared without
     * one still compiles and is simply not checked.
     *
     * A create never carries a version into the row: with it null, Spring
     * Data persists rather than merges, so a create cannot update.
     */
    private void writeGuardVars(SourceCode c, EntitySpec e, boolean isSkipNull, String pk) {
        Syntax syntax = c.syntax();
        boolean kotlin = syntax == Syntax.KOTLIN;

        c.var("validateUpdate", io.elasticore.base.model.pub.rules.base.JsonViews.validateUpdate(c, e, isSkipNull));
        c.var("keyRequired", io.elasticore.base.model.pub.rules.base.JsonViews.keyRequired(c, e));

        FieldSpec version = null;
        for (FieldSpec f : e.allFields()) {
            if (f.isVersion()) { version = f; break; }
        }
        idResetVar(c, e);
        // A counter, not a timestamp: a date version loses its fraction of a
        // second in the DTO's JSON format and would never compare equal.
        if (version != null && !numeric(version.typeName())) version = null;
        if (version == null) {
            c.var("versionCheck", "").var("createVersionReset", "");
            return;
        }

        String check = String.format("io.elasticore.springboot3.validation.VersionCheck.check(dto, %s, %s, %s, %s)",
                io.elasticore.base.model.pub.rules.base.RuleText.quote(version.name()),
                syntax.getter("entity", version.name()),
                syntax == Syntax.KOTLIN ? e.getName() + "::class.java" : e.getName() + ".class", pk);
        // Appended to the line before it, so an entity without a version gets
        // no empty line where the check would have been.
        String nl = "\n";
        c.var("versionCheck", nl + "        " + syntax.statement(check));

        // A primitive version cannot be cleared; it starts at zero anyway.
        c.var("createVersionReset", primitive(version) ? ""
                : nl + "        " + syntax.statement(syntax.setter("entity", version.name(), "null")));
    }

    /**
     * The by-id method parameter list and the identifier expressions built
     * from it, ported from ServiceSrcPublisher's sb/sb2/sb3. A composite key
     * (more than one @id/@pk field) is passed as separate parameters and
     * wrapped into the generated &lt;Entity&gt;Identity (an inheriting child's is its
     * parent's) only where a single id argument is actually needed - the JpaRepository calls.
     *
     *   pkDtoDefine    "Type1 field1 ,Type2 field2"   - findById/deleteById's own parameter list
     *   pkDtoParamInfo "dto.getField1() ,dto.getField2()" - calling deleteById(...) from a KeyDTO
     *   pkDtoInfo      identifier built from a DTO instance (update/batchUpdate)
     *   pkDtoInfo2     identifier built from the raw parameters (inside findById/deleteById)
     */
    private String pkVars(SourceCode c, EntitySpec e) {
        Syntax syntax = c.syntax();
        List<FieldSpec> pks = e.servedKey();
        boolean composite = pks.size() > 1;

        StringBuilder define = new StringBuilder();
        StringBuilder fromDto = new StringBuilder();
        StringBuilder fromArgs = new StringBuilder();
        // The identifier a caller hands in may be absent - the DTO it came
        // from declares it so - which is what the parameter says. The lookup
        // it is then handed to takes a value, so that is where it is asserted.
        StringBuilder idFromDto = new StringBuilder();
        StringBuilder idFromArgs = new StringBuilder();
        for (int i = 0; i < pks.size(); i++) {
            FieldSpec f = pks.get(i);
            if (i > 0) {
                define.append(" ,");
                fromDto.append(" ,");
                fromArgs.append(" ,");
                idFromDto.append(" ,");
                idFromArgs.append(" ,");
            }
            String name = RuleText.keyName(e, f);
            define.append(syntax.parameter(syntax.nullableType(f.typeName()), name));
            fromDto.append(syntax.getter("dto", f.name()));
            fromArgs.append(name);
            idFromDto.append(syntax.notNull(syntax.getter("dto", f.name())));
            idFromArgs.append(syntax.notNull(name));
        }

        String pkDtoInfo;
        String pkDtoInfo2;
        if (composite) {
            String identityType = e.identityClassName();
            pkDtoInfo = syntax.newInstance(identityType, fromDto.toString());
            pkDtoInfo2 = syntax.newInstance(identityType, fromArgs.toString());
        } else {
            pkDtoInfo = idFromDto.toString();
            pkDtoInfo2 = idFromArgs.toString();
        }

        StringBuilder present = new StringBuilder();
        StringBuilder presentAny = new StringBuilder();
        for (int i = 0; i < pks.size(); i++) {
            FieldSpec pk = pks.get(i);
            // A @primitive key is a long in the DTO and cannot be null: it is
            // always "present", and "set" means other than its zero.
            boolean primitive = pk.hasDslAny("primitive", "prim");
            String read = syntax.getter("dto", pk.name());
            if (i > 0) { present.append(" && "); presentAny.append(" || "); }
            if (primitive && syntax == Syntax.KOTLIN) {
                // Kotlin has no primitive declaration to lean on: the DTO field
                // is a Long or an Int, possibly nullable, so it keeps its null
                // check and compares with a zero of its own type.
                String zero = pk.typeName() != null
                                && pk.typeName()
                                        .toLowerCase(java.util.Locale.ROOT)
                                        .startsWith("long")
                        ? "0L"
                        : "0";
                present.append(read + " != null");
                presentAny.append("(" + read + " != null && " + read + " != " + zero + ")");
            } else {
                present.append(primitive ? "true" : read + " != null");
                presentAny.append(primitive ? "(" + read + " != 0)" : read + " != null");
            }
        }
        c.var("pkPresent", present.toString())
         .var("pkPresentAny", presentAny.toString());

        c.var("pkDtoDefine", define.toString())
         .var("pkDtoParamInfo", fromDto.toString())
         .var("pkDtoInfo", pkDtoInfo)
         .var("pkDtoInfo2", pkDtoInfo2);
        return pkDtoInfo;
    }

    /**
     * Mirror of the controller endpoint selection for the service layer:
     * a @readonly entity keeps only query methods; @restExclude ids that
     * name service methods drop those too.
     */
    @Rule(value = "v3-service-method-filter", target = "service", order = 20)
    void methodFilter(EntitySpec e) {
        if (e.hasMeta("readonly")) {
            ctx(e).excludeMethod("save", "update", "batchUpdate", "delete", "deleteById",
                    "updateBySpecification");
        }
        // With update goes batchUpdate, which calls it (restExcluded).
        for (String id : io.elasticore.base.model.pub.rules.base.ControllerBaseRules.restExcluded(e, true)) {
            ctx(e).excludeMethod(id);
        }
    }
}
