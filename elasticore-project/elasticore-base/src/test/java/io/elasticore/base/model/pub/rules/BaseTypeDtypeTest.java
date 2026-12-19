package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import io.elasticore.base.model.pub.rules.base.DtoBaseRules;
import io.elasticore.base.model.pub.rules.base.MapperBaseRules;
import io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules;
import io.elasticore.base.util.ConsoleLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A @dtype that names another base type than the field's own (BaseTypeDtype): qty: int @dtype(Long). The DTO
 * declared the @dtype and the mapper copied the value as it was, so no such field compiled. The 3.0 code honours a
 * @dtype the model's type converts to and back without loss and converts both ways; it keeps the model's type for any
 * other, and says so once; a search DTO searches by the model's type. The 2.x-compatible output stays as it was.
 */
public class BaseTypeDtypeTest {

    private static class TestLoader extends AbstractModelLoader {
        Field parse(String name, String fieldLine) {
            return super.parseFieldLine(name, fieldLine, null);
        }
    }

    private final TestLoader loader = new TestLoader();

    @BeforeEach
    @AfterEach
    public void forgetWarnings() {
        ConsoleLog.clearKey("DSL_WARN");
        SourceCode.resetWarnings();
    }

    /** An entity's DTO: each field is the entity's and the DTO's, as SpecFactory.fromDto builds it. */
    private EntitySpec item(String... nameAndLine) {
        EntitySpec e = new EntitySpec("Item").domain("shop", "Shop");
        for (int i = 0; i < nameAndLine.length; i += 2) {
            Field f = loader.parse(nameAndLine[i], nameAndLine[i + 1]);
            e.addField(f).addDtoField(f).addAllField(f);
        }
        return e;
    }

    private static String dto(SourceCode.TemplateSet set, EntitySpec e) {
        return new RuleEngine()
                .templateSet(set)
                .register(new DtoBaseRules())
                .run(e, "dto")
                .renderFieldBlock(1);
    }

    private static SourceCode mapper(SourceCode.TemplateSet set, EntitySpec e) {
        return new RuleEngine().templateSet(set).register(new MapperBaseRules()).run(e, "mapper");
    }

    private static String search(SourceCode.TemplateSet set, EntitySpec e) {
        return new RuleEngine()
                .templateSet(set)
                .register(new SearchDtoBaseRules())
                .run(e, "srchdto")
                .renderFieldBlock(1);
    }

    private static java.util.List<String> warnings() {
        return ConsoleLog.storedLogs("DSL_WARN");
    }

    // ---- the DTO's type ---------------------------------------------------------

    /**
     * A @dtype the model's type converts to and back without loss is the DTO's type; any other is not used - the
     * DTO keeps the model's type, and the warning says so once per field, however many files ask.
     */
    @Test
    public void theDtoDeclaresAnHonouredDtypeAndKeepsTheModelTypeForAnyOther() {
        EntitySpec e = item(
                "qty", "int @dtype(Long)",
                "amount", "long @dtype(String)",
                "ratio", "float @dtype(Double)",
                "total", "long @dtype(java.math.BigDecimal)",
                "code", "string(20) @dtype(Integer)",
                "narrow", "long @dtype(Integer)",
                "price", "double @dtype(BigDecimal)",
                "flag", "boolean @dtype(String)");
        String out = dto(SourceCode.TemplateSet.V3, e);
        assertTrue(out.contains("private Long qty;"), out);
        assertTrue(out.contains("private String amount;"), out);
        assertTrue(out.contains("private Double ratio;"), out);
        assertTrue(out.contains("private BigDecimal total;"), out);
        assertTrue(out.contains("private String code;"), out);
        assertTrue(out.contains("private Long narrow;"), out);
        assertTrue(out.contains("private Double price;"), out);
        assertTrue(out.contains("private Boolean flag;"), out);

        dto(SourceCode.TemplateSet.V3, e);
        java.util.List<String> said = warnings();
        assertEquals(4, said.size(), said.toString());
        assertTrue(
                said.contains("[shop] Item.code @dtype(Integer) is not used: a String does not convert to Integer"
                        + " and back without loss - the DTO keeps String"),
                said.toString());
        assertTrue(
                said.toString().contains("Item.narrow @dtype(Integer) is not used: a Long does not convert"),
                said.toString());
        assertTrue(said.toString().contains("Item.price @dtype(BigDecimal) is not used: a Double"), said.toString());
        assertTrue(said.toString().contains("Item.flag @dtype(String) is not used: a Boolean"), said.toString());
    }

