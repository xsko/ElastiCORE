package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The search DTO, whose properties come from the @search conditions of the
 * entity. Expected text is taken from the committed shop ProductSrchDTO.
 */
public class SearchDtoTest {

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
        return new RuleEngine().register(new SearchDtoBaseRules())
                .run(e, "srchdto").renderFieldBlock(1);
    }

    private EntitySpec srch(String name) {
        return new EntitySpec(name).meta("searchable", "entity=" + name + ", pageSize=20");
    }

    /** A search DTO of an exposed entity, which derives a condition per type. */
    private EntitySpec exposed(String name) {
        return srch(name).meta("expose", "20");
    }

    // ---- one property per condition ---------------------------------------

    /** ProductSrchDTO.name, from "name: string(200)! @search(like)". */
    @Test
    public void likeCondition_documentsPatternMatching() {
        EntitySpec e = srch("Product").addField(loader.parse("name", "string(200)! @search(like)"));

        String out = render(e);
        assertTrue(out.contains("@Schema(description = \"Field matches pattern. field:name\"  )"), out);
        assertTrue(out.contains("private String name;"), out);
    }

    /** The clean output's like ignores case, and its search DTO says so; %_% still matches the pattern. */
    @Test
    public void likeCondition_cleanOutputIgnoresCase() {
        String out = renderClean(srch("Product").addField(loader.parse("name", "string(200)! @search(like)")));
        assertTrue(out.contains("@Schema(description = \"Field matches value (case-insensitive) with identical content"
                + " between start and end. field:name\"  )"), out);
        String keeps = renderClean(srch("Product").addField(loader.parse("name", "string(200)! @search(%_%)")));
        assertTrue(!keeps.contains("case-insensitive"), keeps);
    }

    /** ProductSrchDTO.sku, from "sku: string(50)! @search(eq)". */
    @Test
    public void equalityCondition_documentsExactMatching() {
        EntitySpec e = srch("Product").addField(loader.parse("sku", "string(50)! @search(eq)"));

        assertTrue(render(e).contains("@Schema(description = \"Field equals value. field:sku\"  )"),
                render(e));
    }

    /** ProductSrchDTO.stockQuantity, from "@search(>=)". */
    @Test
    public void comparisonCondition_documentsItsDirection() {
        EntitySpec e = srch("Product")
                .addField(loader.parse("stockQuantity", "int @default(0) @search(>=)"));

        String out = render(e);
        assertTrue(out.contains(
                "@Schema(description = \"Field is greater than or equal to value. field:stockQuantity\"  )"), out);
        assertTrue(out.contains("private Integer stockQuantity;"), out);
    }

    /**
     * A search property is never required, even when the entity's field is:
     * an absent value means "any".
     */
    @Test
    public void requiredField_producesAnOptionalProperty() {
        EntitySpec e = srch("Product").addField(loader.parse("name", "string(200)! @search(like)"));

        assertFalse(render(e).contains("requiredMode"), render(e));
    }

    // ---- ranges -----------------------------------------------------------

    /**
     * ProductSrchDTO.price, from "@search(between)", is a pair:
     *   @Schema(description = "Field is between two values (inclusive). field:price"  )
     *   private java.math.BigDecimal priceFrom;
     *
     *   private java.math.BigDecimal priceTo;
     */
    @Test
    public void betweenCondition_producesBothEnds() {
        EntitySpec e = srch("Product")
                .addField(loader.parse("price", "bigdecimal(12.2)! @min(0) @search(between)"));

        String out = render(e);
        assertTrue(out.contains(
                "@Schema(description = \"Field is between two values (inclusive). field:price\"  )"), out);
        assertTrue(out.contains("private java.math.BigDecimal priceFrom;"), out);
        assertTrue(out.contains("private java.math.BigDecimal priceTo;"), out);
    }

    /** A temporal range carries the format annotations on both ends. */
    @Test
    public void temporalRange_formatsBothEnds() {
        EntitySpec e = srch("Product")
                .addField(loader.parse("launchDate", "date @search(between)"));

        String out = render(e);
        assertTrue(out.contains("private java.time.LocalDate launchDateFrom;"), out);
        assertTrue(out.contains("private java.time.LocalDate launchDateTo;"), out);

        int patterns = out.split("DateTimeFormat\\(pattern = \"yyyy-MM-dd\"\\)", -1).length - 1;
        assertTrue(patterns == 2, "both ends should be formatted, found " + patterns + "\n" + out);
    }

    // ---- lists -------------------------------------------------------------

    /** An equality on a list searches for one element of it. */
    @Test
    public void equalityOnAList_searchesForOneElement() {
        EntitySpec e = srch("Order")
                .addField(loader.parse("statuses", "List<String> @search(eq)"));

        assertTrue(render(e).contains("private String statusesItem;"), render(e));
    }

    // ---- the type of a property ----------------------------------------------

    /**
     * A field a search DTO declares itself with a @dtype is searched by that DTO in the 3.0 output (issue 483).
     * 2.x declares every search property with the model's type (SearchDtoSrcFilePublisher), and so does the
     * 2.x-compatible output (issue 475).
     */
    @Test
    public void dtoType_compatibleOutputKeepsTheModelType() {
        EntitySpec e =
                srch("Supplier").addField(loader.parse("bizInfo", "BusinessInfo @dtype(BusinessInfoDTO) @search(eq)"));
        e.fields().get(0).declaredInDto(true);

        String compatible = render(e);
        assertTrue(compatible.contains("private BusinessInfo bizInfo;"), compatible);
        assertFalse(compatible.contains("BusinessInfoDTO"), compatible);
        String clean = renderClean(e);
        assertTrue(clean.contains("private BusinessInfoDTO bizInfo;"), clean);
    }

    // ---- aliases -----------------------------------------------------------

    /** A second value in the condition names the property the caller sends. */
    @Test
    public void conditionAlias_namesTheProperty() {
        EntitySpec e = srch("Order")
                .addField(loader.parse("customerFirstName", "string @search(like,customerName)"));

        assertTrue(render(e).contains("private String customerName;"), render(e));
    }

    // ---- the @searchable default ------------------------------------------

    /**
     * An @expose search DTO derives a condition per type: text by pattern,
     * temporal by range, everything else by equality.
     */
    @Test
    public void exposedDto_derivesAConditionPerType() {
        EntitySpec e = exposed("Product")
                .addField(loader.parse("uuid", "string(36)"))
                .addField(loader.parse("lastRestocked", "datetime"))
                .addField(loader.parse("weight", "float"));

        String out = render(e);
        assertTrue(out.contains("private String uuid;"), out);
        assertTrue(out.contains("private java.time.LocalDateTime lastRestockedFrom;"), out);
        assertTrue(out.contains("private java.time.LocalDateTime lastRestockedTo;"), out);
        assertTrue(out.contains("private Float weight;"), out);
    }

    /**
     * ProductSrchDTO.createdBy shows the wording a derived text condition
     * carries: it decides between like and equal from the value it is given.
     */
    @Test
    public void derivedTextCondition_documentsItsOwnChoice() {
        EntitySpec e = exposed("Product").addField(loader.parse("createdBy", "string(50)"));

        assertTrue(render(e).contains(
                "@Schema(description = \"Use 'like' if value has %, else 'equal' field:createdBy\"  )"),
                render(e));
    }

    // ---- emptiness: @search(isnull) ----------------------------------------

    /** The clean (3.0) output, the only one that knows the isnull keyword. */
    private String renderClean(EntitySpec e) {
        return new RuleEngine().templateSet(SourceCode.TemplateSet.V3)
                .register(new SearchDtoBaseRules())
                .run(e, "srchdto").renderFieldBlock(1);
    }

    /**
     * An emptiness check is a yes or no, not a value of the field's type:
     * absent searches by nothing, true finds the empty rows, false the set
     * ones. No date format and no example - there is no date to send.
     */
    @Test
    public void isnullCondition_producesTriStateBoolean() {
        EntitySpec e = srch("Loan").addField(loader.parse("returnedDate",
                "date @search(isnull) -- returned on, empty until returned"));

        String out = renderClean(e);
        assertTrue(out.contains(
                "@Schema(description = \"returned on, empty until returned Field is empty (true) or set (false). field:returnedDate\"  )\n"
                + "private Boolean returnedDateEmpty;\n"), out);
        assertFalse(out.contains("returnedDateFrom"), out);
        assertFalse(out.contains("returnedDateTo"), out);
        assertFalse(out.contains("LocalDate"), out);
        assertFalse(out.contains("DateTimeFormat"), out);
        assertFalse(out.contains("JsonFormat"), out);
        assertFalse(out.contains("example"), out);
    }

    /** The alias names the property, as it does for every other condition. */
    @Test
    public void isnullCondition_aliasNamesTheProperty() {
        EntitySpec e = srch("Loan").addField(loader.parse("returnedDate", "date @search(isnull,open)"));

        String out = renderClean(e);
        assertTrue(out.contains("private Boolean openEmpty;"), out);
        assertTrue(out.contains("field:returnedDate"), out);
        assertFalse(out.contains("returnedDateEmpty"), out);
    }

    /**
     * The 2.x-compatible output does not know the keyword and keeps reading
     * it as an equality on the field's own type, word for word as before.
     */
    @Test
    public void isnullCondition_compatibleOutputUnchanged() {
        EntitySpec e = srch("Loan").addField(loader.parse("returnedDate", "date @search(isnull)"));

        String out = render(e);
        assertTrue(out.contains(
                "@Schema(description = \"Use 'like' if value has %, else 'equal' field:returnedDate\"  , example=\"yyyy-MM-dd\")\n"
                + "@org.springframework.format.annotation.DateTimeFormat(pattern = \"yyyy-MM-dd\")\n"
                + "@com.fasterxml.jackson.annotation.JsonFormat(pattern = \"yyyy-MM-dd\")\n"
                + "private java.time.LocalDate returnedDate;\n"), out);
        assertFalse(out.contains("Empty"), out);
    }

    /**
     * The keyword changes nothing about what an @expose DTO derives: a date
     * without @search is still a range, and only the field that asks for the
     * emptiness check gets one.
     */
    @Test
    public void exposedDto_dateStillDerivesBetween() {
        EntitySpec e = exposed("Loan")
                .addField(loader.parse("loanDate", "date"))
                .addField(loader.parse("returnedDate", "date @search(isnull)"));

        String out = renderClean(e);
        assertTrue(out.contains(
                "@Schema(description = \"Field is between two values (inclusive). field:loanDate\"  , example=\"yyyy-MM-dd\")"), out);
        assertTrue(out.contains("LocalDate loanDateFrom;"), out);
        assertTrue(out.contains("LocalDate loanDateTo;"), out);
        assertTrue(out.contains(
                "@Schema(description = \"Field is empty (true) or set (false). field:returnedDate\"  )\n"
                + "private Boolean returnedDateEmpty;\n"), out);
        assertFalse(out.contains("returnedDateFrom"), out);
    }

    // ---- a field inherited through @extend (issue 483) ---------------------

    /** CustomerSrchDTO: Customer @extend(Party), whose role and homeAddr name their DTOs. */
    private EntitySpec childSearch() {
        return exposed("Customer")
                .parent("Party")
                .addField(loader.parse("grade", "string(10)", "Customer"))
                .addField(loader.parse("role", "Role @dtype(RoleDTO)", "Party"))
                .addField(loader.parse("homeAddr", "Address @Embedded @dtype(AddressDTO)", "Party"));
    }

    /**
     * A field the child inherits keeps the model's type, as 2.x writes it and as the mapper's toSpec reads
     * it: the parent's own search DTO searches the relation by its flattened key, which the child's never got.
     */
    @Test
    public void inheritedFieldWithADtoType_keepsTheModelType() {
        String out = renderClean(childSearch());
        assertTrue(
                out.contains("@Schema(description = \"Field equals value. field:role\"  )\nprivate Role role;\n"), out);
        assertTrue(out.contains("private Address homeAddr;"), out);
        assertFalse(out.contains("RoleDTO"), out);
        assertFalse(out.contains("AddressDTO"), out);
    }

    /** The same for a @rollup(entity=Payment) entity without @extend: Payment's fields are its own (issue 478). */
    @Test
    public void fieldOfTheRollupTarget_keepsTheModelType() {
        EntitySpec e = exposed("CardPayment")
                .rollupParent("Payment")
                .addField(loader.parse("payer", "Member @dtype(MemberDTO) @search(eq)", "Payment"));
        String out = renderClean(e);
        assertTrue(out.contains("private Member payer;"), out);
        assertFalse(out.contains("MemberDTO"), out);
    }

    /** A field the search DTO declares itself still takes its @dtype. */
    @Test
    public void declaredFieldWithADtoType_takesTheDtoType() {
        EntitySpec declared = childSearch();
        declared.fields().get(1).declaredInDto(true);
        assertTrue(renderClean(declared).contains("private RoleDTO role;"), renderClean(declared));
    }

    // ---- a field of the entity's own with a @dtype, read by toSpec -------------

    /**
     * OrderSrchDTO of status: OrderStatus @dtype(String): the mapper's toSpec reads every property it compares
     * with the model's type (OrderStatus status = searchDTO.getStatus();), so the search DTO declares that type,
     * as 2.x writes it - with the @dtype it declared String and the mapper did not compile. An explicit
     * condition, one @expose derives, a range, an embedded value the same.
     */
    @Test
    public void ownFieldWithADtoType_keepsTheModelTypeToSpecReads() {
        EntitySpec e = exposed("Order")
                .addField(loader.parse("status", "OrderStatus @dtype(String) @search(eq)"))
                .addField(loader.parse("state", "OrderStatus @dtype(String)"))
                .addField(loader.parse("kinds", "OrderStatus @dtype(String) @search(in)"))
                .addField(loader.parse("amount", "long @dtype(String) @search(between)"))
                .addField(loader.parse("homeAddr", "Address @Embedded @dtype(AddressDTO)"));
        // The search DTO an entity gets holds the entity's non-base fields as its own items.
        e.meta("autogen", null);
        e.fields().get(0).declaredInDto(true);

        String out = renderClean(e);
        assertTrue(
                out.contains("@Schema(description = \"Field equals value. field:status\"  )\n"
                        + "private OrderStatus status;\n"),
                out);
        assertTrue(out.contains("private OrderStatus state;"), out);
        assertTrue(out.contains("private OrderStatus kinds;"), out);
        assertTrue(out.contains("private Long amountFrom;"), out);
        assertTrue(out.contains("private Long amountTo;"), out);
        assertTrue(out.contains("private Address homeAddr;"), out);
        assertFalse(out.contains("String status"), out);
        assertFalse(out.contains("AddressDTO"), out);
    }

    /**
     * A bare @search is "auto": toSpec hands the value to setSpec(sp, name, String), which takes a String only,
     * so the property keeps its @dtype(String) - the model's type would not compile there.
     */
    @Test
    public void ownFieldWithADtoType_autoConditionKeepsTheDtoType() {
        EntitySpec e = srch("Order").addField(loader.parse("status", "OrderStatus @dtype(String) @search"));
        assertTrue(renderClean(e).contains("private String status;"), renderClean(e));
    }

    /**
     * Over MyBatis and MongoDB no toSpec is written: the search reads the property as it is declared, and
     * status: OrderStatus @dtype(String) compiled and searched by the stored text - it keeps its @dtype. So does
     * the TypeScript client, which describes the JSON with its own types.
     */
    @Test
    public void ownFieldWithADtoType_mybatisMongoAndTypeScriptKeepTheDtoType() {
        for (String mode : new String[] {"mybatis", "mongo"}) {
            EntitySpec e = exposed("Order")
                    .config("mode", mode)
                    .addField(loader.parse("status", "OrderStatus @dtype(String) @search(eq)"));
            assertTrue(renderClean(e).contains("private String status;"), mode + ": " + renderClean(e));
        }
        String ts = new RuleEngine()
                .templateSet(SourceCode.TemplateSet.TYPESCRIPT)
                .register(new SearchDtoBaseRules())
                .run(
                        exposed("Order").addField(loader.parse("status", "OrderStatus @dtype(String) @search(eq)")),
                        "srchdto")
                .renderFieldBlock(1);
        assertFalse(ts.contains("OrderStatus"), ts);
    }

    /**
     * A @dtype toSpec already took keeps the type the search DTO declared: the primitive of the model's wrapper
     * (Integer qty = searchDTO.getQty() boxes an int), which compiled before.
     */
    @Test
    public void ownFieldWithADtoTypeToSpecTakes_keepsIt() {
        EntitySpec e = exposed("Order").addField(loader.parse("qty", "int @dtype(int) @search(eq)"));
        String out = renderClean(e);
        assertTrue(out.contains("private int qty;"), out);
        assertFalse(out.contains("Integer qty"), out);
    }

    /**
     * Each property the Java toSpec compares with the model's type takes it - an item of a list, the words of a
     * search box - and each it does not compare keeps its @dtype: an emptiness check, a plain property of the search
     * DTO an entity gets, and a field the search DTO has no property for. The model's type written in full is the
     * model's own.
     */
    @Test
    public void ownFieldWithADtoType_eachKindOfProperty() {
        EntitySpec e = exposed("Order")
                .knownEnum("OrderStatus", null, false)
                .addField(loader.parse("states", "List<OrderStatus> @dtype(List<String>) @search(eq)"))
                .addField(loader.parse("keyword", "string(50) @dtype(Text) @search(words: note, memo)"))
                .addField(loader.parse("closed", "OrderStatus @dtype(String) @search(isnull)"))
                .addField(loader.parse("count", "int @dtype(java.lang.Integer) @search(eq)"));
        String out = renderClean(e);
        assertTrue(out.contains("private OrderStatus statesItem;"), out);
        assertTrue(out.contains("private String keyword;"), out);
        assertTrue(out.contains("private Boolean closedEmpty;"), out);
        assertTrue(out.contains("Integer count;"), out);

        // The search DTO an entity gets, not exposed: a field it declares without a condition is a plain property.
        EntitySpec plain = srch("Order")
                .addField(loader.parse("status", "OrderStatus @dtype(String)"))
                .addField(loader.parse("kind", "OrderStatus @dtype(String)"));
        plain.meta("autogen", null);
        plain.fields().get(0).declaredInDto(true);
        String plainOut = renderClean(plain);
        assertTrue(plainOut.contains("private String status;"), plainOut);
        assertFalse(plainOut.contains("kind"), plainOut);
    }

    /**
     * Kotlin keeps the @dtype: its toSpec reads the property into an untyped local that equal and in take whatever
     * its type, so it compiled and searched, and its requests keep their types.
     */
    @Test
    public void ownFieldWithADtoType_kotlinKeepsTheDtoType() {
        String kt = new RuleEngine()
                .templateSet(SourceCode.TemplateSet.KOTLIN)
                .register(new SearchDtoBaseRules())
                .run(
                        exposed("Order").addField(loader.parse("status", "OrderStatus @dtype(String) @search(eq)")),
                        "srchdto")
                .renderFieldBlock(1);
        assertTrue(kt.contains("status: String?"), kt);
        assertFalse(kt.contains("OrderStatus"), kt);
    }

    /** The TypeScript client keeps the value's DTO: it has no interface of its own for an embedded value. */
    @Test
    public void inheritedFieldWithADtoType_typeScriptKeepsTheDtoType() {
        String out = new RuleEngine()
                .templateSet(SourceCode.TemplateSet.TYPESCRIPT)
                .register(new SearchDtoBaseRules())
                .run(childSearch(), "srchdto")
                .renderFieldBlock(1);
        assertTrue(out.contains("AddressDTO"), out);
    }

    /** Without @expose only the annotated fields become properties. */
    @Test
    public void plainDto_keepsOnlyTheAnnotatedFields() {
        EntitySpec e = new EntitySpec("Product")
                .addField(loader.parse("name", "string(200) @search(like)"))
                .addField(loader.parse("uuid", "string(36)"));

        String out = render(e);
        assertTrue(out.contains("private String name;"), out);
        assertFalse(out.contains("uuid"), out);
    }
}
