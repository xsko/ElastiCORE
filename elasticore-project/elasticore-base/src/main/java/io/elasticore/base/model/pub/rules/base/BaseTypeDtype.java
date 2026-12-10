package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;

/**
 * A @dtype that names another base type than the field's own: qty: int @dtype(Long), code: string(20)
 * {@literal @}dtype(Integer), amount: long @dtype(String). The DTO declared the @dtype while the mapper copied the
 * value as it is - setVal(from.getQty(), to::setQty, isSkipNull) - so no such field compiled, in Java or Kotlin, over
 * JPA, MyBatis or MongoDB.
 *
 * The 3.0 code honours a @dtype the model's type converts to and back without loss, whatever value the model holds
 * (LOSSLESS): the DTO declares it, and the mapper converts both ways. Any other one is not used - the DTO keeps the
 * model's type, and the DSL warning says so once. A search DTO searches by the model's type either way (see
 * SearchDtoBaseRules). The 2.x-compatible output, and a TypeScript client of such a server, are left as they were.
 */
public final class BaseTypeDtype {

    private BaseTypeDtype() {}

    /** The base types by every name a @dtype gives them: int, Integer and java.lang.Integer are Integer. */
    private static final java.util.Map<String, String> NAMES = names();

    private static java.util.Map<String, String> names() {
        java.util.Map<String, String> m = new java.util.HashMap<String, String>();
        String[][] boxed = {
            {"int", "Integer"}, {"long", "Long"}, {"short", "Short"}, {"byte", "Byte"},
            {"float", "Float"}, {"double", "Double"}, {"boolean", "Boolean"}, {"char", "Character"}
        };
        for (String[] pair : boxed) {
            m.put(pair[0], pair[1]);
            m.put(pair[1], pair[1]);
            m.put("java.lang." + pair[1], pair[1]);
        }
        m.put("String", "String");
        m.put("java.lang.String", "String");
        for (String t : new String[] {"BigDecimal", "BigInteger"}) {
            m.put(t, t);
            m.put("java.math." + t, t);
        }
        for (String t : new String[] {"LocalDate", "LocalDateTime", "LocalTime", "Instant"}) {
            m.put(t, t);
            m.put("java.time." + t, t);
        }
        return m;
    }

    /**
     * The @dtype each model type converts to and back without loss, for every value the model type holds: an int
     * is a Long, a Double (53 bits hold 32), a BigDecimal, a BigInteger or its text; a long is a BigDecimal, a
     * BigInteger or its text (not a Double: 53 bits do not hold 64); a float is a Double or its text; a double its
     * text (not a BigDecimal: NaN and the infinities are none); a BigInteger a BigDecimal or its text; a BigDecimal
     * its text, scale included. Nothing else - text is not always a number, a long not always an int.
     */
    private static final java.util.Map<String, java.util.Set<String>> LOSSLESS = lossless();

    private static java.util.Map<String, java.util.Set<String>> lossless() {
        java.util.Map<String, java.util.Set<String>> m = new java.util.HashMap<String, java.util.Set<String>>();
        m.put("Integer", set("Long", "Double", "BigDecimal", "BigInteger", "String"));
        m.put("Long", set("BigDecimal", "BigInteger", "String"));
        m.put("Float", set("Double", "String"));
        m.put("Double", set("String"));
        m.put("BigInteger", set("BigDecimal", "String"));
        m.put("BigDecimal", set("String"));
        return m;
    }

    private static java.util.Set<String> set(String... types) {
        return new java.util.HashSet<String>(java.util.Arrays.asList(types));
    }

    /** The base type a name stands for (Integer for int), or null when it names none. */
    static String baseType(String name) {
        return name == null ? null : NAMES.get(name.trim());
    }

    /** The field's own base type and its @dtype's, or null when the @dtype is none, the same type or no base type. */
    private static String[] pair(FieldSpec f) {
        if (f == null || !f.isBaseType() || f.isList()) return null;
        String dtype = baseType(f.dtoTypeName());
        String model = baseType(f.typeName());
        if (dtype == null || model == null || dtype.equals(model)) return null;
        return new String[] {model, dtype};
    }

    /**
     * The type the DTO declares for a @dtype of another base type: a java.math or java.time type in full, as the
     * model's own BigDecimal is - a Kotlin file imports neither, and did not resolve price: BigDecimal?. The Java
     * file imports it and declares the simple name, as before.
     */
    public static String declaredType(FieldSpec f) {
        String written = f.dtoTypeName().trim();
        if (written.indexOf('.') >= 0) return written;
        String base = baseType(written);
        if ("BigDecimal".equals(base) || "BigInteger".equals(base)) return "java.math." + base;
        if (NAMES.containsKey("java.time." + base)) return "java.time." + base;
        return written;
    }

    /** Whether the field's @dtype names a base type other than its own: qty: int @dtype(Long). */
    public static boolean namesAnotherBaseType(FieldSpec f) {
        return pair(f) != null;
    }