    /** Kotlin declares the same types as Java: one API, whichever the language. */
    @Test
    public void kotlinDeclaresTheSameTypes() {
        EntitySpec e = item(
                "qty",
                "int @dtype(Long)",
                "code",
                "string(20) @dtype(Integer)",
                "price",
                "int @dtype(BigDecimal)",
                "big",
                "long @dtype(BigInteger)");
        String out = dto(SourceCode.TemplateSet.KOTLIN, e);
        assertTrue(out.contains("var qty: Long?"), out);
        assertTrue(out.contains("var code: String?"), out);
        // In full, as the model's own BigDecimal: a Kotlin file imports neither.
        assertTrue(out.contains("var price: java.math.BigDecimal?"), out);
        assertTrue(out.contains("var big: java.math.BigInteger?"), out);
        assertTrue(dto(SourceCode.TemplateSet.V3, e).contains("private BigDecimal price;"));
    }

    /**
     * A @dtype naming the model's own type, or no base type, is as it was; so is a DTO field no entity holds,
     * which the mapper never copied - it keeps the type it declared, without a word.
     */
    @Test
    public void whatIsNoOtherBaseTypeOrIsNotCopiedStaysAsItWas() {
        EntitySpec e = item("count", "int @dtype(int)", "big", "long @dtype(java.lang.Long)");
        e.addField(loader.parse("extra", "string(20) @dtype(Integer)"));
        e.addField(loader.parse("status", "string(20) @dtype(OrderStatus)"));
        e.addField(loader.parse("day", "string(10) @dtype(LocalDate)"));
        // Read through a relation (the mapper writes the path, not a copy), though the entity has a column of its name.
        Field viaRef = loader.parse("catName", "string(20) @ref(category.name) @dtype(Integer)");
        e.addField(viaRef).addAllField(viaRef).addAllField(loader.parse("category", "Category @ManyToOne"));
        String out = dto(SourceCode.TemplateSet.V3, e);
        assertTrue(out.contains("private LocalDate day;"), out);
        assertTrue(out.contains("private Integer catName;"), out);
        assertTrue(out.contains("private int count;"), out);
        assertTrue(out.contains("private Long big;"), out);
        assertTrue(out.contains("private Integer extra;"), out);
        assertTrue(out.contains("private OrderStatus status;"), out);
        assertTrue(warnings().isEmpty(), warnings().toString());
    }

    /**
     * Neither the 2.x-compatible output nor a TypeScript client of such a server changes, and neither says anything:
     * a 2.x build is not stopped by a new warning.
     */
    @Test
    public void theCompatibleOutputIsAsItWas() {
        EntitySpec e = item("qty", "int @dtype(Long)", "code", "string(20) @dtype(Integer)");
        String out = dto(SourceCode.TemplateSet.COMPATIBLE, e);
        assertTrue(out.contains("private Integer code;"), out);
        String fwd = mapper(SourceCode.TemplateSet.COMPATIBLE, e).renderBlock(MapperBaseRules.FWD_BODY);
        assertTrue(fwd.contains("setVal(from.getQty(), to::setQty, isSkipNull);"), fwd);
        assertTrue(warnings().isEmpty(), warnings().toString());

        io.elasticore.base.model.pub.rules.verify.SpecFactory.compatibleServer(true);
        try {
            String ts = typeScript(item("code", "string(20) @dtype(Integer)"));
            assertTrue(ts.contains("code?: number;"), ts);
            assertTrue(warnings().isEmpty(), warnings().toString());
        } finally {
            io.elasticore.base.model.pub.rules.verify.SpecFactory.compatibleServer(false);
        }
        // The client of a 3.0 server describes what that server sends.
        String ts = typeScript(item("code", "string(20) @dtype(Integer)"));
        assertTrue(ts.contains("code?: string;"), ts);
    }

