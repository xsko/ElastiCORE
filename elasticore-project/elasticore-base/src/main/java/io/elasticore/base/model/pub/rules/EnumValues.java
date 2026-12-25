package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.pub.rules.base.RuleText;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A constant's values as each language and the JSON write them. The DSL line has a value as text
 * ({@code SLOW: 100, slow}); a column of the enumeration is a text, a number of some type, a boolean or anything else
 * the constructor takes, and each is written another way. The Java, Kotlin and TypeScript rules, the schema catalog and
 * the contract tests ask here, so that a code of one type is the same value in all of them.
 */
public final class EnumValues {

    private EnumValues() {}

    private static final Set<String> NUMBERS = new HashSet<String>(
            Arrays.asList("Integer", "Long", "Short", "Byte", "Double", "Float", "BigDecimal", "BigInteger"));

    /** The boxed type of a column: Integer for int, BigDecimal for java.math.BigDecimal. */
    public static String boxed(FieldSpec f) {
        String t = RuleText.simpleName(f.typeName());
        if ("int".equals(t)) return "Integer";
        if ("char".equals(t)) return "Character";
        boolean primitive = "long".equals(t)
                || "short".equals(t)
                || "byte".equals(t)
                || "double".equals(t)
                || "float".equals(t)
                || "boolean".equals(t);
        return primitive ? Character.toUpperCase(t.charAt(0)) + t.substring(1) : t;
    }

    public static boolean number(FieldSpec f) {
        return f != null && NUMBERS.contains(boxed(f));
    }

    public static boolean bool(FieldSpec f) {
        return f != null && "Boolean".equals(boxed(f));
    }

    /**
     * A value as an argument of the enumeration's constructor. What is no plain number - {@code Integer.MAX_VALUE},
     * null, a call - is Java or Kotlin already, and stays as the line has it.
     */
    public static String literal(FieldSpec f, String value, boolean kotlin) {
        if (f.isStringType()) return value.indexOf('"') == 0 ? value : RuleText.quote(value);
        if (!number(f) && !bool(f)) return value;
        String v = EnumSpec.unquoted(value).trim();
        if (bool(f)) return v;
        if (FieldFacts.javaNumber(v) == null) return value;
        // Kotlin has no octal numbers, and refuses 010; Java reads it as eight, and so does the JSON.
        if (kotlin && v.matches("[+-]?0[0-9_]+")) v = FieldFacts.javaNumber(v).toPlainString();
        boolean whole = v.matches("[+-]?[0-9][0-9_]*");
        // 010 is eight, as in Java: read as FieldFacts reads it, so the JSON and the constant are one value.
        boolean plain = !v.matches("[+-]?0[0-9_]+") && v.matches("[+-]?[0-9_]*\\.?[0-9_]*([eE][+-]?[0-9]+)?");
        switch (boxed(f)) {
            case "Long":
                return whole || v.toLowerCase(java.util.Locale.ROOT).matches("[+-]?0[xb][0-9a-f_]+") ? v + "L" : v;
            case "Short":
            case "Byte":
                return kotlin
                        ? v
                        : "(" + boxed(f).toLowerCase(java.util.Locale.ROOT) + ") "
                                + (v.startsWith("-") ? "(" + v + ")" : v);
            case "Double":
                return whole ? v + ".0" : v;
            case "Float":
                return plain ? v + "f" : v;
            case "BigDecimal":
            case "BigInteger":
                return (kotlin ? "" : "new ") + "java.math." + boxed(f) + "(\""
                        + (plain ? v.replace("_", "") : FieldFacts.javaNumber(v).toPlainString()) + "\")";
            default:
                return v;
        }
    }

    /**
     * What the JSON has for a constant: a number for a number, true or false, else a text - the value of the field
     * {@code @json} names, or the constant's name.
     */
    public static Object wire(EnumSpec e, EnumSpec.Constant c) {
        String text = FieldFacts.enumWireValue(e, c);
        FieldSpec f = e.field(e.jsonFieldName());
        if (number(f)) {
            BigDecimal number = FieldFacts.javaNumber(text);
            if (number != null) return number;
        }
        if (bool(f) && ("true".equals(text) || "false".equals(text))) return Boolean.valueOf(text);
        return text;
    }

