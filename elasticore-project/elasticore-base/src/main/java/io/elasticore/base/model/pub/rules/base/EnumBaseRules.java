package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EnumSpec;
import io.elasticore.base.model.pub.rules.EnumValues;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Lines;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.util.CodeStringBuilder;
import io.elasticore.base.util.StringList;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Base rules for the enumeration artifact, ported from EnumFilePublisher.
 *
 * The generated members are built with the same CodeStringBuilder and
 * StringList the publisher uses, so their layout is the layout 2.x produces
 * rather than a re-derivation of it.
 *
 * An enum earns its extra members from its meta annotations: @json names the
 * field that crosses the JSON boundary and brings the Jackson serializer
 * pair, @db names the field stored in the column and brings the JPA
 * converter. Naming the same field for both produces one lookup serving both.
 */
public class EnumBaseRules implements CodeRules {

    /** Constants sit one per line, the comma leading, as 2.x writes them. */
    private static final String NEXT_CONSTANT = Lines.of("", "    ,");

    /** Members are closed and then continue on a line of their own. */
    private static final String NEXT_MEMBER = Lines.of(";", "    ");

    @Rule(value = "enum-vars", target = "enum", order = 10)
    void vars(EnumSpec e) {
        ctx(e).var("packageName", e.pkg("enumeration"))
              .var("className", e.getName())
              .var("j2eePkgName", "jakarta");
    }

    /** The constants, and the constructor the declared fields imply. */
    @Rule(value = "enum-constants", target = "enum", order = 20)
    void constants(EnumSpec e) {
        StringList constantLine = StringList.create(NEXT_CONSTANT);
        for (EnumSpec.Constant c : e.constants()) {
            StringList one = StringList.create(",");
            one.append(c.name()).append("(");
            for (int i = 0; i < c.values().size() && i < e.fields().size(); i++) {
                one.add(literal(e, c.values().get(i), e.fields().get(i)));
            }
            one.append(")");
            constantLine.add(one);
        }
        constantLine.append(";");

        StringList fieldLine = StringList.create(NEXT_MEMBER, ";");
        StringList argLine = StringList.create(",");
        StringList paramLine = StringList.create(NEXT_MEMBER, ";");

        for (FieldSpec f : e.fields()) {
            fieldLine.add(String.format("private final %s %s", f.typeName(), f.name()));
            argLine.add(String.format("%s %s", f.typeName(), f.name()));
            paramLine.add(String.format("this.%s = %s", f.name(), f.name()));
        }

        ctx(e).var("enumConstant", constantLine.toString())
              .var("fieldLine", fieldLine.toString())
              .var("argLine", argLine.toString())
              .var("paramLine", paramLine.toString());
    }

    /** A value declared for a string field is quoted unless it already is; one of another type is written as that type. */
    private static String literal(EnumSpec e, String value, FieldSpec field) {
        if (!ctx(e).compatible()) return EnumValues.literal(field, value, false);
        if (!field.isStringType()) return value;
        if (value.indexOf('"') == 0) return value;
        return RuleText.quote(value);
    }

