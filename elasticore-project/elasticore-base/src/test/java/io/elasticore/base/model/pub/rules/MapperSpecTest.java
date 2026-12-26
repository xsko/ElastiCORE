package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import io.elasticore.base.model.pub.rules.base.MapperSpecRules;
import io.elasticore.base.model.pub.rules.verify.BlueprintLoader;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JPA Specification generation, the largest single gap in the mapper layer:
 * makeSpecificationFieldCode is 240 lines of 2.x that had no counterpart.
 *
 * The primary case compares against the toSpec pair committed in
 * ContentMapper.java. The search DTO fed to the rules mirrors what the
 * search-DTO publisher derives from the entity - string fields get the
 * automatic form, date-times get between, everything else eq - because
 * that derivation happens upstream of emission.
 */
public class MapperSpecTest {

    private static final String GOLDEN =
            "elasticore-template/src/main/java/io/elasticore/blueprint/domain/content/dto/ContentMapper.java";

    private static class TestLoader extends AbstractModelLoader {
        Field parse(String name, String fieldLine) {
            return super.parseFieldLine(name, fieldLine, null);
        }

        /** A field as the model of that name declares it: a parent's field, as its child inherits it. */
        Field parse(String name, String fieldLine, String declaredBy) {
            java.util.Map<String, io.elasticore.base.model.core.Annotation> meta =
                    new java.util.HashMap<String, io.elasticore.base.model.core.Annotation>();
            meta.put("name", io.elasticore.base.model.core.Annotation.create("name", declaredBy));
            return super.parseFieldLine(name, fieldLine, io.elasticore.base.model.MetaInfo.creat(null, meta, null));
        }
    }

    private final TestLoader loader = new TestLoader();

    private String render(EntitySpec e) {
        return new RuleEngine().register(new MapperSpecRules())
                .register(new io.elasticore.base.model.pub.rules.base.MapperSpecShellRules())
                .run(e, "mapper").renderBlock("spec");
    }

    /** CommentSrchDTO as the search-DTO publisher derives it. */
    private EntitySpec commentSearchDto() {
        return new EntitySpec("Comment")
                .addField(loader.parse("articleArticleId", "string(36) @search(eq) @ref(article.articleId)"))
                .addField(loader.parse("commentId", "long @search(eq)"))
                .addField(loader.parse("content", "text @search"))
                .addField(loader.parse("authorName", "string(100) @search(like)"))
                .addField(loader.parse("authorEmail", "string(100) @search(eq)"))
                .addField(loader.parse("approved", "boolean @search(eq)"))
                .addField(loader.parse("createdBy", "string(50) @search"))
                .addField(loader.parse("createDate", "datetime @search(between)"))
                .addField(loader.parse("lastModifiedBy", "string(50) @search"))
                .addField(loader.parse("lastModifiedDate", "datetime @search(between)"));
    }

    // ------------------------------------------------------------------

    @Test
    public void toSpec_matchesCommittedContentMapper() throws IOException {
        String actual = render(commentSearchDto());
        String expected = extractToSpec();

        assertEquals(expected, actual);
    }

    /** From the toSpec(searchDTO) declaration to the close of the second overload. */
    private String extractToSpec() throws IOException {
        List<String> lines = readLines(golden());
        String start = "    public static Specification<Comment> toSpec(CommentSrchDTO searchDTO){";
        int s = lines.indexOf(start);
        assertTrue(s >= 0, "toSpec not found in ContentMapper.java");

        int closers = 0;
        int end = -1;
        for (int i = s; i < lines.size(); i++) {
            if (lines.get(i).equals("    }")) {
                closers++;
                if (closers == 2) { end = i; break; }
            }
        }
        assertTrue(end > s, "toSpec end not found");

        StringBuilder sb = new StringBuilder();
        for (int i = s; i <= end; i++) {
            sb.append(lines.get(i)).append('\n');
        }
        return sb.toString();
    }

    // ---- condition coverage beyond what the golden exercises ----------

    private String oneField(String dsl) {
        EntitySpec e = new EntitySpec("Order").addField(loader.parse("f", dsl));
        return render(e);
    }

    @Test
    public void comparisonConditions() {
        assertTrue(oneField("long @search(>=)").contains(
                "sp = sp.and((r,q,c) -> c.greaterThanOrEqualTo(r.get(\"f\"),f));"), oneField("long @search(>=)"));
        assertTrue(oneField("long @search(<=)").contains(
                "sp = sp.and((r,q,c) -> c.lessThanOrEqualTo(r.get(\"f\"),f));"), oneField("long @search(<=)"));
        assertTrue(oneField("long @search(>)").contains(
                "sp = sp.and((r,q,c) -> c.greaterThan(r.get(\"f\"),f));"), oneField("long @search(>)"));
        assertTrue(oneField("long @search(<)").contains(
                "sp = sp.and((r,q,c) -> c.lessThan(r.get(\"f\"),f));"), oneField("long @search(<)"));
    }