    private static String typeScript(EntitySpec e) {
        return RuleCatalog.standard()
                .engineFor("ts-model")
                .templateSet(SourceCode.TemplateSet.TYPESCRIPT)
                .run(e.pkg("dto", "io.acme.shop.dto"), "dto")
                .render();
    }

    // ---- the mapper -------------------------------------------------------------

    /** An honoured @dtype converts on the way into the DTO and back; a kept model type copies as it is. */
    @Test
    public void theMapperConvertsBothWays() {
        EntitySpec e =
                item("qty", "int @dtype(Long)", "amount", "long @dtype(String)", "code", "string(20) @dtype(Integer)");
        SourceCode c = mapper(SourceCode.TemplateSet.V3, e);
        String fwd = c.renderBlock(MapperBaseRules.FWD_BODY);
        assertTrue(fwd.contains("setVal(from.getQty(), to::setQty, isSkipNull, e->e.longValue());"), fwd);
        assertTrue(fwd.contains("setVal(from.getAmount(), to::setAmount, isSkipNull, e->e.toString());"), fwd);
        assertTrue(fwd.contains("setVal(from.getCode(), to::setCode, isSkipNull);"), fwd);
        for (String block : new String[] {MapperBaseRules.REV_BODY, MapperBaseRules.REV_BODY_EM}) {
            String rev = c.renderBlock(block);
            assertTrue(rev.contains("setVal(from.getQty(), to::setQty, isSkipNull, e->Math.toIntExact(e));"), rev);
            assertTrue(rev.contains("setVal(from.getAmount(), to::setAmount, isSkipNull, e->Long.valueOf(e));"), rev);
            assertTrue(rev.contains("setVal(from.getCode(), to::setCode, isSkipNull);"), rev);
        }

        String kt = mapper(SourceCode.TemplateSet.KOTLIN, e).renderBlock(MapperBaseRules.FWD_BODY)
                + mapper(SourceCode.TemplateSet.KOTLIN, e).renderBlock(MapperBaseRules.REV_BODY);
        assertTrue(kt.contains("isSkipNull, { e -> e.toLong() })"), kt);
        assertTrue(kt.contains("isSkipNull, { e -> Math.toIntExact(e) })"), kt);
        assertTrue(kt.contains("isSkipNull, { e -> e.toLong() })"), kt);
    }

    /** The Kotlin mapper's conversion of each pair, both ways: the Kotlin round trip compiled and ran them. */
    @Test
    public void kotlinConvertsEveryPair() {
        String[][] pairs = {
            {"a", "int @dtype(Long)", "e.toLong()", "Math.toIntExact(e)"},
            {"b", "int @dtype(Double)", "e.toDouble()", "java.math.BigDecimal.valueOf(e).intValueExact()"},
            {"c", "int @dtype(BigDecimal)", "java.math.BigDecimal.valueOf(e.toLong())", "e.intValueExact()"},
            {"d", "long @dtype(BigInteger)", "java.math.BigInteger.valueOf(e.toLong())", "e.longValueExact()"},
            {"f", "int @dtype(String)", "e.toString()", "e.toInt()"},
            {"g", "long @dtype(String)", "e.toString()", "e.toLong()"},
            {"h", "float @dtype(Double)", "e.toDouble()", "e.toFloat()"},
            {"i", "float @dtype(String)", "e.toString()", "e.toFloat()"},
            {"j", "double @dtype(String)", "e.toString()", "e.toDouble()"},
            {"k", "BigInteger @dtype(BigDecimal)", "java.math.BigDecimal(e)", "e.toBigIntegerExact()"},
            {"l", "decimal @dtype(String)", "e.toString()", "java.math.BigDecimal(e)"},
            {"m", "BigInteger @dtype(String)", "e.toString()", "java.math.BigInteger(e)"}
        };
        String[] flat = new String[pairs.length * 2];
        for (int i = 0; i < pairs.length; i++) {
            flat[i * 2] = pairs[i][0];
            flat[i * 2 + 1] = pairs[i][1];
        }
        SourceCode c = mapper(SourceCode.TemplateSet.KOTLIN, item(flat));
        String fwd = c.renderBlock(MapperBaseRules.FWD_BODY);
        String rev = c.renderBlock(MapperBaseRules.REV_BODY);
        for (String[] p : pairs) {
            assertTrue(
                    fwd.contains(String.format(
                            "setVal(from.%s, { v -> to.%s = v }, isSkipNull, { e -> %s })", p[0], p[0], p[2])),
                    p[1] + "\n" + fwd);
            assertTrue(
                    rev.contains(String.format(
                            "setVal(from.%s, { v -> to.%s = v }, isSkipNull, { e -> %s })", p[0], p[0], p[3])),
                    p[1] + "\n" + rev);
        }
    }

