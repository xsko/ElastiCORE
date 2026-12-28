package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.Ctx;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;

import java.util.Locale;

/**
 * Renders an @default value as a literal of the field's own type, ported from
 * getDefaultValueSetup. Entity and DTO emission share it: 2.x applies the same
 * conversion in both, which is why a long default reads "0L" in the DTO too.
 */
public final class DefaultValueLiteral {

    private DefaultValueLiteral() {
    }

    /** Whether the loaded context knows the type as an enumeration. */
    private static boolean isGlobalEnum(String typeName) {
        if (typeName == null) return false;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            return ctx != null && ctx.findModelComponent(typeName,
                    io.elasticore.base.model.enums.EnumModel.class) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Whether the enumeration has the constant; true for an expression, and for a type no model declares. */
    private static boolean hasConstant(String typeName, String val) {
        io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
        io.elasticore.base.model.enums.EnumModel found =
                ctx == null ? null : ctx.findModelComponent(typeName, io.elasticore.base.model.enums.EnumModel.class);
        if (found == null || val.indexOf('(') >= 0) return true;
        String name = val.substring(val.lastIndexOf('.') + 1).trim();
        for (io.elasticore.base.model.enums.EnumConstant each :
                found.getEnumConstantItems().getItemList()) {
            if (each.getIdentity().getName().equals(name)) return true;
        }
        return false;
    }

    private static boolean compatible(EntitySpec e) {
        SourceCode code = Ctx.codeOf(e);
        return code != null && code.compatible();
    }

    /** A text as a literal: a quote in it, and Kotlin's dollar, would end it or be read. 2.x wrote it as it is. */
    private static String text(EntitySpec e, String val) {
        if (compatible(e)) return RuleText.quote(val);
        SourceCode code = Ctx.codeOf(e);
        String out = val.replaceAll("(?<!\\\\)\"", "\\\\\"");
        if (code != null && code.syntax() == Syntax.KOTLIN) out = out.replaceAll("(?<!\\\\)\\$", "\\\\\\$");
        return RuleText.quote(out);
    }

    /**
     * The DTO variant, ported from DtoSrcFilePublisher.getDefaultValueSetup:
     * temporal defaults are dropped - a DTO date stays null - and BigDecimal
     * literals keep their fully-qualified names. Null means "no initializer",
     * and without one the DTO gets no @Builder.Default either.
     */
    public static String forDto(EntitySpec e, FieldSpec f, String val) {
        if (val == null) return null;

        if (e.isKnownEnum(f.coreItemType()) || isGlobalEnum(f.coreItemType())) {
            // Copied from another domain's entity, whose enumeration of the name is not the one this DTO has: that is
            // said (WrittenDomains), and the constant is none of this one.
            if (!compatible(e) && !hasConstant(f.coreItemType(), val)) return null;
            if (val.contains(".")) return val;
            return String.format("%s.%s", f.coreItemType(), val);
        }

        String base = f.baseTypeName();
        if ("DATE".equals(base) || "DATETIME".equals(base) || "TIME".equals(base) || "INSTANT".equals(base)) {
            return null;
        }

        if (f.isMoney() || f.isQuantity()) return valueType(f, val);
        if (f.isBigDecimal()) {
            if ("0".equals(val) || "0.0".equals(val) || "0.00".equals(val)) return "java.math.BigDecimal.ZERO";
            if ("1".equals(val) || "1.0".equals(val) || "1.00".equals(val)) return "java.math.BigDecimal.ONE";
            if ("10".equals(val) || "10.0".equals(val) || "10.00".equals(val)) return "java.math.BigDecimal.TEN";
            return made(e, "java.math.BigDecimal", val);
        }

        return of(e, f, val);
    }

    /** new BigDecimal("1.5"), as the file's language makes one. A spec that is only read has none: any one word does. */
    private static String made(EntitySpec e, String type, String val) {
        SourceCode code = Ctx.codeOf(e);
        return (code == null ? Syntax.JAVA : code.syntax()).newInstance(type, RuleText.quote(val));
    }

    /** Money.of("0.00") / Quantity.of(0): written in full, the same in Java and Kotlin. */
    private static String valueType(FieldSpec f, String val) {
        if (f.isMoney()) return String.format("io.elasticore.springboot3.domain.Money.of(%s)", RuleText.quote(val));
        return String.format("io.elasticore.springboot3.domain.Quantity.of(%s)", val);
    }

    public static String of(EntitySpec e, FieldSpec f, String val) {
        if (val == null) return null;

        // Enumeration constants get their type prefix. 2.x resolves the type
        // through the global context, so another domain's enum counts too.
        if (e.isKnownEnum(f.coreItemType()) || isGlobalEnum(f.coreItemType())) {
            if (val.contains(".")) return val;
            return String.format("%s.%s", f.coreItemType(), val);
        }

        String base = f.baseTypeName();

        if ("now".equalsIgnoreCase(val)) {
            if ("DATE".equals(base)) return "LocalDate.now()";
            if ("DATETIME".equals(base)) return "LocalDateTime.now()";
            if ("TIME".equals(base)) return "LocalTime.now()";
            // timestamp (an instant): a rule-engine type, written in full - 2.x has no such field.
            if ("INSTANT".equals(base)) return "java.time.Instant.now()";
        }
        if ("DATE".equals(base) || "DATETIME".equals(base) || "TIME".equals(base) || "INSTANT".equals(base)) {
            return val;
        }

        if (f.isStringType()) {
            if (val.startsWith("\"") && val.endsWith("\"")) return val;
            if (val.startsWith("'") && val.endsWith("'")) {
                return text(e, val.substring(1, val.length() - 1));
            }
            return text(e, val);
        }
        if (f.isMoney() || f.isQuantity()) return valueType(f, val);
        if (f.isBigDecimal()) {
            if ("0".equals(val) || "0.0".equals(val) || "0.00".equals(val)) return "BigDecimal.ZERO";
            if ("1".equals(val) || "1.0".equals(val) || "1.00".equals(val)) return "BigDecimal.ONE";
            if ("10".equals(val) || "10.0".equals(val) || "10.00".equals(val)) return "BigDecimal.TEN";
            return made(e, "BigDecimal", val);
        }
        // 2.x wrote the number as it is, which is no BigInteger; its output stays.
        if ("BIGINTEGER".equals(base) && val.trim().matches("-?[0-9]+")) {
            SourceCode code = Ctx.codeOf(e);
            return code != null && code.compatible() ? val : made(e, "java.math.BigInteger", val.trim());
        }
        if ("LONG".equals(base) || "P_LONG".equals(base)) {
            return takenAsItIs(e, val) || val.toUpperCase(Locale.ROOT).endsWith("L") ? val : String.format("%sL", val);
        }
        if ("FLOAT".equals(base) || "P_FLOAT".equals(base)) {
            return takenAsItIs(e, val) || val.toUpperCase(Locale.ROOT).endsWith("F") ? val : String.format("%sF", val);
        }
        if ("DOUBLE".equals(base) || "P_DOUBLE".equals(base)) {
            boolean needsPoint =
                    !takenAsItIs(e, val) && !val.toUpperCase(Locale.ROOT).endsWith("D") && !val.contains(".");
            return needsPoint ? String.format("%s.0", val) : val;
        }
        return val;
    }

    /**
     * A value that ends in no number, which takes no suffix: {@code Long.MAX_VALUE}, a call; nor does {@code 1e3} take a
     * point. 2.x wrote one after them all.
     */
    private static boolean takenAsItIs(EntitySpec e, String val) {
        return !compatible(e)
                && (!val.matches("(?:.*[^\\w$.])?[0-9][\\w.]*") || val.matches("[-+]?[0-9.]+[eE][-+]?[0-9]+"));
    }
}
