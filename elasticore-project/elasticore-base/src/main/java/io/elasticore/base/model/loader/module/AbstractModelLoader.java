package io.elasticore.base.model.loader.module;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.Items;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.DslLocations;
import io.elasticore.base.model.loader.FileSource;
import io.elasticore.base.model.loader.ModelLoaderContext;
import io.elasticore.base.model.repo.SqlQueryInfo;
import io.elasticore.base.util.ConsoleLog;
import io.elasticore.base.util.StringUtils;

import java.io.File;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Abstract base class for model loaders.
 * Provides common functionalities to parse field information, annotations, and meta-information from entity maps.
 */
public class AbstractModelLoader implements ConstantParam {


    protected ModelLoaderContext modelLoaderContext;

    protected Pattern fieldNamePattern;

    protected void setModelLoaderContext(ModelLoaderContext modelLoaderContext) {
        this.modelLoaderContext = modelLoaderContext;
        String fieldRegx = modelLoaderContext.getConfig("fieldRegx", "^[a-zA-Z_$][a-zA-Z\\d_$]*$");
        fieldNamePattern = Pattern.compile(fieldRegx);
    }


    protected boolean isValidFieldName(String fieldName) {
        if (fieldName == null || fieldName.isEmpty()) {
            return false;
        }
        return fieldNamePattern.matcher(fieldName).matches();
    }

    /**
     * Parses field information from a map where the key is the field name and the value is the field's properties.
     *
     * @param fieldInfo Map containing field names as keys and field properties as values.
     * @return Items containing Field objects parsed from the input map.
     */
    protected Items<Field> parseField(Map<String, String> fieldInfo, String entityName) {
        return parseField(fieldInfo, entityName, null);
    }
    /**
     * Parses field information from a map where the key is the field name and the value is the field's properties.
     *
     * @param fieldInfo Map containing field names as keys and field properties as values.
     * @param entityName String
     * @param metaInfo MetaInfo
     * @return Items containing Field objects parsed from the input map.
     */
    protected Items<Field> parseField(Map<String, String> fieldInfo, String entityName, MetaInfo metaInfo) {
        Items<Field> items = Items.create(Field.class);

        fieldInfo.forEach((fieldNm, fieldPropery) -> {
            Field f = parseFieldLine(fieldNm, fieldPropery, metaInfo);

            if (entityName != null && !isValidFieldName(f.getName())) {
                ConsoleLog.storeLog("FIELD_NM_ERR", entityName + "." + fieldNm);
                // The 2.x generator stops on it; the 3.0 code has a class that does not compile.
                if (BaseFieldType.ruleEngineTypes() && !javax.lang.model.SourceVersion.isIdentifier(f.getName())) {
                    storeOnce(Collections.singletonList(String.format(
                            "[%s] %s.%s: %s is no name of a field in Java or Kotlin, and its code does not compile -"
                                    + " letters, digits and _ alone, a letter first; @db(%s) names the column",
                            domainOfTheWarning(), entityName, fieldNm, f.getName(), f.getName())));
                }
            }

            // DSL validation: check for common field definition mistakes
            if (entityName != null && fieldPropery != null) {
                validateFieldDsl(entityName, fieldNm, fieldPropery, f);
                String where = annotationWordsCommand == null
                        ? entityName + "." + fieldNm
                        : entityName + "." + annotationWordsCommand + "(" + fieldNm + ")";
                checkAnnotationWords(where, fieldPropery);
                checkFieldType(where, fieldPropery);
            }

            items.addItem(f);
        });

        return items;
    }

    /** Set while a load reads lines another load has checked already (a command's parameters as its DTO). */
    protected boolean annotationWordsChecked;

    /** The command whose parameters are being read, so a warning names it: Order.ship(reason). */
    protected String annotationWordsCommand;

    /**
     * A word after '@' on a field or meta: line that ElastiCORE does not read is
     * said (issue 399): a typo such as @serch(like) was dropped without a word.
     * So is an annotation whose '(' is not closed (issue 449): @length(min=2 was
     * read as a bare @length.
     * Said by the 3.0 rule engine only, as the length warning above: the 2.x
     * annotation processor and extractor fail the build on any DSL warning, and
     * this DSL built there. Said once, however many loaders read the line.
     *
     * @param where the entity or DTO and the field ("Category.name"), or "Category meta"
     * @param line  the line as written
     */
    protected void checkAnnotationWords(String where, Object line) {
        if (annotationWordsChecked || where == null || !(line instanceof String)) return;
        if (!io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes()) return;
        Map<String, Object> config = modelLoaderContext == null ? null : modelLoaderContext.getConfigMap();
        String domain = modelLoaderContext == null ? null : modelLoaderContext.getDomainId();
        checkText(where, line, ((String) line).trim().startsWith("entity"));
        // A bracket left open loses the arguments whoever reads the word (issue 449): said for a team's own too.
        List<String> warnings = new ArrayList<String>(AnnotationWords.unclosedWarnings(domain, where, (String) line));
        if (!AnnotationWords.teamRules(config)) {
            warnings.addAll(AnnotationWords.warnings(domain, where, (String) line, AnnotationWords.declared(config)));
        }
        warnings.addAll(AnnotationValues.warnings(domain, where, (String) line));
        storeOnce(warnings);
    }