    /**
     * The way back reads the DTO's @dtype: a DTO that gives the entity's stock: int its own @dtype(Long) converts
     * there too, though the entity's field says nothing of it.
     */
    @Test
    public void theWayBackReadsTheDtosDtype() {
        EntitySpec e = new EntitySpec("Item").domain("shop", "Shop");
        Field own = loader.parse("stock", "int");
        Field declared = loader.parse("stock", "int @dtype(Long)");
        e.addField(declared).addDtoField(declared).addAllField(own);
        SourceCode c = mapper(SourceCode.TemplateSet.V3, e);
        assertTrue(
                c.renderBlock(MapperBaseRules.REV_BODY)
                        .contains("setVal(from.getStock(), to::setStock, isSkipNull, e->Math.toIntExact(e));"),
                c.renderBlock(MapperBaseRules.REV_BODY));
        assertTrue(
                c.renderBlock(MapperBaseRules.FWD_BODY)
                        .contains("setVal(from.getStock(), to::setStock, isSkipNull, e->e.longValue());"),
                c.renderBlock(MapperBaseRules.FWD_BODY));
    }

    /** @forceupdate assigns straight through, null staying null, converted on the way. */
    @Test
    public void aForcedUpdateConvertsTooAndKeepsNull() {
        EntitySpec e = item("qty", "int @dtype(Long) @forceupdate");
        String rev = mapper(SourceCode.TemplateSet.V3, e).renderBlock(MapperBaseRules.REV_BODY);
        assertTrue(
                rev.contains("to.setQty(java.util.Optional.ofNullable(from.getQty()).map(e->Math.toIntExact(e))"
                        + ".orElse(null));"),
                rev);
        String kt = mapper(SourceCode.TemplateSet.KOTLIN, e).renderBlock(MapperBaseRules.REV_BODY);
        assertTrue(kt.contains("to.qty = from.qty?.let({ e -> Math.toIntExact(e) })"), kt);
    }