    /** The Java expression that reads a text as the column's type; null for a type no text is read as here. */
    public static String parsed(FieldSpec f, String text) {
        if (f.isStringType()) return text;
        if (bool(f)) return "Boolean.valueOf(" + text + ".trim())";
        if (!number(f)) return null;
        boolean big = boxed(f).startsWith("Big");
        return big ? "new java.math." + boxed(f) + "(" + text + ".trim())" : boxed(f) + ".valueOf(" + text + ".trim())";
    }

    /** A number or a boolean of the JSON as an expression of Java and Kotlin: past the int range a long. */
    public static String bare(String value) {
        BigDecimal n = FieldFacts.javaNumber(value);
        if (n == null) return value;
        String plain = n.toPlainString();
        boolean big = n.scale() <= 0 && n.abs().compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0;
        return big ? plain + "L" : plain;
    }

    /** The whole numbers' range, in bits beside the sign. */
    private static int bits(String boxed) {
        if ("Integer".equals(boxed)) return 31;
        if ("Long".equals(boxed)) return 63;
        if ("Short".equals(boxed)) return 15;
        return "Byte".equals(boxed) ? 7 : -1;
    }

    /**
     * What the enumeration's lines say that no code can be written for, one sentence each: a value that is none of its
     * column's type, and a code of a type that is neither a text nor a number nor a boolean. Java written out -
     * {@code Long.MAX_VALUE}, null - is not looked into.
     */
    public static List<String> problems(String domain, EnumSpec e) {
        List<String> out = new ArrayList<String>();
        for (FieldSpec f : e.fields()) {
            boolean code = f.name().equals(e.dbFieldName()) || f.name().equals(e.jsonFieldName());
            if (code && !f.isStringType() && !number(f) && !bool(f)) {
                out.add(String.format(
                        "[%s] enum %s: '%s' is %s, which is no code - @db and @json take a text, a number or a boolean",
                        domain, e.getName(), f.name(), RuleText.simpleName(f.typeName())));
            }
        }
        for (EnumSpec.Constant c : e.constants()) {
            for (int i = 0; i < c.values().size() && i < e.fields().size(); i++) {
                String why = problem(e.fields().get(i), c.values().get(i), c.name());
                if (why == null) continue;
                out.add(String.format(
                        "[%s] enum %s.%s: field '%s' %s",
                        domain, e.getName(), c.name(), e.fields().get(i).name(), why));
            }
        }
        return out;
    }

    private static String problem(FieldSpec f, String value, String constant) {
        if (value == null || !(number(f) || bool(f))) return null;
        String v = EnumSpec.unquoted(value).trim();
        if ("null".equals(v) || v.indexOf('(') >= 0) return null;
        String type = Character.toLowerCase(boxed(f).charAt(0)) + boxed(f).substring(1);
        if ("integer".equals(type)) type = "int";
        if ("bigDecimal".equals(type)) type = "decimal";
        if (v.equals(constant)) return "has no value on the line, and is " + article(type);
        if (bool(f)) {
            if ("true".equals(v) || "false".equals(v) || v.indexOf('.') > 0) return null;
            return "value '" + v + "' is no boolean: write true or false. Codes like Y and N are texts: " + f.name()
                    + ": string(1)";
        }
        BigDecimal n = FieldFacts.javaNumber(v);
        if (n == null)
            return v.indexOf('.') > 0 ? null : "value '" + v + "' is no number, and the field is " + article(type);
        int bits = bits(boxed(f));
        if (bits < 0 && !"BigInteger".equals(boxed(f))) return null;
        if (n.signum() != 0 && n.stripTrailingZeros().scale() > 0)
            return "value '" + v + "' is no whole number, and the field is " + article(type) + ": make it decimal";
        if (bits > 0 && n.toBigInteger().bitLength() > bits)
            return "value '" + v + "' is too large for " + article(type) + ": make it "
                    + (bits < 63 ? "long" : "biginteger");
        return null;
    }

    private static String article(String type) {
        return ("int".equals(type) ? "an " : "a ") + type;
    }

    /** Whether two equal numbers of the type may differ to equals: 1.5 and the 1.50 a DECIMAL(5,2) column answers. */
    public static boolean scaled(FieldSpec f) {
        return f != null && "BigDecimal".equals(boxed(f));
    }
}
