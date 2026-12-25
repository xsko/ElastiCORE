package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.pub.rules.base.RuleText;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
     * {@code Long.MAX_VALUE} - is not looked into.
     */
    public static List<String> problems(String domain, EnumSpec e, boolean kotlin) {
        List<String> out = new ArrayList<String>();
        for (FieldSpec f : e.fields()) {
            if (code(e, f) && !f.isStringType() && !number(f) && !bool(f)) {
                out.add(String.format(
                        "[%s] enum %s: '%s' is %s, which is no code - @db and @json take a text, a number or a boolean",
                        domain, e.getName(), f.name(), RuleText.simpleName(f.typeName())));
            }
        }
        for (EnumSpec.Constant c : e.constants()) {
            for (int i = 0; i < c.values().size() && i < e.fields().size(); i++) {
                FieldSpec f = e.fields().get(i);
                String why = problem(f, c.values().get(i), c.name());
                // A field of the Kotlin enumeration has a value, whatever the constant.
                if (why == null && kotlin && none(f, c.values().get(i)))
                    why = "is null, and a field of the Kotlin enumeration takes none: give it a value";
                if (why == null) continue;
                out.add(String.format("[%s] enum %s.%s: field '%s' %s", domain, e.getName(), c.name(), f.name(), why));
            }
        }
        return out;
    }

    /**
     * What the lines say that builds and loses a constant, one sentence each: a code that another constant has, which is
     * read as that one, and null, which is no code (in Kotlin a problem, said there).
     */
    public static List<String> warnings(String domain, EnumSpec e, boolean kotlin) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < e.fields().size(); i++) {
            FieldSpec f = e.fields().get(i);
            if (!code(e, f)) continue;
            boolean stored = f.name().equals(e.dbFieldName());
            boolean sent = f.name().equals(e.jsonFieldName());
            String goes = stored && sent ? "stored and sent" : stored ? "stored" : "sent";
            Map<Object, String> firsts = new HashMap<Object, String>();
            for (EnumSpec.Constant c : e.constants()) {
                if (i >= c.values().size() || c.values().get(i) == null) continue;
                String text = EnumSpec.unquoted(c.values().get(i));
                String why = null;
                if (none(f, c.values().get(i))) {
                    if (kotlin) continue;
                    why = "is null, which is no code: " + c.name() + " is " + goes
                            + " as no value, and read back as none. Give it a code of its own";
                } else {
                    // 1.5 is the code 1.50, and 0x10 is 16.
                    BigDecimal n = number(f) ? EnumSpec.number(text) : null;
                    String first = firsts.putIfAbsent(n == null ? text : n.stripTrailingZeros(), c.name());
                    if (first != null)
                        why = "has the value of " + first + ", " + text + ": " + c.name() + " is " + goes
                                + " as it, and read back as " + first + ". Give each constant a code of its own";
                }
                if (why != null)
                    out.add(String.format(
                            "[%s] enum %s.%s: field '%s' %s", domain, e.getName(), c.name(), f.name(), why));
            }
        }
        return out;
    }

    /** Whether the field is what {@code @db} or {@code @json} names. */
    private static boolean code(EnumSpec e, FieldSpec f) {
        return f.name().equals(e.dbFieldName()) || f.name().equals(e.jsonFieldName());
    }

    /** Whether a value is Java's null; in a field of texts it is the text of these four letters. */
    private static boolean none(FieldSpec f, String value) {
        return value != null && !f.isStringType() && "null".equals(value.trim());
    }

    /** Whether a constant has null in the field, which a look-up by it has to pass over. */
    public static boolean anyNone(EnumSpec e, FieldSpec f) {
        int at = e.fields().indexOf(f);
        for (EnumSpec.Constant c : e.constants()) {
            if (at >= 0 && at < c.values().size() && none(f, c.values().get(at))) return true;
        }
        return false;
    }

    /** The type a decimal code's field is taken as, where a constant has more digits than it says, and what says so. */
    public static final class Room {
        public final String type;
        public final String said;
        /** Whether 3.1.0-rc5 kept such a code: then it is a notice, which -Pstrict does not count. */
        public final boolean kept;

        private Room(String type, String said, boolean kept) {
            this.type = type;
            this.said = said;
            this.kept = kept;
        }
    }

    /**
     * The type every constant's code fits, where the field {@code @db} names is a decimal that says fewer digits; null
     * where it has room. A column of fewer rounds the code, and no constant has what is read back. A decimal without
     * digits is Hibernate's numeric(38,2). So was the column of every decimal code until 3.1.0-rc5, which only Java written
     * out was built with: over JPA the rows of such a code of more than two digits are rounded. Over MyBatis no row of one
     * was written, and over MongoDB it had every digit.
     */
    public static Room room(String domain, EnumSpec e, RulesConfig.Persistence store) {
        boolean jpa = store == RulesConfig.Persistence.JPA;
        FieldSpec f = e.field(e.dbFieldName());
        if (!scaled(f)) return null;
        boolean said = f.hasPrecisionScale();
        int behind = said ? f.scale() : 2;
        int before = said ? f.precision() - f.scale() : 36;
        int at = e.fields().indexOf(f);
        EnumSpec.Constant longest = null;
        EnumSpec.Constant largest = null;
        int most = behind;
        int whole = before;
        int digits = 0;
        boolean rounded = false;
        boolean kept = store != RulesConfig.Persistence.MYBATIS;
        for (EnumSpec.Constant c : e.constants()) {
            String value = at < c.values().size() ? c.values().get(at) : null;
            BigDecimal n = value == null ? null : EnumSpec.number(EnumSpec.unquoted(value));
            if (n == null) continue;
            if (behind(n) > most) {
                most = behind(n);
                longest = c;
            }
            if (before(n) > whole) {
                whole = before(n);
                largest = c;
            }
            digits = Math.max(digits, before(n));
            rounded |= jpa && behind(n) > 2 && value.indexOf('(') >= 0;
            if (jpa && (behind(n) > 2 || before(n) > 36)) kept = false;
        }
        if (longest == null && largest == null) return null;
        // A decimal without digits gets five before the point: decimal(9,4) and not decimal(40,4).
        if (!said && largest == null) whole = Math.max(5, digits);
        // Oracle and SQL Server have no more than 38 digits, which decimal(38,0) with a code 0.5 would go past.
        if (whole + most > 38) whole = Math.max(digits, 38 - most);
        String type = "decimal(" + (whole + most) + "," + most + ")";
        EnumSpec.Constant c = longest != null ? longest : largest;
        BigDecimal n = EnumSpec.number(EnumSpec.unquoted(c.values().get(at)));
        int has = longest != null ? most : whole;
        return new Room(
                type,
                String.format(
                        "[%s] enum %s.%s: field '%s' value '%s' has %d digit%s %s the point, and the field keeps %d."
                                + " It is taken as %s, which every code fits: write %s: %s%s%s",
                        domain,
                        e.getName(),
                        c.name(),
                        f.name(),
                        n.toPlainString(),
                        has,
                        has == 1 ? "" : "s",
                        longest != null ? "behind" : "before",
                        longest != null ? behind : before,
                        type,
                        f.name(),
                        type,
                        jpa && whole + most > 38
                                ? ". Oracle and SQL Server have no column of more than 38 digits: there, shorten the code"
                                : "",
                        rounded
                                ? ". Rows JPA stored of such a code are rounded: \"Rows with a rounded decimal code\" in"
                                        + " elasticore-migration-guide.md has the statements"
                                : ""),
                kept);
    }

    /**
     * The decimal codes of a JPA column that are Java the build does not work out, one sentence each: room(..) does not
     * count their digits, and a column of fewer rounds them.
     */
    public static List<String> uncounted(String domain, EnumSpec e, RulesConfig.Persistence store) {
        List<String> out = new ArrayList<String>();
        FieldSpec f = e.field(e.dbFieldName());
        if (store != RulesConfig.Persistence.JPA || !scaled(f)) return out;
        int at = e.fields().indexOf(f);
        int behind = f.hasPrecisionScale() ? f.scale() : 2;
        for (EnumSpec.Constant c : e.constants()) {
            String value = at < c.values().size() ? c.values().get(at) : null;
            if (value == null || none(f, value) || problem(f, value, c.name()) != null) continue;
            if (EnumSpec.number(EnumSpec.unquoted(value)) != null) continue;
            out.add(String.format(
                    "[%s] enum %s.%s: field '%s' value '%s' is Java, whose digits the build does not count. The column keeps"
                            + " %d behind the point, and a row of a code with more is rounded and not read: write the number",
                    domain, e.getName(), c.name(), f.name(), value, behind));
        }
        return out;
    }

    private static int behind(BigDecimal n) {
        return n.signum() == 0 ? 0 : Math.max(0, n.stripTrailingZeros().scale());
    }

    private static int before(BigDecimal n) {
        return n.signum() == 0 ? 0 : Math.max(0, n.precision() - n.scale());
    }

    private static String problem(FieldSpec f, String value, String constant) {
        if (value == null || !(number(f) || bool(f))) return null;
        String v = EnumSpec.unquoted(value).trim();
        if (v.indexOf('"') < 0
                && v.replace("(", "").length() != v.replace(")", "").length())
            return "value '" + v + "' has a bracket that is not closed";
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
