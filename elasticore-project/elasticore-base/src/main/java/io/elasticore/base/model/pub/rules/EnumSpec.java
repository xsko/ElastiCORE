package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.entity.Field;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only view of a DSL enumeration for rule authors.
 *
 * Its declared fields reuse {@link FieldSpec}, so the type questions the
 * rules ask - is this a string, what does its getter look like - are the same
 * ones they ask of an entity field.
 */
public final class EnumSpec {

    /** One declared constant, with the values it passes to the constructor. */
    public static final class Constant {
        private final String name;
        private final List<String> values;

        Constant(String name, List<String> values) {
            this.name = name;
            this.values = new ArrayList<String>(values);
        }

        public String name() { return name; }
        public List<String> values() { return values; }
    }

    private final String name;
    private final List<FieldSpec> fields = new ArrayList<FieldSpec>();
    private final List<Constant> constants = new ArrayList<Constant>();
    private final Map<String, String> packages = new LinkedHashMap<String, String>();

    /** Field named by @json / @db, or null when the enum declares neither. */
    private String jsonFieldName;
    private String dbFieldName;

    private SourceCode code;

    public EnumSpec(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public EnumSpec addField(Field field) {
        fields.add(new FieldSpec(field, null));
        return this;
    }

    public List<FieldSpec> fields() {
        return fields;
    }

    public EnumSpec constant(String name, String... values) {
        constants.add(new Constant(name, java.util.Arrays.asList(values)));
        return this;
    }

    public List<Constant> constants() {
        return constants;
    }

    /** The field @json names, whose value crosses the JSON boundary. */
    public EnumSpec jsonField(String fieldName) {
        this.jsonFieldName = fieldName;
        return this;
    }

    /** The field @db names, whose value is stored in the column. */
    public EnumSpec dbField(String fieldName) {
        this.dbFieldName = fieldName;
        return this;
    }

    public String jsonFieldName() {
        return jsonFieldName;
    }

    /** env.yml config: enumInputByName: true of the enumeration's own domain. */
    private boolean inputByName;

    /** Whether the domain reads a JSON value by the code, then by the constant's name. */
    public EnumSpec inputByName(boolean inputByName) {
        this.inputByName = inputByName;
        return this;
    }

    public boolean inputByName() {
        return inputByName;
    }

    /**
     * The by-name lookup (fromJson) this enumeration gets: the domain asks for it, the field @json names is
     * text, and neither lookup field (@json, @db) is called json - its from&lt;Field&gt; would already be a
     * fromJson. Rules ask this for the 3.0 code only - the 2.x-compatible output never changes.
     */
    public boolean readsInputByName() {
        FieldSpec json = field(jsonFieldName);
        FieldSpec db = field(dbFieldName);
        return inputByName
                && json != null
                && "String".equals(json.typeName())
                && !"Json".equals(json.capitalName())
                && (db == null || !"Json".equals(db.capitalName()));
    }

    /** A constant value as the code reads it: the quotes a string literal may carry taken off. */
    public static String unquoted(String value) {
        if (value != null && value.length() > 1 && value.charAt(0) == '"' && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    /**
     * Where one constant's name is another constant's @json code, so a value read by the code first, then
     * by the name, would mean two constants: {the named constant, the coded one} for each such pair; empty
     * when there is none.
     */
    public List<String[]> nameCodeCollisions() {
        List<String[]> found = new ArrayList<String[]>();
        int at = fields.indexOf(field(jsonFieldName));
        if (at < 0) return found;
        for (Constant named : constants) {
            for (Constant coded : constants) {
                if (coded == named || at >= coded.values().size()) continue;
                if (named.name().equals(unquoted(coded.values().get(at)))) {
                    found.add(new String[] {named.name(), coded.name()});
                }
            }
        }
        return found;
    }

    private Map<String, Map<String, String>> labelTranslations = java.util.Collections.emptyMap();

    /**
     * Each constant's label in other languages, from the columns named
     * {@code <label column>_<language>} (label_en, name_ja): constant name ->
     * language -> text. Empty when the enumeration has no such column
     * (EnumLabelColumns).
     */
    public Map<String, Map<String, String>> labelTranslations() {
        return labelTranslations;
    }

    /** The constants' translations, as EnumLabelColumns read them. */
    public EnumSpec labelTranslations(Map<String, Map<String, String>> translations) {
        this.labelTranslations = translations == null
                ? java.util.Collections.<String, Map<String, String>>emptyMap()
                : java.util.Collections.unmodifiableMap(new LinkedHashMap<String, Map<String, String>>(translations));
        return this;
    }

    public String dbFieldName() {
        return dbFieldName;
    }

    /** What the database keeps for each constant, in their order: the values of the field @db names; null without one. */
    public List<String> dbValues() {
        int at = fields.indexOf(field(dbFieldName));
        if (at < 0) return null;
        List<String> found = new ArrayList<String>();
        for (Constant c : constants) {
            if (at >= c.values().size()) return null;
            found.add(stored(fields.get(at), unquoted(c.values().get(at))));
        }
        return found;
    }

    /** A number in plain digits, also where the line has the Java of it: new java.math.BigDecimal("2.25"). */
    private static String stored(FieldSpec f, String value) {
        if (f.isStringType()) return value;
        java.math.BigDecimal number = number(value);
        if (number == null) return value;
        return number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
    }

    /** BigDecimal.valueOf(125, 4), which is 0.0125. */
    private static final java.util.regex.Pattern SCALED = java.util.regex.Pattern.compile(
            "(?:java\\.math\\.)?BigDecimal\\.valueOf\\(\\s*([+-]?[0-9_]+[lL]?)\\s*,\\s*([+-]?[0-9]{1,3})\\s*\\)");

    /** The number a value is, also where the line has the Java or the Kotlin of it; null for what is none. */
    static java.math.BigDecimal number(String value) {
        java.util.regex.Matcher scaled = SCALED.matcher(value.trim());
        if (scaled.matches()) {
            java.math.BigDecimal digits = FieldFacts.javaNumber(scaled.group(1));
            return digits == null ? null : digits.scaleByPowerOfTen(-Integer.parseInt(scaled.group(2)));
        }
        return FieldFacts.javaNumber(value.trim()
                .replaceFirst("^(?:new\\s+)?(?:java\\.math\\.)?Big\\w+(?:\\.valueOf)?\\(\"?([^\"()]+)\"?\\)$", "$1"));
    }

    /** The declared field of the given name, or null. */
    public FieldSpec field(String fieldName) {
        if (fieldName == null) return null;
        for (FieldSpec f : fields) {
            if (f.name().equals(fieldName)) return f;
        }
        return null;
    }

    public EnumSpec pkg(String artifact, String packageName) {
        packages.put(artifact, packageName);
        return this;
    }

    public String pkg(String artifact) {
        return packages.get(artifact);
    }

    void attach(SourceCode code) {
        this.code = code;
    }

    SourceCode code() {
        return code;
    }
}