    /** A line whose text after "--" names annotations, which the 3.0 code does not read there, is said (LineText). */
    protected void checkText(String where, Object line) {
        checkText(where, line, false);
    }

    private void checkText(String where, Object line, boolean entity) {
        // A build says it; a model an application loads says nothing.
        if (!io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes()) return;
        LineText.check(
                domainOfTheWarning(),
                where,
                line,
                AnnotationWords.declared(modelLoaderContext == null ? null : modelLoaderContext.getConfigMap()),
                entity);
    }

    /** The same of the fields of an enumeration, or the parameters of a method. */
    protected void checkTexts(String where, Object lines) {
        if (!(lines instanceof Map)) return;
        for (Map.Entry<?, ?> each : ((Map<?, ?>) lines).entrySet()) {
            checkText(where + "." + each.getKey(), each.getValue());
        }
    }

    /** The domain a warning of this loader names. */
    protected String domainOfTheWarning() {
        return modelLoaderContext == null ? null : modelLoaderContext.getDomainId();
    }

    /**
     * A type that does not read as it looks (issue 480): string(!00) was a required string of length 0.
     * Said beside the words of the line, under the same terms: by the 3.0 rule engine only, once.
     *
     * @param where the entity or DTO and the field ("Product.memo")
     * @param line  the field line as written
     */
    protected void checkFieldType(String where, Object line) {
        if (annotationWordsChecked || where == null || !(line instanceof String)) return;
        if (!io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes()) return;
        String domain = modelLoaderContext == null ? null : modelLoaderContext.getDomainId();
        String warning = AnnotationWords.typeWarning(domain, where, (String) line);
        if (warning != null) storeOnce(Collections.singletonList(warning));
    }

    /** DSL warnings not stored yet, stored: a line several loaders read is said once. */
    private static void storeOnce(List<String> warnings) {
        List<String> stored = null;
        for (String text : warnings) {
            String warning = DslLocations.located(text);
            if (stored == null) stored = ConsoleLog.storedLogs("DSL_WARN");
            if (stored.contains(warning)) continue;
            ConsoleLog.storeLog("DSL_WARN", warning);
            stored.add(warning);
        }
    }