    /**
     * The lookup methods and the converters they support, plus the imports and
     * class annotations they require.
     */
    @Rule(value = "enum-converters", target = "enum", order = 30)
    void converters(EnumSpec e) {
        String enumName = e.getName();
        CodeStringBuilder body = new CodeStringBuilder("{", "}");
        CodeStringBuilder imports = new CodeStringBuilder();
        CodeStringBuilder classAnnotations = new CodeStringBuilder();

        allEnumInfo(body, e);

        FieldSpec jsonField = e.field(e.jsonFieldName());
        FieldSpec dbField = e.field(e.dbFieldName());
        boolean needsJson = false;
        boolean needsDb = false;

        // env.yml enumInputByName: a JSON value is read through fromJson - the code, then the
        // constant's name - in the 3.0 code only; the 2.x-compatible output stays as 2.x writes it.
        boolean byName = e.readsInputByName() && !ctx(e).compatible();

        if (jsonField != null || dbField != null) {
            boolean sameField = jsonField != null && dbField != null
                    && e.jsonFieldName().equals(e.dbFieldName());
            boolean v3 = !ctx(e).compatible();
            if (sameField) {
                lookup(body, e, jsonField, true, true, byName, v3);
                needsJson = true;
                needsDb = true;
            } else {
                if (jsonField != null) {
                    lookup(body, e, jsonField, true, false, byName, v3);
                    needsJson = true;
                }
                if (dbField != null) {
                    lookup(body, e, dbField, false, true, false, v3);
                    needsDb = true;
                }
            }
        }

        imports.line("import java.util.Map;");
        imports.line("import java.util.HashMap;");
        imports.line("import java.util.List;");
        imports.line("import java.util.ArrayList;");

        if (needsJson && io.elasticore.base.model.pub.rules.RulesConfig.jackson3()) {
            // Spring Boot 4 reads JSON with Jackson 3, which looks past Jackson
            // 2's databind annotations: the enum would go out by its name.
            // These two live in jackson-annotations, the same package in both.
            imports.line("import com.fasterxml.jackson.annotation.JsonCreator;")
                   .line("import com.fasterxml.jackson.annotation.JsonValue;");
        } else if (needsJson) {
            imports.line("import com.fasterxml.jackson.core.JsonGenerator;")
                   .line("import com.fasterxml.jackson.core.JsonParser;")
                   .line("import com.fasterxml.jackson.core.JsonProcessingException;")
                   .line("import com.fasterxml.jackson.databind.DeserializationContext;")
                   .line("import com.fasterxml.jackson.databind.JsonDeserializer;")
                   .line("import com.fasterxml.jackson.databind.JsonSerializer;")
                   .line("import com.fasterxml.jackson.databind.SerializerProvider;")
                   .line("import com.fasterxml.jackson.databind.annotation.JsonDeserialize;")
                   .line("import com.fasterxml.jackson.databind.annotation.JsonSerialize;");

            // With @db the import comes below, as it always has.
            if (!needsDb && !ctx(e).compatible()) imports.line("import java.io.IOException;");

            classAnnotations.line("@JsonSerialize(using = %s.CustomSerializer.class)", enumName)
                            .line("@JsonDeserialize(using = %s.CustomDeserializer.class)", enumName);
        }

        if (needsDb) {
            imports.line("import jakarta.persistence.AttributeConverter;")
                   .line("import jakarta.persistence.Converter;")
                   .line("import java.io.IOException;");
        }

        ctx(e).var("extraLine", body.toString())
              .var("extraImportList", imports.toString())
              .var("classAnnotationList", classAnnotations.toString());
    }

    /** The reflective listing every generated enum carries. */
    private void allEnumInfo(CodeStringBuilder cb, EnumSpec e) {
        String enumName = e.getName();
        cb.block("");
        cb.line("public static List<Map> getAllEnumInfo()").block();
        cb.line("List<Map> list = new ArrayList();");
        cb.line("for(%s i:%s.class.getEnumConstants())", enumName, enumName).block();
        cb.line("HashMap<String,Object> map = new HashMap();");
        cb.line("map.put(\"_name\", i.name());");
        for (FieldSpec f : e.fields()) {
            cb.line("map.put(%s, i.get%s());", RuleText.quote(f.name()), f.capitalName());
        }
        cb.line("list.add(map);");
        cb.end();
        cb.line("return list;");
        cb.end();
        cb.end("");
    }

    /** What a lookup calls the constant it looks at: type, unless its parameter is called that, as the field is. */
    private String each(EnumSpec e, FieldSpec f) {
        return "type".equals(f.name()) && !ctx(e).compatible() ? "each" : "type";
    }

    /**
     * The from&lt;Field&gt; lookup, and whichever of the Jackson pair and the
     * JPA converter the caller asked for.
     */
    private void lookup(
            CodeStringBuilder cb,
            EnumSpec e,
            FieldSpec f,
            boolean withJson,
            boolean withDb,
            boolean byName,
            boolean v3) {
        cb.block("");

        String enumName = e.getName();
        String fieldName = f.name();
        String type = f.typeName();
        String capitalNm = f.capitalName();

        boolean jackson3 = withJson && io.elasticore.base.model.pub.rules.RulesConfig.jackson3();
        // What JSON (and the generated PropertyEditor, for code that uses it) reads with: fromJson where the
        String inputLookup = withJson && byName ? "Json" : capitalNm;
        if (jackson3 && !byName) cb.line("@JsonCreator(mode = JsonCreator.Mode.DELEGATING)");
        cb.line("public static %s from%s(%s %s)", enumName, capitalNm, type, fieldName).block();
        cb.line("if(%s ==null) return null;", fieldName);
        if ("String".equals(type)) {
            cb.line("if(%s.isEmpty()) return null;", fieldName);
        }
        String item = each(e, f);
        cb.line("for (%s %s : %s.values())", enumName, item, enumName).block();
        // 1.5 and 1.50, as a DECIMAL column answers it, are one code.
        String same = v3 && EnumValues.scaled(f) ? item + ".%s.compareTo(%s) == 0" : item + ".%s.equals(%s)";
        // A constant without a code is nobody's, and is no end of the look-up.
        String some = v3 && EnumValues.anyNone(e, f) ? item + "." + fieldName + " != null && " : "";
        cb.line("if (" + some + same + ") return " + item + ";", fieldName, fieldName);
        cb.end();
        cb.line("throw new IllegalArgumentException(\"Unknown %s %s: \" + %s);",
                enumName, fieldName, fieldName);
        cb.end();

        if (withJson && byName) fromJson(cb, enumName, fieldName, jackson3);

        if (jackson3) {
            jsonValue(cb, type, fieldName);
            propertyEditor(cb, enumName, inputLookup, f, v3);
        } else if (withJson) {
            jsonMembers(cb, enumName, capitalNm, inputLookup, f, v3);
        }
        if (withDb) {
            dbConverter(cb, enumName, type, capitalNm);
        }

        cb.end("");
    }