    /**
     * Each pair the 3.0 code honours, the mapper's two conversions compiled and run: every value the model's type
     * holds - its ends, zero, a fraction, NaN, a scale - comes back the same, as a value of the @dtype's type on
     * the way. A value the model's type cannot hold is refused, not saved as another.
     */
    @Test
    public void everyHonouredPairComesBackTheSame() throws Exception {
        String[][] pairs = {
            {"i2l", "int @dtype(Long)"},
            {"i2d", "int @dtype(Double)"},
            {"i2bd", "int @dtype(BigDecimal)"},
            {"i2bi", "int @dtype(BigInteger)"},
            {"i2s", "int @dtype(String)"},
            {"l2bd", "long @dtype(BigDecimal)"},
            {"l2bi", "long @dtype(BigInteger)"},
            {"l2s", "long @dtype(String)"},
            {"f2d", "float @dtype(Double)"},
            {"f2s", "float @dtype(String)"},
            {"d2s", "double @dtype(String)"},
            {"bi2bd", "BigInteger @dtype(BigDecimal)"},
            {"bi2s", "BigInteger @dtype(String)"},
            {"bd2s", "decimal @dtype(String)"}
        };
        String[] flat = new String[pairs.length * 2];
        for (int i = 0; i < pairs.length; i++) {
            flat[i * 2] = pairs[i][0];
            flat[i * 2 + 1] = pairs[i][1];
        }
        SourceCode c = mapper(SourceCode.TemplateSet.V3, item(flat));
        java.util.Map<String, String> to = lambdas(c.renderBlock(MapperBaseRules.FWD_BODY));
        java.util.Map<String, String> back = lambdas(c.renderBlock(MapperBaseRules.REV_BODY));
        assertEquals(pairs.length, to.size(), to.toString());
        assertEquals(pairs.length, back.size(), back.toString());

        StringBuilder src = new StringBuilder("import java.util.function.Function;\npublic class Conv {\n");
        String[][] types = {
            {"i2l", "Integer", "Long"},
            {"i2d", "Integer", "Double"},
            {"i2bd", "Integer", "java.math.BigDecimal"},
            {"i2bi", "Integer", "java.math.BigInteger"},
            {"i2s", "Integer", "String"},
            {"l2bd", "Long", "java.math.BigDecimal"},
            {"l2bi", "Long", "java.math.BigInteger"},
            {"l2s", "Long", "String"},
            {"f2d", "Float", "Double"},
            {"f2s", "Float", "String"},
            {"d2s", "Double", "String"},
            {"bi2bd", "java.math.BigInteger", "java.math.BigDecimal"},
            {"bi2s", "java.math.BigInteger", "String"},
            {"bd2s", "java.math.BigDecimal", "String"}
        };
        for (String[] t : types) {
            src.append(String.format(
                    "  public static Function<%s, %s> to_%s() { return %s; }%n", t[1], t[2], t[0], to.get(t[0])));
            src.append(String.format(
                    "  public static Function<%s, %s> back_%s() { return %s; }%n", t[2], t[1], t[0], back.get(t[0])));
        }
        src.append("}\n");
        Class<?> conv = compile("Conv", src.toString());

        Object[][] values = {
            {"i2l", Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE},
            {"i2d", Integer.MIN_VALUE, -1, 0, Integer.MAX_VALUE},
            {"i2bd", Integer.MIN_VALUE, 0, Integer.MAX_VALUE},
            {"i2bi", Integer.MIN_VALUE, 0, Integer.MAX_VALUE},
            {"i2s", Integer.MIN_VALUE, -7, 0, Integer.MAX_VALUE},
            {"l2bd", Long.MIN_VALUE, 0L, Long.MAX_VALUE},
            {"l2bi", Long.MIN_VALUE, 0L, Long.MAX_VALUE},
            {"l2s", Long.MIN_VALUE, 0L, Long.MAX_VALUE},
            {"f2d", Float.MIN_VALUE, -0.0f, 0.1f, Float.MAX_VALUE, Float.NaN, Float.NEGATIVE_INFINITY},
            {"f2s", Float.MIN_VALUE, -0.0f, 0.1f, Float.MAX_VALUE, Float.NaN, Float.POSITIVE_INFINITY},
            {"d2s", Double.MIN_VALUE, -0.0, 0.1, Double.MAX_VALUE, Double.NaN, Double.NEGATIVE_INFINITY},
            {"bi2bd", BigInteger.ONE.shiftLeft(100).negate(), BigInteger.ZERO, BigInteger.TEN.pow(40)},
            {"bi2s", BigInteger.ONE.shiftLeft(100).negate(), BigInteger.ZERO},
            {"bd2s", new BigDecimal("1.2300"), new BigDecimal("-1E+5"), new BigDecimal("0.000")}
        };
        for (Object[] row : values) {
            Function<Object, Object> there = function(conv, "to_" + row[0]);
            Function<Object, Object> home = function(conv, "back_" + row[0]);
            for (int i = 1; i < row.length; i++) {
                Object dto = there.apply(row[i]);
                assertEquals(row[i], home.apply(dto), row[0] + " " + row[i] + " -> " + dto);
            }
        }

        // What the entity's type cannot hold is refused.
        assertThrows(ArithmeticException.class, () -> function(conv, "back_i2l").apply(1L << 40));
        assertThrows(ArithmeticException.class, () -> function(conv, "back_i2d").apply(1.5));
        assertThrows(
                ArithmeticException.class, () -> function(conv, "back_i2bd").apply(new BigDecimal("1.5")));
        assertThrows(
                ArithmeticException.class, () -> function(conv, "back_l2bi").apply(BigInteger.TEN.pow(30)));
        assertThrows(
                ArithmeticException.class, () -> function(conv, "back_bi2bd").apply(new BigDecimal("0.5")));
        assertThrows(
                NumberFormatException.class, () -> function(conv, "back_i2s").apply("12a"));
        assertThrows(
                NumberFormatException.class, () -> function(conv, "back_bd2s").apply("one"));
    }