    @Test
    public void likeVariants() {
        assertTrue(oneField("string(30) @search(like)").contains(
                "c.like(r.get(\"f\"),\"%\" +trim(f)+ \"%\")"), oneField("string(30) @search(like)"));

        String ignoreCase = oneField("string(30) @search(%__%)");
        assertTrue(ignoreCase.contains(
                "c.like(c.lower(r.get(\"f\")),\"%\" +f.toLowerCase()+ \"%\")"), ignoreCase);

        String eqIgnoreCase = oneField("string(30) @search(__=)");
        assertTrue(eqIgnoreCase.contains(
                "c.equal(c.lower(r.get(\"f\")),f.toLowerCase())"), eqIgnoreCase);

        String suffix = oneField("string(30) @search(%_)");
        assertTrue(suffix.contains("c.like(r.get(\"f\"),\"%\" +trim(f))"), suffix);
    }

    private String renderIn(SourceCode.TemplateSet set, String fieldLine) {
        EntitySpec e = new EntitySpec("Order").addField(loader.parse("f", fieldLine));
        RuleEngine engine = new RuleEngine().templateSet(set).register(new MapperSpecRules());
        engine.register(set == SourceCode.TemplateSet.KOTLIN
                ? new io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperSpecShellRules()
                : new io.elasticore.base.model.pub.rules.base.MapperSpecShellRules());
        return engine.run(e, "mapper").renderBlock("spec");
    }

    /**
     * The clean output reads a string's like as contains-ignoring-case, trimmed;
     * %_% keeps case, and the ignore-case symbols trim and lower in the root locale.
     */
    @Test
    public void likeIgnoresCase_v3() {
        SourceCode.TemplateSet v3 = SourceCode.TemplateSet.V3;
        String like = renderIn(v3, "string(30) @search(like)");
        assertTrue(
                like.contains(
                        "c.like(c.lower(r.get(\"f\")),\"%\" +likeText(trim(f).toLowerCase(java.util.Locale.ROOT))+ \"%\",'!')"),
                like);
        assertEquals(like, renderIn(v3, "string(30) @search(%__%)"));
        String keeps = renderIn(v3, "string(30) @search(%_%)");
        assertTrue(keeps.contains("c.like(r.get(\"f\"),\"%\" +likeText(trim(f))+ \"%\",'!')"), keeps);
        String number = renderIn(v3, "long @search(like)");
        assertTrue(number.contains("c.like(r.get(\"f\"),\"%\" +likeText(trim(f))+ \"%\",'!')"), number);
        String eq = renderIn(v3, "string(30) @search(__=)");
        assertTrue(eq.contains("c.equal(c.lower(r.get(\"f\")),f.toLowerCase(java.util.Locale.ROOT))"), eq);
        String prefix = renderIn(v3, "string(30) @search(__%)");
        assertTrue(
                prefix.contains(
                        "c.like(c.lower(r.get(\"f\")),likeText(trim(f).toLowerCase(java.util.Locale.ROOT))+ \"%\",'!')"),
                prefix);
        String startsWith = renderIn(v3, "string(30) @search(_%)");
        assertTrue(startsWith.contains("c.like(r.get(\"f\"),likeText(trim(f))+ \"%\",'!')"), startsWith);
        String through = renderIn(v3, "string(30) @search(like) @ref(a.b)");
        assertTrue(through.contains("c.like(c.lower(r.get(\"a\").get(\"b\")),"), through);
    }

    /** Kotlin lowers with lowercase(): toLowerCase() is an error from Kotlin 2.1 on. */
    @Test
    public void ignoreCase_kotlin() {
        for (String op : new String[]{"like", "%__%", "__=", "%__", "__%"}) {
            String out = renderIn(SourceCode.TemplateSet.KOTLIN, "string(30) @search(" + op + ")");
            assertTrue(out.contains(".lowercase()"), op + ": " + out);
            assertTrue(!out.contains("toLowerCase"), op + ": " + out);
        }
        String like = renderIn(SourceCode.TemplateSet.KOTLIN, "string(30) @search(like)");
        assertTrue(like.contains("\"%\" +likeText(trim(f)!!.lowercase())+ \"%\",'!')"), like);
    }