    /** Whether the model's type converts to the field's @dtype and back without loss (LOSSLESS). */
    public static boolean honoured(FieldSpec f) {
        String[] p = pair(f);
        return p != null && LOSSLESS.containsKey(p[0]) && LOSSLESS.get(p[0]).contains(p[1]);
    }

    /**
     * Whether the code being written reads a @dtype this way: the 3.0 code, and a TypeScript client of a 3.0
     * server. The 2.x-compatible output is 2.x's, and so is the server a TypeScript client of it describes.
     */
    public static boolean applies(SourceCode c) {
        if (c.compatible()) return false;
        return c.syntax() != Syntax.TYPESCRIPT
                || !io.elasticore.base.model.pub.rules.verify.SpecFactory.compatibleServer();
    }

    /**
     * Whether the DTO keeps the model's type for the field: its @dtype names another base type, one the model's
     * type does not convert to and back without loss, and the mapper copies the field between the entity and the
     * DTO - a DTO field no entity holds was never copied, and keeps the type it declared. Says so once.
     */
    public static boolean keepsTheModelType(EntitySpec e, FieldSpec f, SourceCode c) {
        if (!applies(c) || !namesAnotherBaseType(f) || honoured(f) || !copiedByTheMapper(e, f)) return false;
        String[] p = pair(f);
        String owner = f.declaringName() != null ? f.declaringName() : e.getName();
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s.%s @dtype(%s) is not used: a %s does not convert to %s and back without loss - the DTO"
                        + " keeps %s",
                e.domainName(), owner, f.name(), f.dtoTypeName().trim(), p[0], p[1], p[0]));
        return true;
    }

    /** Whether the mapper copies the field: the entity holds a field of its name, and no @ref path reads it. */
    private static boolean copiedByTheMapper(EntitySpec e, FieldSpec f) {
        if (!e.knowsEntityFields()) return false;
        if (f.dslValue("ref") != null && !MapperBaseRules.refIgnoredForOwnColumn(e, f, false)) return false;
        for (FieldSpec own : e.allFields()) {
            if (own.name().equals(f.name())) return true;
        }
        return false;
    }

    /**
     * The expression over e that converts the value of an honoured @dtype on its way into the DTO (toDto) or back
     * to the entity, or null when the field needs none. The way back is exact or fails: a Long the entity's int
     * cannot hold, or text that is no number, throws rather than saving another value.
     */
    public static String conversion(SourceCode c, FieldSpec dtoField, boolean toDto) {
        if (!applies(c) || !honoured(dtoField)) return null;
        String[] p = pair(dtoField);
        boolean kotlin = c.syntax() == Syntax.KOTLIN;
        return toDto ? toDto(p[0], p[1], kotlin) : toModel(p[1], p[0], kotlin);
    }

    /** model -> @dtype, every pair LOSSLESS lists. */
    private static String toDto(String model, String dtype, boolean kotlin) {
        if ("String".equals(dtype)) return "e.toString()";
        if ("BigDecimal".equals(dtype) && "BigInteger".equals(model)) {
            return kotlin ? "java.math.BigDecimal(e)" : "new java.math.BigDecimal(e)";
        }
        if ("BigDecimal".equals(dtype) || "BigInteger".equals(dtype)) {
            return String.format("java.math.%s.valueOf(%s)", dtype, kotlin ? "e.toLong()" : "e.longValue()");
        }
        // Long and Double: an int or a float widened.
        return kotlin
                ? String.format("e.to%s()", dtype)
                : String.format("e.%sValue()", dtype.toLowerCase(java.util.Locale.ROOT));
    }

    /** The way back of every pair LOSSLESS lists: the @dtype's type -> the model's. */
    private static String toModel(String dtype, String model, boolean kotlin) {
        if ("String".equals(dtype)) {
            if ("BigDecimal".equals(model) || "BigInteger".equals(model)) {
                return String.format(kotlin ? "java.math.%s(e)" : "new java.math.%s(e)", model);
            }
            return kotlin
                    ? String.format("e.to%s()", "Integer".equals(model) ? "Int" : model)
                    : String.format("%s.valueOf(e)", model);
        }
        if ("BigDecimal".equals(dtype) && "BigInteger".equals(model)) return "e.toBigIntegerExact()";
        if ("BigDecimal".equals(dtype) || "BigInteger".equals(dtype)) {
            return "Integer".equals(model) ? "e.intValueExact()" : "e.longValueExact()";
        }
        if ("Long".equals(dtype)) return "Math.toIntExact(e)";
        // A Double: back to the float it was, or to the int it was if it is a whole one in range.
        if ("Float".equals(model)) return kotlin ? "e.toFloat()" : "e.floatValue()";
        return "java.math.BigDecimal.valueOf(e).intValueExact()";
    }
}