    /**
     * env.yml enumInputByName: a JSON value, read by the code first, then by the constant's
     * name ("02" and "APPROVED" alike). fromCode, which the database converter reads with, stays as it is.
     */
    private void fromJson(CodeStringBuilder cb, String enumName, String fieldName, boolean jackson3) {
        cb.line("");
        cb.line("/** A JSON value: the %s first, then the constant's name. */", fieldName);
        if (jackson3) cb.line("@JsonCreator(mode = JsonCreator.Mode.DELEGATING)");
        cb.line("public static %s fromJson(String value)", enumName).block();
        cb.line("if(value ==null) return null;");
        cb.line("if(value.isEmpty()) return null;");
        cb.line("for (%s type : %s.values())", enumName, enumName).block();
        cb.line("if (type.%s.equals(value)) return type;", fieldName);
        cb.end();
        cb.line("for (%s type : %s.values())", enumName, enumName).block();
        cb.line("if (type.name().equals(value)) return type;");
        cb.end();
        cb.line("throw new IllegalArgumentException(\"Unknown %s %s or name: \" + value);", enumName, fieldName);
        cb.end();
    }

    private void jsonMembers(
            CodeStringBuilder cb, String enumName, String capitalNm, String inputLookup, FieldSpec f, boolean v3) {
        // A code that is no text is written and read as Jackson does its type: 100, not "100".
        boolean text = !v3 || f.isStringType();
        cb.line("");
        cb.line("public static class CustomSerializer extends JsonSerializer<%s>", enumName);
        cb.block();
        cb.line("@Override");
        cb.line("public void serialize(%s value, JsonGenerator gen, SerializerProvider serializers) throws IOException",
                enumName);
        cb.block();
        if (text) cb.line("gen.writeString(value.get%s());", capitalNm);
        else cb.line("serializers.defaultSerializeValue(value.get%s(), gen);", capitalNm);
        cb.end();
        cb.end();

        cb.line("");
        cb.line("public static class CustomDeserializer extends JsonDeserializer<%s>", enumName);
        cb.block();
        cb.line("@Override");
        cb.line("public %s deserialize(JsonParser p, DeserializationContext ctxt) throws IOException, JsonProcessingException",
                enumName);
        cb.block();
        if (text) cb.line("return %s.from%s(p.getText());", enumName, inputLookup);
        else cb.line("return %s.from%s(ctxt.readValue(p, %s.class));", enumName, inputLookup, f.typeName());
        cb.end();
        cb.end();

        propertyEditor(cb, enumName, inputLookup, f, v3);
    }

    /** What the enum is written as in JSON, for Jackson 2 and 3 alike. */
    private void jsonValue(CodeStringBuilder cb, String type, String fieldName) {
        cb.line("");
        cb.line("@JsonValue");
        cb.line("public %s jsonValue()", type);
        cb.block();
        cb.line("return this.%s;", fieldName);
        cb.end();
    }

    /** Binds a request parameter or path variable written as the field's value. */
    private void propertyEditor(CodeStringBuilder cb, String enumName, String capitalNm, FieldSpec f, boolean v3) {
        String value = v3 ? EnumValues.parsed(f, "txt") : "txt";
        if (value == null) return;
        cb.line("");
        cb.line("public static class PropertyEditor extends java.beans.PropertyEditorSupport");
        cb.block();
        cb.line("@Override");
        cb.line("public void setAsText(String txt) throws IllegalArgumentException");
        cb.block();
        cb.line("if(txt!=null && !txt.isEmpty())");
        cb.line("  setValue(%s.from%s(%s));", enumName, capitalNm, value);
        cb.end();
        cb.end();
    }

    private void dbConverter(CodeStringBuilder cb, String enumName, String type, String capitalNm) {
        cb.line("");
        cb.line("@Converter(autoApply = true)");
        cb.line("public static class EntityConverter implements AttributeConverter<%s, %s>", enumName, type);
        cb.block();
        cb.line("@Override");
        cb.line("public %s convertToDatabaseColumn(%s e)", type, enumName);
        cb.block();
        cb.line("if (e == null) return null;");
        cb.line("return e.get%s();", capitalNm);
        cb.end();

        cb.line("");
        cb.line("@Override");
        cb.line("public %s convertToEntityAttribute(%s val)", enumName, type);
        cb.block();
        cb.line("if (val == null) return null;");
        cb.line("return %s.from%s(val);", enumName, capitalNm);
        cb.end();

        cb.end();
    }
}