    /** name -> the lambda each setVal line converts with. */
    private static java.util.Map<String, String> lambdas(String block) {
        java.util.Map<String, String> out = new java.util.HashMap<String, String>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                        "setVal\\(from\\.get(\\w+)\\(\\), to::set\\w+, isSkipNull, (e->.*)\\);")
                .matcher(block);
        while (m.find()) {
            String name = m.group(1);
            out.put(Character.toLowerCase(name.charAt(0)) + name.substring(1), m.group(2));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Function<Object, Object> function(Class<?> conv, String name) throws Exception {
        return (Function<Object, Object>) conv.getMethod(name).invoke(null);
    }

    private static Class<?> compile(String name, String source) throws Exception {
        javax.tools.JavaCompiler javac = javax.tools.ToolProvider.getSystemJavaCompiler();
        assertNotNull(javac, "the tests run on a JDK");
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("dtype-conv");
        java.nio.file.Path file = dir.resolve(name + ".java");
        java.nio.file.Files.write(file, source.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        int rc = javac.run(null, null, err, "-d", dir.toString(), file.toString());
        assertEquals(0, rc, new String(err.toByteArray(), java.nio.charset.StandardCharsets.UTF_8) + "\n" + source);
        java.net.URLClassLoader loader = new java.net.URLClassLoader(
                new java.net.URL[] {dir.toUri().toURL()}, BaseTypeDtypeTest.class.getClassLoader());
        return loader.loadClass(name);
    }

    // ---- the search DTO ---------------------------------------------------------

    /**
     * MyBatis and MongoDB search by the model's type, so text stays text (their search trims it) and both ends of a
     * range are one type; honoured in the DTO or not, in Java and Kotlin alike.
     */
    @Test
    public void mybatisAndMongoSearchByTheModelType() {
        for (String mode : new String[] {"mybatis", "mongo"}) {
            EntitySpec e = item(
                            "qty", "int @dtype(Long) @search(between)",
                            "code", "string(20) @dtype(Integer) @search(eq)",
                            "amount", "long @dtype(String) @search(eq)",
                            "plainQty", "int @dtype(Long)")
                    .meta("searchable", "entity=Item")
                    .meta("expose", "20")
                    .config("mode", mode);
            String out = search(SourceCode.TemplateSet.V3, e);
            assertTrue(out.contains("private Integer qtyFrom;"), mode + out);
            assertTrue(out.contains("private Integer qtyTo;"), mode + out);
            assertTrue(out.contains("private String code;"), mode + out);
            assertTrue(out.contains("private Long amount;"), mode + out);
            assertTrue(out.contains("private Integer plainQty;"), mode + out);
            String kt = search(SourceCode.TemplateSet.KOTLIN, e);
            assertTrue(kt.contains("var qtyFrom: Int?"), mode + kt);
            assertTrue(kt.contains("var code: String?"), mode + kt);
        }
    }

    /**
     * Over JPA too, but a bare @search whose @dtype is String keeps it: toSpec hands the value to setSpec(sp, name,
     * String). The 2.x-compatible output declares the model's type, as 2.x does (issue 475).
     */
    @Test
    public void jpaSearchesByTheModelTypeButABareSearchKeepsItsText() {
        EntitySpec e = item(
                        "code", "string(20) @dtype(Integer) @search",
                        "amount", "long @dtype(String) @search",
                        "qty", "int @dtype(Long) @search(between)")
                .meta("searchable", "entity=Item");
        String out = search(SourceCode.TemplateSet.V3, e);
        assertTrue(out.contains("private String code;"), out);
        assertTrue(out.contains("private String amount;"), out);
        assertTrue(out.contains("private Integer qtyFrom;"), out);
        String kt = search(SourceCode.TemplateSet.KOTLIN, e);
        assertTrue(kt.contains("var code: String?"), kt);
        assertTrue(kt.contains("var qtyTo: Int?"), kt);
        assertFalse(kt.contains("Long"), kt);

        String old = search(SourceCode.TemplateSet.COMPATIBLE, e.config("mode", "mybatis"));
        assertTrue(old.contains("private String code;"), old);
    }
}