    /** An operator nobody reads is an equality - said in the clean output, as the 2.x output always did it. */
    @Test
    public void anUnknownConditionIsSaid() {
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
        SourceCode.resetWarnings();
        renderIn(SourceCode.TemplateSet.V3, "string(30) @search(ilike)");
        assertEquals(1, io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN"));
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
        SourceCode.resetWarnings();
        renderIn(SourceCode.TemplateSet.V3, "string(30) @search(like)");
        renderIn(SourceCode.TemplateSet.V3, "string(30) @search(%_)");
        renderIn(SourceCode.TemplateSet.V3, "string(30) @search(__%)");
        renderIn(SourceCode.TemplateSet.V3, "date @search(isnull)");
        renderIn(SourceCode.TemplateSet.V3, "date @search(~)");
        renderIn(SourceCode.TemplateSet.V3, "string(30) @search");
        // The 2.x output says nothing new.
        renderIn(SourceCode.TemplateSet.COMPATIBLE, "string(30) @search(ilike)");
        assertEquals(0, io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN"));
        SourceCode.resetWarnings();
    }

    /** The comparison symbols, as a field line carries them through the DSL parser. */
    @Test
    public void comparisonSymbolsReachTheCriteria() {
        SourceCode.TemplateSet v3 = SourceCode.TemplateSet.V3;
        assertTrue(renderIn(v3, "int @search(>=)").contains("c.greaterThanOrEqualTo(r.get(\"f\"),f)"));
        assertTrue(renderIn(v3, "int @search(<=)").contains("c.lessThanOrEqualTo(r.get(\"f\"),f)"));
        assertTrue(renderIn(v3, "int @search(>)").contains("c.greaterThan(r.get(\"f\"),f)"));
        assertTrue(renderIn(v3, "int @search(<)").contains("c.lessThan(r.get(\"f\"),f)"));
        assertTrue(renderIn(v3, "int @search(!=)").contains("c.notEqual(r.get(\"f\"),f)"));
    }

    /**
     * The keywords say what the symbols say in the clean output, where they
     * were an equality with a warning; the 2.x output keeps its equality.
     */
    @Test
    public void comparisonKeywordsAreTheSymbols() {
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
        SourceCode.resetWarnings();
        String[][] pairs = {{"gt", ">"}, {"gte", ">="}, {"ge", ">="}, {"lt", "<"}, {"lte", "<="}, {"le", "<="},
                {"ne", "!="}, {"neq", "!="}, {"GTE", ">="}};
        for (SourceCode.TemplateSet set : new SourceCode.TemplateSet[]{SourceCode.TemplateSet.V3,
                SourceCode.TemplateSet.KOTLIN}) {
            for (String[] pair : pairs) {
                assertEquals(renderIn(set, "int @search(" + pair[1] + ")"),
                        renderIn(set, "int @search(" + pair[0] + ")"), set + " " + pair[0]);
            }
        }
        assertEquals(0, io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN"));
        String old = renderIn(SourceCode.TemplateSet.COMPATIBLE, "int @search(gte)");
        assertTrue(old.contains("c.equal(r.get(\"f\"),f)"), old);
        assertFalse(renderIn(SourceCode.TemplateSet.COMPATIBLE, "int @search(!=)").contains("notEqual"));
        SourceCode.resetWarnings();
    }

    /** A lone % searches by the end of the value, and the warning says so - not "by equality". */
    @Test
    public void aLonePercentIsSaidAsTheEndsWithItIs() throws Exception {
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
        SourceCode.resetWarnings();
        String out = renderIn(SourceCode.TemplateSet.V3, "string(30) @search(%)");
        assertTrue(out.contains("c.like(r.get(\"f\"),\"%\" +likeText(trim(f)),'!')"), out);
        assertEquals(1, io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN"));
        java.io.PrintStream saved = System.out;
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        System.setOut(new java.io.PrintStream(bytes, true, "UTF-8"));
        try {
            io.elasticore.base.util.ConsoleLog.printStoredLog("DSL_WARN", "");
        } finally {
            System.setOut(saved);
        }
        String said = new String(bytes.toByteArray(), "UTF-8");
        assertTrue(said.contains("@search(%) searches by the end of the value"), said);
        assertFalse(said.contains("by equality"), said);
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
        SourceCode.resetWarnings();
    }

    @Test
    public void inCondition_onPlainField() {
        String out = oneField("string(30) @search(in)");
        assertTrue(out.contains("sp = sp.and((r, q, c) -> r.get(\"f\").in(f));"), out);
    }

    /** A collection field with in() joins the association. */
    @Test
    public void inCondition_onCollectionJoinsAssociation() {
        EntitySpec e = new EntitySpec("Article")
                .addField(loader.parse("tags", "List<Tag> @search(in)"));

        String out = render(e);
        assertTrue(out.contains("sp = sp.and((root, query, criteriaBuilder) -> {"), out);
        assertTrue(out.contains("Join<Article, Tag> join = root.join(\"tags\");"), out);
        assertTrue(out.contains("return join.in(tags);"), out);
    }

    /** A list of values against one column of the entity - an enum - is that column's in(), not a join. */
    @Test
    public void inCondition_onAListOfValuesSearchesTheColumn() {
        EntitySpec e = new EntitySpec("PurchaseOrder")
                .addField(loader.parse("status", "List<OrderStatus> @search(in)"))
                .addAllField(loader.parse("orderId", "long @id"))
                .addAllField(loader.parse("status", "OrderStatus"));

        String out = render(e);
        assertTrue(out.contains("sp = sp.and((r, q, c) -> r.get(\"status\").in(status));"), out);
        assertFalse(out.contains("join"), out);
    }

    /** A collection the entity holds still joins when the entity's fields are known. */
    @Test
    public void inCondition_onTheEntitysCollectionStillJoins() {
        EntitySpec e = new EntitySpec("Article")
                .addField(loader.parse("tags", "List<Tag> @search(in)"))
                .addAllField(loader.parse("tags", "List<Tag> @OneToMany"));

        assertTrue(render(e).contains("Join<Article, Tag> join = root.join(\"tags\");"), render(e));
    }

    /** An entity without a field of that name - the DTO names another - leaves the join as it was. */
    @Test
    public void inCondition_withNoEntityFieldOfThatNameKeepsTheJoin() {
        EntitySpec e = new EntitySpec("Article")
                .addField(loader.parse("tags", "List<Tag> @search(in)"))
                .addAllField(loader.parse("articleId", "long @id"));

        assertTrue(render(e).contains("Join<Article, Tag> join = root.join(\"tags\");"), render(e));
    }

    /** A collection field with eq joins on a single item instead. */
    @Test
    public void eqCondition_onCollectionJoinsSingleItem() {
        EntitySpec e = new EntitySpec("Article")
                .addField(loader.parse("tags", "List<Tag> @search(eq)"));

        String out = render(e);
        assertTrue(out.contains("Tag tagsItem = searchDTO.getTagsItem();"), out);
        assertTrue(out.contains("sp = sp.and((root, query, criteriaBuilder) -> {"), out);
        assertTrue(out.contains("Join<Article, Tag> join = root.join(\"tags\");"), out);
        assertTrue(out.contains("return criteriaBuilder.equal(join, tagsItem);"), out);
    }

    /**
     * A list searched by eq through @ref(a.b) compares the item with b of the joined a. It was compared with
     * the joined entity itself, which compiled and found nothing (or failed) at run time.
     */
    @Test
    public void eqCondition_onAListThroughARef_comparesTheReferencedField() {
        String line = "List<String> @search(eq) @ref(lines.productName)";
        for (SourceCode.TemplateSet set :
                new SourceCode.TemplateSet[] {SourceCode.TemplateSet.COMPATIBLE, SourceCode.TemplateSet.V3}) {
            String out = renderIn(set, line);
            assertTrue(out.contains("String fItem = searchDTO.getFItem();"), set + ": " + out);
            if (set == SourceCode.TemplateSet.V3) {
                assertTrue(out.contains("Members.equal(r, q, c, \"lines.productName\", fItem)"), out);
                assertFalse(out.contains("root.join"), out);
                continue;
            }
            assertTrue(out.contains("Join<Order, String> join = root.join(\"lines\");"), set + ": " + out);
            assertTrue(
                    out.contains("return criteriaBuilder.equal(join.get(\"productName\"), fItem);"), set + ": " + out);
        }
        String kotlin = renderIn(SourceCode.TemplateSet.KOTLIN, line);
        assertTrue(kotlin.contains("root.join<Order, String>(\"lines\")"), kotlin);
        assertTrue(kotlin.contains("criteriaBuilder.equal(join.get<Any>(\"productName\"), fItem)"), kotlin);

        // @ref with one part names the collection: the item is compared with its element.
        String whole = renderIn(SourceCode.TemplateSet.V3, "List<String> @search(eq) @ref(tags)");
        assertTrue(whole.contains("Members.equal(r, q, c, \"tags\", fItem)"), whole);
        String in = renderIn(SourceCode.TemplateSet.V3, "List<String> @search(in)");
        assertTrue(in.contains("Members.in(r, q, c, \"f\", f)"), in);
    }

    /** in through @ref(a.b), and one value through it, read b of a without a join - unchanged. */
    @Test
    public void throughARef_inAndASingleValueKeepTheirPath() {
        for (SourceCode.TemplateSet set :
                new SourceCode.TemplateSet[] {SourceCode.TemplateSet.COMPATIBLE, SourceCode.TemplateSet.V3}) {
            String in = renderIn(set, "List<String> @search(in) @ref(lines.productName)");
            assertTrue(
                    in.contains("sp = sp.and((r,q,c) -> r.get(\"lines\").get(\"productName\").in(f));"),
                    set + ": " + in);
            assertFalse(in.contains("join"), set + ": " + in);
            String eq = renderIn(set, "string(30) @search(eq) @ref(customer.name)");
            assertTrue(eq.contains("c.equal(r.get(\"customer\").get(\"name\"),f)"), set + ": " + eq);
            assertFalse(eq.contains("join"), set + ": " + eq);
        }
    }

    /**
     * Kotlin is told both of Join's types: root.join&lt;Article, Tag&gt;("tags"). From.join has two, and with one -
     * root.join&lt;Tag&gt;("tags") - the mapper did not compile (None of the following functions can be called).
     */
    @Test
    public void collectionJoin_kotlinNamesBothTypes() {
        for (String condition : new String[] {"in", "eq"}) {
            // An enum: a list of another entity's rows has no property to search by (SearchDtoBaseRules.listOfRows).
            EntitySpec e = new EntitySpec("Article")
                    .addField(loader.parse("tags", "List<Tag> @search(" + condition + ")"))
                    .knownEnum("Tag", null, false);
            String out = new RuleEngine()
                    .templateSet(SourceCode.TemplateSet.KOTLIN)
                    .register(new MapperSpecRules())
                    .register(new io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperSpecShellRules())
                    .run(e, "mapper")
                    .renderBlock("spec");
            assertTrue(out.contains("root.join<Article, Tag>(\"tags\")"), condition + ": " + out);
            assertFalse(out.contains("root.join<Tag>("), condition + ": " + out);
        }
        // A collection of Integer is joined as Kotlin names it.
        EntitySpec ints = new EntitySpec("Article").addField(loader.parse("scores", "List<Integer> @search(in)"));
        String out = new RuleEngine()
                .templateSet(SourceCode.TemplateSet.KOTLIN)
                .register(new MapperSpecRules())
                .register(new io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperSpecShellRules())
                .run(ints, "mapper")
                .renderBlock("spec");
        assertTrue(out.contains("root.join<Article, Int>(\"scores\")"), out);
    }

    /**
     * A LocalDate range ends on its last day: before the day after, with one end or both. The 2.x-compatible output puts
     * that day into BETWEEN, as 2.x does, which answers it too.
     */
    @Test
    public void betweenOnLocalDate_endsOnTheLastDay() {
        String line = "date @search(between)";
        String clean = renderIn(SourceCode.TemplateSet.V3, line);
        assertTrue(clean.contains("java.time.LocalDate fTo_2 = fTo.plusDays(1);"), clean);
        assertFalse(clean.contains("c.between("), clean);
        assertTrue(
                clean.replaceAll("\\s+", " ")
                        .contains(
                                "sp = sp.and((r,q,c) -> c.greaterThanOrEqualTo(r.get(\"f\"),fFrom));"
                                        + " sp = sp.and((r,q,c) -> c.lessThan(r.get(\"f\"),fTo_2)); } else if(hasValue(fFrom)){"),
                clean);
        String kotlin = renderIn(SourceCode.TemplateSet.KOTLIN, line);
        assertFalse(kotlin.contains("c.between("), kotlin);
        assertTrue(kotlin.contains("c.lessThan(r.get<java.time.LocalDate>(\"f\"),fTo_2)"), kotlin);

        String compatible = render(new EntitySpec("Order").addField(loader.parse("f", line)));
        assertTrue(compatible.contains("c.between(r.get(\"f\"),fFrom,fTo_2)"), compatible);
        assertTrue(compatible.contains("c.lessThan(r.get(\"f\"),fTo_2)"), compatible);

        // A time given is the end itself, in both.
        String time = renderIn(SourceCode.TemplateSet.V3, "datetime @search(between)");
        assertTrue(time.contains("c.between(r.get(\"f\"),fFrom,fTo)"), time);
        assertFalse(time.contains("plusDays"), time);
    }

    /** A custom entity field name may follow the condition, comma separated. */
    @Test
    public void conditionWithCustomFieldName() {
        String out = oneField("string(30) @search(eq,otherField)");
        assertTrue(out.contains("String otherField = searchDTO.getOtherField();"), out);
        assertTrue(out.contains("c.equal(r.get(\"otherField\"),otherField)"), out);
    }

    // ---- emptiness: @search(isnull) ---------------------------------------

    /** The clean (3.0) output, the only one that knows the isnull keyword. */
    private String renderClean(EntitySpec e) {
        return new RuleEngine().templateSet(SourceCode.TemplateSet.V3)
                .register(new MapperSpecRules())
                .register(new io.elasticore.base.model.pub.rules.base.MapperSpecShellRules())
                .run(e, "mapper").renderBlock("spec");
    }

    /**
     * The three-state property the search DTO declares: absent adds nothing,
     * true asks for an empty column, false for a set one.
     */
    @Test
    public void isnullCondition() {
        EntitySpec e = new EntitySpec("Order").addField(loader.parse("f", "date @search(isnull)"));

        String out = renderClean(e);
        assertTrue(out.contains(
                "        Boolean fEmpty = searchDTO.getFEmpty();\n"
                + "        if(hasValue(fEmpty)){\n"
                + "            if(fEmpty){\n"
                + "                sp = sp.and((r,q,c) -> c.isNull(r.get(\"f\")));\n"
                + "            }else{\n"
                + "                sp = sp.and((r,q,c) -> c.isNotNull(r.get(\"f\")));\n"
                + "            }\n"
                + "        }\n"), out);
        assertTrue(!out.contains("c.equal"), out);
        assertTrue(!out.contains("searchDTO.getF()"), out);
    }

    /** Through a relation the check reads the related column. */
    @Test
    public void isnullCondition_throughRef() {
        EntitySpec e = new EntitySpec("Shipment").addField(loader.parse("orderShippedDate",
                "date @search(isnull) @ref(order.shippedDate)"));

        String out = renderClean(e);
        assertTrue(out.contains("Boolean orderShippedDateEmpty = searchDTO.getOrderShippedDateEmpty();"), out);
        assertTrue(out.contains(
                "sp = sp.and((r,q,c) -> c.isNull(r.get(\"order\").get(\"shippedDate\")));"), out);
        assertTrue(out.contains(
                "sp = sp.and((r,q,c) -> c.isNotNull(r.get(\"order\").get(\"shippedDate\")));"), out);
    }

    /** The alias names the property read, as the search DTO names it. */
    @Test
    public void isnullCondition_alias() {
        EntitySpec e = new EntitySpec("Loan").addField(loader.parse("returnedDate",
                "date @search(isnull,open)"));

        String out = renderClean(e);
        assertTrue(out.contains("Boolean openEmpty = searchDTO.getOpenEmpty();"), out);
        assertTrue(out.contains("c.isNull(r.get(\"open\"))"), out);
    }

    /**
     * Kotlin through the same seam: the guard does not smart-cast, so the
     * value is asserted, and the lambda names the interface it becomes.
     */
    @Test
    public void isnullCondition_kotlin() {
        EntitySpec e = new EntitySpec("Order").addField(loader.parse("f", "date @search(isnull)"));

        String out = new RuleEngine().templateSet(SourceCode.TemplateSet.KOTLIN)
                .register(new MapperSpecRules())
                .register(new io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperSpecShellRules())
                .run(e, "mapper").renderBlock("spec");
        assertTrue(out.contains(
                "        val fEmpty = searchDTO.fEmpty\n"
                + "        if(hasValue(fEmpty)){\n"
                + "            if(fEmpty!!){\n"
                + "                sp = sp.and(Specification<Order> { r,q,c -> c.isNull(r.get<java.time.LocalDate>(\"f\")) })\n"
                + "            }else{\n"
                + "                sp = sp.and(Specification<Order> { r,q,c -> c.isNotNull(r.get<java.time.LocalDate>(\"f\")) })\n"
                + "            }\n"
                + "        }\n"), out);
    }

    /**
     * The 2.x-compatible output does not know the keyword: it stays the
     * equality on the field's own type that 2.x writes for it.
     */
    @Test
    public void isnullCondition_compatibleOutputUnchanged() {
        String out = oneField("date @search(isnull)");
        assertTrue(out.contains("java.time.LocalDate f = searchDTO.getF();"), out);
        assertTrue(out.contains("sp = sp.and((r,q,c) -> c.equal(r.get(\"f\"),f));"), out);
        assertTrue(!out.contains("Empty"), out);
    }

    /**
     * Issue 483: a field an @extend child inherits with a @dtype - Party's role: Role @dtype(RoleDTO) - is
     * read by the child's toSpec with the model's type, and the child's search DTO now declares that type:
     * it declared RoleDTO, and the mapper did not compile.
     */
    @Test
    public void inheritedFieldWithADtoType_searchDtoDeclaresWhatToSpecReads() {
        EntitySpec e = new EntitySpec("Customer")
                .parent("Party")
                .addField(loader.parse("role", "Role @dtype(RoleDTO) @search(eq)", "Party"));

        String spec = render(e);
        String search = new RuleEngine()
                .templateSet(SourceCode.TemplateSet.V3)
                .register(new io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules())
                .run(e, "srchdto")
                .renderFieldBlock(1);
        assertTrue(spec.contains("Role role = searchDTO.getRole();"), spec);
        assertTrue(search.contains("private Role role;"), search);
    }

    /**
     * The entity's own status: OrderStatus @dtype(String) is read by toSpec with the model's type too, and the search
     * DTO declares that type, as 2.x writes it: it declared String, and the mapper did not compile
     * (String cannot be converted to OrderStatus).
     */
    @Test
    public void ownFieldWithADtoType_searchDtoDeclaresWhatToSpecReads() {
        EntitySpec e =
                new EntitySpec("Order").addField(loader.parse("status", "OrderStatus @dtype(String) @search(eq)"));

        String spec = renderClean(e);
        String search = new RuleEngine()
                .templateSet(SourceCode.TemplateSet.V3)
                .register(new io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules())
                .run(e, "srchdto")
                .renderFieldBlock(1);
        assertTrue(spec.contains("OrderStatus status = searchDTO.getStatus();"), spec);
        assertTrue(search.contains("private OrderStatus status;"), search);
    }

    /**
     * A bare @search on a field an @extend child inherits - Company's status: CompanyStatus @dtype(String) @search -
     * is handed by the child's toSpec to setSpec(sp, name, String), so the child's search DTO keeps the String it
     * declares, as for a field of the entity's own: with the model's type (issue 483) the mapper did not compile
     * (CompanyStatus cannot be converted to String). The search DTO of an @expose child and the one an entity @dto
     * declares with @searchable(Agent) alike (issue 475); kind, which toSpec compares, keeps the model's type.
     */
    @Test
    public void inheritedAutoCondition_searchDtoDeclaresWhatSetSpecTakes(@TempDir Path tmp) throws Exception {
        Object[] saved = saveContext();
        try {
            ECoreModel model = load(
                    tmp,
                    String.join(
                            "\n",
                            "entity:",
                            "  Company:",
                            "    meta: entity @expose",
                            "    fields:",
                            "      companyId: string(15) @id",
                            "      status: CompanyStatus @dtype(String) @search",
                            "      kind: CompanyStatus @dtype(String) @search(eq)",
                            "  Supplier:",
                            "    meta: entity @expose @extend(Company)",
                            "    fields:",
                            "      grade: string(10)",
                            "  Agent:",
                            "    meta: entity @dto @extend(Company)",
                            "    fields:",
                            "      agentNm: string(30)",
                            "enumeration:",
                            "  CompanyStatus:",
                            "    meta: enum",
                            "    fields:",
                            "      code: string(1) @code",
                            "    enum:",
                            "      ACTIVE: A",
                            "      CLOSED: C",
                            ""));
            for (String name : new String[] {"SupplierSrchDTO", "AgentSrchDTO"}) {
                io.elasticore.base.model.dto.DataTransfer dto =
                        model.getDataTransferModels().findByName(name);
                assertNotNull(dto, name);
                String search = new RuleEngine()
                        .templateSet(SourceCode.TemplateSet.V3)
                        .register(new io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules())
                        .run(SpecFactory.fromDto(dto, model, "crm"), "srchdto")
                        .renderFieldBlock(1);
                String spec = renderClean(SpecFactory.fromDto(dto, model, "crm"));
                assertTrue(spec.contains("sp=setSpec(sp, \"status\", searchDTO.getStatus());"), name + ": " + spec);
                assertTrue(search.contains("private String status;"), name + ": " + search);
                assertTrue(spec.contains("CompanyStatus kind = searchDTO.getKind();"), name + ": " + spec);
                assertTrue(search.contains("private CompanyStatus kind;"), name + ": " + search);
            }
        } finally {
            restoreContext(saved);
        }
    }

    /** Fields without a search annotation take no part. */
    @Test
    public void fieldWithoutSearchAnnotation_isSkipped() {
        EntitySpec e = new EntitySpec("Order")
                .addField(loader.parse("hidden", "string(30)"))
                .addField(loader.parse("shown", "string(30) @search(eq)"));

        String out = render(e);
        assertTrue(out.contains("shown"), out);
        assertTrue(!out.contains("hidden"), out);
    }

    // ---- the entity a search DTO searches ----------------------------------

    /**
     * entity @dto declares its search DTO with the positional @searchable(BusinessInfo), and the search DTO is
     * searched by that entity, as 2.x reads it (AbstractDataModel): toSpec(BusinessInfoSrchDTO) answers a
     * Specification<BusinessInfo>, in the 2.x-compatible output the 2.x generator's text, and in the 3.0 output
     * too (issue 475). Read as @searchable(entity=...) only, the spec was named after the search DTO and the
     * runner wrote no toSpec for it.
     */
    @Test
    public void aPositionalSearchableNamesTheEntitySearched(@TempDir Path tmp) throws Exception {
        Object[] saved = saveContext();
        try {
            ECoreModel model = load(
                    tmp,
                    String.join(
                            "\n",
                            "entity:",
                            "  BusinessInfo:",
                            "    meta: entity @embeddable @dto",
                            "    fields:",
                            "      bizNo: string(13)",
                            "      bizNm: string(100)",
                            ""));
            io.elasticore.base.model.dto.DataTransfer dto =
                    model.getDataTransferModels().findByName("BusinessInfoSrchDTO");
            assertNotNull(dto);
            assertEquals("BusinessInfo", dto.getMetaInfo().getMetaAnnotationValue("searchable"));

            EntitySpec spec = SpecFactory.fromDto(dto, model, "crm");
            assertEquals("BusinessInfo", spec.getName());
            String compatible = render(spec);
            assertEquals(
                    String.join(
                            "\n",
                            "    public static Specification<BusinessInfo> toSpec(BusinessInfoSrchDTO searchDTO){",
                            "        Specification<BusinessInfo> b = (r, q, c) -> c.conjunction();",
                            "        return toSpec(searchDTO, b);",
                            "    }",
                            "    ",
                            "    ",
                            "    public static Specification<BusinessInfo> toSpec(BusinessInfoSrchDTO searchDTO,"
                                    + " Specification<BusinessInfo> sp){",
                            "        sp=setSpec(sp, \"bizNo\", searchDTO.getBizNo());",
                            "        sp=setSpec(sp, \"bizNm\", searchDTO.getBizNm());",
                            "        return sp;",
                            "    }",
                            ""),
                    compatible);

            String v3 = new RuleEngine()
                    .templateSet(SourceCode.TemplateSet.V3)
                    .register(new MapperSpecRules())
                    .register(new io.elasticore.base.model.pub.rules.base.MapperSpecShellRules())
                    .run(SpecFactory.fromDto(dto, model, "crm"), "mapper")
                    .renderBlock("spec");
            assertTrue(
                    v3.contains("public static Specification<BusinessInfo> toSpec(BusinessInfoSrchDTO searchDTO,"
                            + " Specification<BusinessInfo> sp){"),
                    v3);
        } finally {
            restoreContext(saved);
        }
    }

    private static ECoreModel load(Path tmp, String entities) throws Exception {
        Path dir = tmp.resolve("blueprint/crm");
        Files.createDirectories(dir.resolve("model"));
        Files.write(
                dir.resolve("env.yml"),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: crm",
                                "    framework: springboot",
                                "    mode: jpa",
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    entity: io.acme.crm.entity",
                                "    dto: io.acme.crm.dto",
                                "    repository: io.acme.crm.repository",
                                "    service: io.acme.crm.service",
                                "    control: io.acme.crm.controller",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("model/entity.yml"), entities.getBytes(StandardCharsets.UTF_8));
        BlueprintLoader loader = BlueprintLoader.load(tmp.resolve("blueprint").toString());
        assertEquals(1, loader.allModels().size());
        return loader.allModels().get(0);
    }

    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    /** The model context is static; a load leaves its domains there for the tests after it. */
    private static Object[] saveContext() throws Exception {
        Object[] saved = new Object[CONTEXT.length];
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f = BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            Object value = f.get(null);
            saved[i] = value instanceof Map ? new java.util.HashMap<Object, Object>((Map<?, ?>) value) : value;
        }
        return saved;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restoreContext(Object[] saved) throws Exception {
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f = BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            if (saved[i] instanceof Map) {
                Map map = (Map) f.get(null);
                map.clear();
                map.putAll((Map) saved[i]);
            } else {
                f.set(null, saved[i]);
            }
        }
    }

    // ---- helpers -------------------------------------------------------

    private File golden() {
        String[] candidates = {"../" + GOLDEN, "elasticore-project/" + GOLDEN};
        for (String c : candidates) {
            File f = new File(c);
            if (f.isFile()) return f;
        }
        throw new IllegalStateException("ContentMapper.java not found from "
                + new File(".").getAbsolutePath());
    }

    private List<String> readLines(File f) throws IOException {
        List<String> lines = new ArrayList<String>();
        BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = r.readLine()) != null) lines.add(line);
        } finally {
            r.close();
        }
        return lines;
    }
}