    /**
     * Validate field DSL for common mistakes.
     */
    private void validateFieldDsl(String entityName, String fieldNm, String fieldLine, Field f) {
        // Check for trailing '!' on annotation (e.g., "@onetomany!" instead of type!)
        if (fieldLine.matches(".*@\\w+!.*")) {
            ConsoleLog.storeLog("DSL_WARN",
                String.format("%s.%s: invalid '!' after annotation in '%s'. Use '!' after type name (e.g., 'TypeName! @annotation')",
                    entityName, fieldNm, fieldLine.trim()));
        }

        // string(255) @length(max=64): the type's length is the one used, so a
        // different max beside it is dropped - said rather than lost.
        String typeLength = null;
        String explicitMax = null;
        for (String name : EntityAnnotation.LENGTH) {
            Annotation first = f.getAnnotation(name);
            if (first == null) continue;
            for (Annotation a : first.getSiblings()) {
                if ("length".equals(name) && typeLength == null && a.getType() == Annotation.TYPE_SINGLE_VALUE) {
                    typeLength = a.getValue();
                } else if (a.getType() == Annotation.TYPE_KEY_VALUE && a.getProperties() != null
                        && explicitMax == null && a.getProperties().getProperty("max") != null) {
                    explicitMax = a.getProperties().getProperty("max");
                }
            }
        }
        // Said by the 3.0 rule engine only: the 2.x extractor and annotation
        // processor fail the build on any DSL warning, and this DSL built there.
        if (io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes()
                && typeLength != null && explicitMax != null && !typeLength.trim().equals(explicitMax.trim())) {
            ConsoleLog.storeLog("DSL_WARN",
                String.format("%s.%s: the type says length %s and @length says max=%s; %s is used. Write the length once.",
                    entityName, fieldNm, typeLength.trim(), explicitMax.trim(), typeLength.trim()));
        }

        // @pattern('^\d{13}$'): the regex is the content of a string literal,
        // where \d is not a backslash and d - Java rejects it, TypeScript reads
        // a d. Said by the rule engine only, as above.
        if (io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes()) {
            String escape = loneEscape(f.getAnnotation("pattern"));
            if (escape != null) {
                ConsoleLog.storeLog("DSL_WARN",
                    String.format("%s.%s: @pattern has %s, which a string literal does not read as a backslash. Write it doubled (\\%s) or use a class such as [0-9].",
                        entityName, fieldNm, escape, escape));
            }
        }

        // An html field is cleaned before it is saved by the 3.0 code only. The
        // 2.x generator would store what a request sends - a script among it -
        // so it stops there: it fails the build on any DSL warning.
        if (!io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes() && f.hasAnnotation("html")) {
            ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "%s.%s: an html field is cleaned before it is saved by the 3.0 code only (elcore3);"
                                    + " the 2.x generator would store what a request sends. Generate it with elcore3, or declare it text.",
                            entityName, fieldNm));
        }

        // An @encrypt field is kept encrypted by the 3.0 code only; the 2.x
        // generator would store it as sent, so it stops there as for html.
        if (!io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes() && f.hasAnnotation("encrypt")) {
            ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "%s.%s: an @encrypt field is kept encrypted by the 3.0 code only (elcore3);"
                                    + " the 2.x generator would store it as sent. Generate it with elcore3.",
                            entityName, fieldNm));
        }

        // @searchFlag is a search property of the 3.0 code only; the 2.x generator would leave it out of the
        // search DTO without a word, so it says so (and fails the build on it, as on any DSL warning).
        if (!io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes() && f.hasAnnotation("searchflag")) {
            ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "%s.%s: @searchFlag is written by the 3.0 code only (elcore3); the 2.x generator"
                                    + " leaves it out of the search DTO. Generate it with elcore3.",
                            entityName, fieldNm));
        }

        // Check for relationship annotations used with primitive types
        if (f.getTypeInfo() != null && f.getTypeInfo().isBaseType()) {
            String[] relationAnnotations = {"onetomany", "manytoone", "onetoone", "manytomany"};
            for (String rel : relationAnnotations) {
                if (f.hasAnnotation(rel)) {
                    ConsoleLog.storeLog("DSL_WARN",
                        String.format("%s.%s: relationship annotation '@%s' used with primitive type '%s'. Relationship annotations require entity type reference.",
                            entityName, fieldNm, rel, f.getTypeInfo().getBaseTypeName()));
                }
            }
        }
    }

    protected Items<Field> parseField(Map<String, String> fieldInfo) {
        return parseField(fieldInfo, null);
    }

    /**
     * The first single backslash in a @pattern regex that is not one of the
     * escapes a regex needs in a string literal - a doubled backslash, a
     * quote, or a unicode escape - e.g. "\d";
     * null when there is none or no @pattern.
     */
    static String loneEscape(Annotation pattern) {
        if (pattern == null) return null;
        String text = pattern.getProperties() != null
                ? pattern.getProperties().getProperty("regexp") : pattern.value;
        if (text == null) return null;
        for (int i = 0; i < text.length() - 1; i++) {
            if (text.charAt(i) != '\\') continue;
            char next = text.charAt(i + 1);
            if (next == '\\' || next == '"' || next == '\'' || next == 'u') {
                i++;
                continue;
            }
            return "\\" + next;
        }
        return null;
    }


    /**
     * Whether the parameters are a single string in double or single quotes,
     * e.g. "a = b" or 'a = b', with no further quote of the same kind inside.
     */
    static boolean isOneQuotedValue(String parameters) {
        String s = parameters.trim();
        if (s.length() < 2) return false;
        char q = s.charAt(0);
        if (q != '"' && q != '\'') return false;
        return s.charAt(s.length() - 1) == q && s.indexOf(q, 1) == s.length() - 1;
    }

    /** The annotations that hold a condition, where ==, &gt;= and &lt;= are comparisons. */
    private static final java.util.Set<String> CONDITIONS = java.util.Collections.unmodifiableSet(
            new java.util.HashSet<String>(java.util.Arrays.asList("count", "invariant", "specification")));

    /** The annotations whose first word is the condition of a search. */
    private static final java.util.Set<String> SEARCHES = java.util.Collections.unmodifiableSet(
            new java.util.HashSet<String>(java.util.Arrays.asList("search", "searchable", "s", "srch", "filter")));

    /** A search condition written with an '=', and a name for its property after a comma. */
    private static final Pattern NAMED_COMPARISON = Pattern.compile("\\s*(?:[<>!]?=|__=)\\s*,[^=]*");

    /**
     * Whether an '=' outside quotes assigns (key=value) rather than compares:
     * one that is part of ==, &gt;=, &lt;= or != does not.
     */
    static boolean hasAssignment(String parameters) {
        char quote = 0;
        for (int i = 0; i < parameters.length(); i++) {
            char ch = parameters.charAt(i);
            if (quote != 0) {
                if (ch == quote) quote = 0;
                continue;
            }
            if (ch == '"' || ch == '\'') {
                quote = ch;
                continue;
            }
            if (ch != '=') continue;
            char before = i > 0 ? parameters.charAt(i - 1) : ' ';
            char after = i + 1 < parameters.length() ? parameters.charAt(i + 1) : ' ';
            if (after == '=') {
                i++;
                continue;
            }
            if (before == '<' || before == '>' || before == '!') continue;
            return true;
        }
        return false;
    }

    /**
     * Whether an '=' stands outside every quoted string. A quote opens a string
     * only when it is closed later, so an apostrophe in a word (Owner's) is a letter.
     */
    static boolean equalsOutsideQuotes(String parameters) {
        for (int i = 0; i < parameters.length(); i++) {
            char ch = parameters.charAt(i);
            if (ch == '"' || ch == '\'') {
                int close = parameters.indexOf(ch, i + 1);
                if (close > 0) {
                    i = close;
                    continue;
                }
            }
            if (ch == '=') return true;
        }
        return false;
    }

    /** key=value, key="value" or a single value - the 2.x reading of annotation parameters. */
    private static final Pattern KV =
            Pattern.compile("(\\w+)\\s*=\\s*(?:\"([^\"]*)\"|([^,\\s]+))|([^,\\s]+)");

    /**
     * The same for @access, whose key may also be '*', the default level, and
     * whose value may join words with | and &amp;, spaced or not:
     * read=owner | MANAGER is one value.
     */
    private static final Pattern KV_ACCESS =
            Pattern.compile("(\\w+|\\*)\\s*=\\s*(?:\"([^\"]*)\"|((?:[^,\\s]|\\s+(?=[|&])|(?<=[|&])\\s+)+))|([^,\\s]+)");

    /**
     * Parses annotation parameters from a string representation.
     *
     * @param annotationName The name of the annotation.
     * @param parameters The string containing all parameters for the annotation.
     * @return An Annotation object populated with the parsed data.
     */
    protected Annotation parseParameters(String annotationName, String parameters) {

        String singleValue = null;
        Properties properties = new Properties();

        if(parameters.indexOf("=")<0) {
            singleValue = parameters;
        } else if (CONDITIONS.contains(annotationName) && !hasAssignment(parameters)) {
            // A condition annotation whose only '=' are comparisons (==, >=, <=)
            // is one value: @count(Comment.post, status == PUBLISHED).
            singleValue = parameters;
        } else if (LineText.description()
                && NAMED_COMPARISON.matcher(parameters).matches()
                && SEARCHES.contains(annotationName)) {
            // @search(>=, since): a comparison and the name of its property. Read as key=value, the comparison
            // was lost and the field searched by equality. The 3.0 code.
            singleValue = parameters;
        }else if(isOneQuotedValue(parameters)) {
            // One quoted string is one value, whatever it contains: an SQL
            // expression such as @formula("(select ... where u.id = created_by)")
            // must not be split into key=value pairs at its '='. Trimmed, so
            // the quotes are the ends of the value and are stripped as usual.
            singleValue = parameters.trim();
        } else if (!equalsOutsideQuotes(parameters)) {
            // Every '=' is inside a quoted string: @pattern('^(?=.*[0-9]).+$', 'needs a digit')
            // is a value and its message, not key=value pairs (issue 267: the lookahead's
            // '=' split it, and the regular expression became "digit'").
            singleValue = parameters;
        }else {
            // Pattern kvPattern = Pattern.compile("(\\w+)\\s*=\\s*([^,]+)|([^,\\s]+)");
            // Pattern kvPattern = Pattern.compile("(\\w+)\\s*=\\s*\"([^\"]*)\"|(\\w+)\\s*=\\s*([^,\\s]+)");
            // A key is a word - or, in @access only, '*' alone:
            // @access(create=public, *=owner) lost its default to the
            // single-value branch, which another entry then discarded. Every
            // other annotation keeps the 2.x pattern, so what 2.x reads is
            // parsed as it always was. (A "--" comment never comes here: its
            // text is the label as written.)
            Matcher kvMatcher = ("access".equals(annotationName) ? KV_ACCESS : KV).matcher(parameters);

            /*
            while (kvMatcher.find()) {
                if (kvMatcher.group(1) != null) {
                    String key = kvMatcher.group(1);
                    String value = kvMatcher.group(2);
                    value = StringUtils.removeQuotes(value);
                    value = StringUtils.removeDoubleQuotes(value);
                    properties.setProperty(key, value);
                } else if (kvMatcher.group(3) != null) {
                    singleValue = kvMatcher.group(3);
                }
            }
             */

            // The pairs in their order and the values without '=' among them, kept
            // beside the 2.x reading (which keeps neither) for a team's own marker:
            // @ui(menu=sales, order=30, staff) lost staff (issue 273).
            java.util.Map<String, String> pairs = new java.util.LinkedHashMap<String, String>();
            java.util.List<String> bare = new java.util.ArrayList<String>();
            while (kvMatcher.find()) {
                if (kvMatcher.group(1) != null) {
                    String key = kvMatcher.group(1);
                    String value = kvMatcher.group(2) != null ? kvMatcher.group(2) : kvMatcher.group(3);
                    properties.setProperty(key, value);
                    pairs.put(key, value);
                } else if (kvMatcher.group(4) != null) {
                    singleValue = kvMatcher.group(4);
                    bare.add(kvMatcher.group(4));
                }
            }
            if (!properties.isEmpty()) {
                return Annotation.create(annotationName, singleValue, properties)
                        .asWritten(pairs, bare);
            }
        }


        return Annotation.create(annotationName, singleValue, properties);
    }




    /**
     * Parses meta-information about an entity from a map representation.
     *
     * @param entityMap
     * @param type
     * @param mainClassName
     * @return
     */
    protected MetaInfo parseMetaInfoObject(Map<String, Object> entityMap, String type, String mainClassName) {
        if(entityMap ==null)
            entityMap = new HashMap<>();

        Object infoObj = entityMap.get(PROPERTY_INFO);
        Map<String, Annotation> infoAnnotation = getAnnotationObj(infoObj);


        Object metaInfoObj = entityMap.get(PROPERTY_META);
        Map<String, Annotation> metaAnnotation = null;
        if(metaInfoObj==null) {
            metaAnnotation = Annotation.createAnnotationMap();
            if(type!=null)
                metaAnnotation.put("type", Annotation.create("type",type) );
        }else{
            metaAnnotation = getAnnotationObj(metaInfoObj);
        }

        if(mainClassName!=null) {
            metaAnnotation.put("name", Annotation.create("name",mainClassName) );
        }

        String desc = (String) entityMap.get(PROPERTY_DESC);


        return MetaInfo.creat(infoAnnotation, metaAnnotation ,desc);
    }

    /**
     * Extracts annotation objects from various types of inputs.
     *
     * @param metaInfoObj The object containing meta-information which could be a String or a Map.
     * @return A map of annotation names to Annotation objects.
     */
    protected Map<String, Annotation> getAnnotationObj(Object metaInfoObj) {
        Map<String, Annotation> annotationMap = null;
        if(metaInfoObj instanceof String) {
            String line = metaInfoObj.toString();

            if(line!=null && line.trim().length()>0) {
                annotationMap = loadAnnotationMap(line);

                if(line.indexOf("@")!=0) {
                    String[] parts = line.split(" ", 2);

                    annotationMap.put("type", Annotation.create("type", parts[0],null) );
                }
            }



        }
        else if(metaInfoObj instanceof Map) {
            Map<String, String>  propertyMap = (Map) metaInfoObj;
            annotationMap = new HashMap<>();
            for (Map.Entry<String, String> entry : propertyMap.entrySet()) {
                String nm = entry.getKey().toLowerCase(Locale.ROOT);
                try {

                    Annotation annotation = Annotation.create(nm, entry.getValue(), null);
                    annotationMap.put(nm, annotation);
                }catch (ClassCastException cce) {
                    cce.printStackTrace();
                }
            }
        }

        if(annotationMap!=null)
            return annotationMap;

        return null;
    }

    /**
     * The line with a blank before each {@code @env:} and after its name: written against the type,
     * {@code string(20)@env:maskphone}, it was no word of its own and nothing was written for it.
     */
    static String envApart(String line) {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        char quote = 0;
        boolean env = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (Character.isWhitespace(c)) {
                env = false;
            } else if (c == '@' && depth <= 0) {
                boolean starts = line.startsWith("@env:", i);
                if ((starts || env) && i > 0 && !Character.isWhitespace(line.charAt(i - 1))) out.append(' ');
                env = starts;
            }
            out.append(c);
        }
        return out.toString();
    }

    private String replaceEnvVariables(String input) {

        if(modelLoaderContext==null)
            return input;


        StringBuilder result = new StringBuilder();
        // The 2.x generator reads the line as it always did.
        String[] tokens = (BaseFieldType.ruleEngineTypes() ? envApart(input) : input).split(" ", 0);

        for (String token : tokens) {
            if (token.startsWith("@env:")) {
                String key = token.substring(5);
                String val = modelLoaderContext.getConfig("annotations."+key);
                if (val!=null) {
                    result.append(" @").append(val);
                } else {
                    result.append(" ").append(token);
                }
            } else {
                result.append(" ").append(token);
            }
        }

        return result.toString().trim();
    }

    /**
     * Loads a map of annotations from a string that represents multiple annotations.
     *
     * @param fieldLine The string containing annotations.
     * @return A map of annotation names to Annotation objects.
     */
    protected Map<String, Annotation> loadAnnotationMap(String fieldLine) {

        // The text is a description in the 3.0 code, whatever it holds: only what is before it is read (LineText).
        LineText.read(fieldLine);
        String text = LineText.text(fieldLine);
        boolean described = LineText.description();
        fieldLine = replaceEnvVariables(LineText.annotations(fieldLine)) + text;

        boolean chk = false;
        // The "--" text, as written: the label and, after " | ", the description.
        // They are never parsed as annotation parameters - "-- sum = price * qty"
        // or "-- months (1 = the same day, or the last)" is the label whatever
        // it holds, not key=value pairs (issue 345).
        String commentLabel = null;
        String commentDesc = null;
        int p0 = fieldLine.indexOf(" --");
        if (described) {
            p0 = text.isEmpty() ? -1 : fieldLine.length() - text.length();
            chk = text.startsWith("--");
        } else if (p0 < 0) {
            p0 = fieldLine.indexOf("--");
            if(p0!=0) {
                p0 = -1;
            }else{
                chk = true;
            }

        }
        if(p0>=0) {
            String comment =null;
            if(chk)
                comment = fieldLine.substring(p0+2).trim();
            else
                comment = fieldLine.substring(p0+3).trim();
            if (!comment.isEmpty() && (described || comment.indexOf("@") < 0)) {
                fieldLine = fieldLine.substring(0,p0);

                String label = comment;
                String desc = null;
                if(comment.indexOf(" | ")>0) {
                    String[] items = comment.split(" \\| ");
                    if(items.length==2) {
                        label = items[0];
                        desc = items[1];
                    }
                }
                commentLabel = label;
                commentDesc = desc;
            }
        }

        // Pattern pattern = Pattern.compile("@(\\w+)(?:\\((.*?)\\))?");
        // Pattern pattern = Pattern.compile("@(\\w+(?::\\w+)?)(?:\\((.*?)\\))?");
        // Pattern pattern = Pattern.compile("@(\\w+(?::\\w+)?)(?:\\('([^']*?)'\\))?");
        // Pattern pattern = Pattern.compile("@(\\w+(?::\\w+)?)(?:\\(('([^']*?)'|[^()]*?)\\))?");
        // Pattern pattern = Pattern.compile("@(\\w+(?::\\w+)?)(?:\\(([^()]*(?:\\([^)]*\\))?[^()]*)\\))?");

        // Pattern pattern = Pattern.compile("@([\\w:.]+(?::\\w+)?)(?:\\(([^()]*(?:\\([^)]*\\))?[^()]*)\\))?");
        // Pattern pattern = Pattern.compile("@([\\w:.]+)\\s*\\((.*)\\)", Pattern.DOTALL);

        // Pattern pattern = Pattern.compile("@([\\w:.]+(?:[:]\\w+)?)(?:\\((([^()]|\"[^\"]*\")*?)\\))?",Pattern.DOTALL);
        // Parentheses inside the value nest two deep: a regular expression's
        // group in a group, '^((a|b)c)$', is part of it (issue 267).
        Matcher matcher = AnnotationWords.ANNOTATION.matcher(fieldLine);

        Map<String, Annotation> annotationMap = Annotation.createAnnotationMap();
        while (matcher.find()) {
            String annotationName = matcher.group(1);
            String attributeParameters = matcher.group(2);
            int p = annotationName.indexOf(":");
            if(p<0) {
                annotationName = annotationName.toLowerCase(Locale.ROOT);
            }

            Annotation annotation = null;
            if(p>0) {
                String orginAnnotationName = annotationName.substring(p+1);
                String annotationFullTxt = "@"+orginAnnotationName;
                if(attributeParameters!=null && attributeParameters.length()>0) {
                    annotationFullTxt= "@"+orginAnnotationName+"("+attributeParameters+")";

                }
                annotation = Annotation.create(annotationName, annotationFullTxt, null);
            }
            else if (attributeParameters != null && !attributeParameters.isEmpty()) {
                // @label(en="Unit cost", ja=...) the developer wrote: the label in
                // other languages. The "--" text is not on the line any more, so
                // every @label here is one the developer wrote.
                if ("label".equals(annotationName)) {
                    annotation =
                            io.elasticore.base.model.core.LabelTranslations.parse(annotationName, attributeParameters);
                    if (annotation == null && attributeParameters.indexOf('=') >= 0) {
                        ConsoleLog.storeLog(
                                "DSL_WARN",
                                String.format(
                                        "@label(%s): a key=value key is not a language tag (en, ja, pt-BR), so no part of it"
                                                + " is a translation and it is read as before",
                                        attributeParameters));
                    }
                }
                if (annotation == null) annotation = parseParameters(annotationName, attributeParameters);
            } else {
                annotation = Annotation.create(annotationName);

            }
            if (BaseFieldType.ruleEngineTypes()) annotation = AnnotationValues.canonical(annotation);
            Annotation preAnnot = annotationMap.get(annotation.getName());
            if(preAnnot!=null) {
                preAnnot.getSiblings().add(annotation);
            }else {
                annotationMap.put(annotation.getName(), annotation);
            }

        }
        // The "--" text after the annotations written on the line, as the @label
        // and @desc built from it always came: one value each, the whole text.
        addCommentAnnotation(annotationMap, "label", commentLabel);
        addCommentAnnotation(annotationMap, "desc", commentDesc);
        // "@label(en=Unit cost) -- Stueckpreis": the "--" text is the label, the
        // explicit @label its translations - one label, not two.
        Annotation merged = io.elasticore.base.model.core.LabelTranslations.merged(annotationMap.get("label"));
        if (merged != null) annotationMap.put("label", merged);
        return annotationMap;
    }

    /** One annotation of the "--" text: a sibling when the line already has one of that name. */
    private static void addCommentAnnotation(Map<String, Annotation> annotationMap, String name, String text) {
        if (text == null || text.isEmpty()) return;
        Annotation annotation = Annotation.create(name, text, null);
        Annotation preAnnot = annotationMap.get(name);
        if (preAnnot != null) {
            preAnnot.getSiblings().add(annotation);
        } else {
            annotationMap.put(name, annotation);
        }
    }

    /**
     * Parses a single field line to extract field information and annotations.
     *
     * @param fieldNm The name of the field.
     * @param fieldLine The string representation of the field and its annotations.
     * @return A Field object populated with the parsed information.
     */
    protected Field parseFieldLine(String fieldNm, String fieldLine) {
        return parseFieldLine(fieldNm, fieldLine, null);
    }

    /**
     * Parses a single field line to extract field information and annotations.
     *
     * @param fieldNm The name of the field.
     * @param fieldLine The string representation of the field and its annotations.
     * @param metaInfo MetaInfo
     * @return A Field object populated with the parsed information.
     */
    protected Field parseFieldLine(String fieldNm, String fieldLine ,MetaInfo metaInfo) {
        if("--".equals(fieldLine)) {
            fieldLine = "undefined @disable";
        }

        // for comment
        /*
        int p0 = fieldLine.indexOf(" --");
        if(p0>0) {
            String comment = fieldLine.substring(p0+3).trim();
            if(!comment.isEmpty()) {
                fieldLine = fieldLine.substring(0,p0);
                fieldLine = fieldLine +" @label("+comment+")";
            }
        }

         */


        String[] parts = fieldLine.split(" ", 2);
        String type = parts[0];
        fieldLine = parts.length > 1 ? parts[1] : "";



        // for require
        int p =type.indexOf("!");
        if(p>0) {
            type = type.replace("!", "");
            fieldLine = "@notnull "+ fieldLine;
        }
        // for length and BigDecimal precision/scale
        int p2 =type.indexOf("(");
        if(p2>0) {
            String lenInfo = type.substring(p2);
            String baseType = type.substring(0,p2);
            
            // Handle BigDecimal/decimal types differently - preserve full type string
            if ("bigdecimal".equalsIgnoreCase(baseType) || "decimal".equalsIgnoreCase(baseType) || "biginteger".equalsIgnoreCase(baseType)
                    || "money".equalsIgnoreCase(baseType)) {
                // Keep the full type string with precision/scale for BigDecimal types
                // Don't split it into separate parts
                // type remains as "bigdecimal(15,2)" or "decimal(15,2)"
            } else {
                // For other types, use the original length logic
                type = baseType;
                fieldLine = "@length"+lenInfo +" "+fieldLine;
            }
        }

        if("longtext".equals(type)) {
            type="string";
            fieldLine = "@longtext "+fieldLine;
        }
        else if("text".equals(type)) {
            type="string";
            fieldLine = "@text "+fieldLine;
        }
        // Markup from a rich-text editor: a long text, cleaned before it is
        // saved (@safe) - the 3.0 code's HtmlRules (issue 183).
        else if ("html".equals(type)) {
            type = "string";
            fieldLine = "@text @html " + fieldLine;
        }
        // Large objects and JSON: a string or bytes, with what the column is.
        else if ("clob".equals(type)) {
            type="string";
            fieldLine = "@lob "+fieldLine;
        }
        else if("blob".equals(type)) {
            type="byte[]";
            fieldLine = "@lob "+fieldLine;
        }
        else if("json".equals(type)) {
            type="string";
            fieldLine = "@columndef(json) "+fieldLine;
        }
        else if("HashMap".equals(type)) {
            type="java.util.HashMap";
        }
        else if("Object".equals(type)) {
            type="java.lang.Object";
        }




        Map<String, Annotation> annotationMap = loadAnnotationMap(fieldLine);
        if (LineText.description()) firstSpelling(annotationMap);

        // Automatically adds the "search" annotation if the "dto" annotation is defined in the entity
        if(metaInfo!=null && metaInfo.hasMetaAnnotation(EntityAnnotation.META_DTO)) {

            //if( !annotationMap.containsKey("s") && !annotationMap.containsKey("searchable")) {
            if(!StringUtils.hasKey(annotationMap, EntityAnnotation.SEARCH)) {

                annotationMap.put(EntityAnnotation.AUTOSEARCH, Annotation.create(EntityAnnotation.AUTOSEARCH));
                String typeNm = type.toLowerCase(java.util.Locale.ROOT);

                if(metaInfo.hasMetaAnnotation(EntityAnnotation.SEARCH)) {

                }
                else if("string".equals(typeNm)) {
                    annotationMap.put("searchable", Annotation.create("searchable"));
                }
                else if("localdate".equals(typeNm) || "localtime".equals(typeNm)  || "localdatetime".equals(typeNm)
                        || "datetime".equals(typeNm)   || "date".equals(typeNm)
                ) {
                    annotationMap.put("searchable", Annotation.create("searchable","between"));
                }
                else {
                    annotationMap.put("searchable", Annotation.create("searchable", "eq"));
                }
            }
        }

        // Populate Field.description from parsed "--" comment annotations so that
        // field.getDescription() returns the comment text uniformly in build-time and runtime
        // loading paths. loadAnnotationMap() converts "-- label" into @label(label) and
        // "-- label | desc" into @label(label) + @desc(desc). Match SchemaCodePublisher's
        // resolution order: prefer @label (always present for "--" comments), fall back to @desc.
        String parsedDesc = null;
        Annotation labelAnno = annotationMap.get("label");
        if (labelAnno != null) parsedDesc = labelAnno.getValue();
        if (parsedDesc == null) {
            Annotation descAnno = annotationMap.get("desc");
            if (descAnno != null) parsedDesc = descAnno.getValue();
        }

        return Field.builder().name(fieldNm)
                .type(type)
                .parentMetaInfo(metaInfo)
                .isPrimaryKey(annotationMap.containsKey("id"))
                .unique(annotationMap.containsKey("unique"))
                .description(parsedDesc)
                .annotationMap(annotationMap).build();

    }

    /**
     * A lower-case word that stands for a whole type: a class of the project's called Decimal is its own, and byte[] is
     * Java's.
     */
    private static final Pattern TYPE_WORD = Pattern.compile("(?<![\\w.])[a-z]++(?![\\w.]|\\s*\\[)");

    /** Words of the DSL that Java has too: alone they are its primitives, as long count() has always been. */
    private static final Set<String> PRIMITIVES =
            new HashSet<>(Arrays.asList("int", "long", "short", "byte", "double", "float", "boolean", "char", "void"));

    private static final Map<String, String> RESULT_WORDS = new HashMap<>();

    static {
        String[][] words = {
            {"string", "String"},
            {"text", "String"},
            {"longtext", "String"},
            {"clob", "String"},
            {"html", "String"},
            {"json", "String"},
            {"blob", "byte[]"},
            {"money", "io.elasticore.springboot3.domain.Money"},
            {"quantity", "io.elasticore.springboot3.domain.Quantity"},
            {"object", "Object"},
            {"integer", "Integer"},
            {"int", "Integer"},
            {"long", "Long"},
            {"short", "Short"},
            {"byte", "Byte"},
            {"double", "Double"},
            {"float", "Float"},
            {"boolean", "Boolean"},
            {"decimal", "java.math.BigDecimal"},
            {"bigdecimal", "java.math.BigDecimal"},
            {"biginteger", "java.math.BigInteger"},
            {"date", "java.time.LocalDate"},
            {"datetime", "java.time.LocalDateTime"},
            {"time", "java.time.LocalTime"},
            {"timestamp", "java.time.Instant"}
        };
        for (String[] word : words) RESULT_WORDS.put(word[0], word[1]);
    }

    /**
     * The result a method declares, its DSL words as Java writes them: {@code string}, {@code List<date>},
     * {@code Map<string, long>}. Written out in full where the file does not import the class.
     */
    static String resultType(String declared) {
        if (declared == null) return null;
        Matcher m = TYPE_WORD.matcher(declared);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            boolean alone = declared.lastIndexOf('<', m.start()) < 0;
            String java = alone && PRIMITIVES.contains(m.group()) ? null : RESULT_WORDS.get(m.group());
            m.appendReplacement(out, Matcher.quoteReplacement(java == null ? m.group() : java));
        }
        return m.appendTail(out).toString();
    }

    private static final Pattern LONG_TEXT = Pattern.compile("(?<![\\w.])(text|longtext|clob|html|json)(?![\\w.])");

    /** Whether a declared result is a long text, alone or in a list: resultType writes it String, as a short one. */
    static boolean isLongText(String declared) {
        return declared != null && LONG_TEXT.matcher(declared).find();
    }

    /**
     * The words of a field with more than one spelling, the one the rules of the 3.0 code ask for first. Not
     * {@code @nn} and {@code @required}: on a relation held by its id they would make its column NOT NULL, which the
     * build says instead (IdReferences). Nor {@code @db}, which a document does not read as {@code @column}.
     */
    private static final String[][] SPELLINGS = {
        {"id", "pk"},
        {"search", "searchable", "s", "srch", "filter"},
        {"dtype", "dtotype", "dto"},
        {"joinby", "joinfield"},
        {"readonly", "noinput"},
        {"writeonly", "nooutput"}
    };

    /**
     * Gives a field the first spelling of each word beside the one its line has: a rule that asks for {@code @id} alone
     * finds a {@code @pk}. For the 3.0 code only - the code 2.x generates reads each spelling where 2.x did.
     */
    private static void firstSpelling(Map<String, Annotation> annotations) {
        for (String[] word : SPELLINGS) {
            for (String spelling : word) {
                Annotation written = annotations.get(spelling);
                if (written == null) continue;
                annotations.putIfAbsent(word[0], written);
                break;
            }
        }
    }

    /** A query of the DSL, and where it is written. */
    private static final class Query {
        final SqlQueryInfo info;
        final String name;
        final File file;
        final String[] keys;

        Query(SqlQueryInfo info, String name, File file, String[] keys) {
            this.info = info;
            this.name = name;
            this.file = file;
            this.keys = keys;
        }
    }

    /** The file being read. */
    private File file;

    private final List<Query> queries = new ArrayList<>();

    private final List<String[]> refusedQueries = new ArrayList<>();

    /** The file whose content is loaded next. */
    protected void reading(FileSource source) {
        file = source == null || source.getFilepath() == null ? null : new File(source.getFilepath());
    }

    /** Keeps a query until the entities are loaded: Club.names, and the keys to it: repository, Club, methods, 0. */
    protected void keepQuery(SqlQueryInfo info, String name, String... keys) {
        queries.add(new Query(info, name, file, keys));
    }

    /** Looks up the entity each query reads, now that all of them are loaded. */
    protected void completeQueries(ModelLoaderContext ctx) {
        for (Query q : queries) {
            String unknown = q.info.initialize(ctx, ctx.getEntityItems().findByName(q.keys[1]));
            if (unknown == null) continue;
            String near = nearest(unknown, ctx.getEntityItems().getItemList());
            refusedQueries.add(new String[] {
                q.file == null ? ctx.getDomainId() : DslLocations.place(q.file, q.keys),
                q.name + ": its query reads " + unknown + ", and the domain has no entity of that name - "
                        + (near == null ? "write the name of one" : "did you mean " + near + "?")
            });
        }
    }

    /** The queries of an entity the domain does not have, each its place and why. */
    List<String[]> refusedQueries() {
        return refusedQueries;
    }

    /** The one entity called nearly so, or null. */
    private static String nearest(String word, List<Entity> entities) {
        String near = null;
        int best = word.length() <= 4 ? 2 : 3;
        for (Entity entity : entities) {
            String name = entity.getIdentity().getName();
            int distance = AnnotationWords.distance(word, name);
            if (distance > best) continue;
            // Two of the same distance are no evidence for either.
            near = distance == best ? null : name;
            best = distance;
        }
        return near;
    }

    /**
     * Placeholder method for completing the load process.
     * Override this method in subclasses to implement specific finalization steps if needed.
     */
    public void completeLoad() {
        // This method can be overridden to perform final steps after loading is complete
    }

}
