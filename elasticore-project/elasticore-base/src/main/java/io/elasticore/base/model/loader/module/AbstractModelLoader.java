package io.elasticore.base.model.loader.module;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.Items;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.ModelLoaderContext;
import io.elasticore.base.util.ConsoleLog;
import io.elasticore.base.util.StringUtils;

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
            unclosed.clear();
            Field f = parseFieldLine(fieldNm, fieldPropery, metaInfo);
            if (entityName != null) {
                sayUnclosed(entityName + "." + fieldNm);
                sayType(entityName + "." + fieldNm, fieldPropery);
            }

            if (entityName != null && !isValidFieldName(f.getName())) {
                ConsoleLog.storeLog("FIELD_NM_ERR", entityName + "." + fieldNm);
            }

            // DSL validation: check for common field definition mistakes
            if (entityName != null && fieldPropery != null) {
                validateFieldDsl(entityName, fieldNm, fieldPropery, f);
            }

            items.addItem(f);
        });

        return items;
    }

    /** The annotations of the line loadAnnotationMap read last whose '(' is not closed (issue 449). */
    private final List<String> unclosed = new ArrayList<String>();

    /**
     * An annotation whose '(' is not closed - "@length(min=2 -- name" - is read
     * without its arguments (issue 449): the minimum was lost without a word.
     * Said by the 3.0 rule engine only, as the length warning below: the 2.x
     * annotation processor and extractor fail the build on any DSL warning, and
     * this DSL built there. Said once, however many loaders read the line.
     *
     * @param where the entity or DTO and the field ("Product.name"), or "Product meta"
     */
    protected void sayUnclosed(String where) {
        if (unclosed.isEmpty() || !io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes()) return;
        String domain = modelLoaderContext == null ? null : modelLoaderContext.getDomainId();
        List<String> stored = ConsoleLog.storedLogs("DSL_WARN");
        for (String name : unclosed) {
            String warning = String.format(
                    "%s%s: @%s( is not closed - its arguments are not read",
                    domain == null ? "" : "[" + domain + "] ", where, name);
            if (stored.contains(warning)) continue;
            ConsoleLog.storeLog("DSL_WARN", warning);
            stored.add(warning);
        }
        unclosed.clear();
    }

    /**
     * A meta: line as written - before the DTO loader rewrites an entity's @expose into the words it
     * stands for - with an annotation whose '(' is not closed (issue 449).
     *
     * @param name the entity or DTO
     * @param meta the meta: line
     */
    protected void checkUnclosedMeta(String name, Object meta) {
        if (name == null || !(meta instanceof String)) return;
        String line = (String) meta;
        int comment = line.indexOf(" --");
        if (comment >= 0) line = line.substring(0, comment);
        unclosed.clear();
        Matcher m = ANNOTATION.matcher(line);
        while (m.find()) {
            if (opens(m, line)) unclosed.add(m.group(1));
        }
        sayUnclosed(name + " meta");
    }

    /** An annotation and its brackets, as loadAnnotationMap reads them. */
    private static final Pattern ANNOTATION = Pattern.compile(
            "@([\\w:.]+(?:[:]\\w+)?)(?:\\((([^()]*|\\((?:[^()]|\\([^()]*\\))*\\)|\"[^\"]*\")*?)\\))?", Pattern.DOTALL);

    /**
     * Whether the annotation matched opens a bracket it does not close: the brackets are optional, so
     * with no ')' that closes them the bare name matches and the arguments after its '(' are not read.
     */
    private static boolean opens(Matcher m, String line) {
        return m.end() == m.end(1) && m.end() < line.length() && line.charAt(m.end()) == '(';
    }

    /**
     * A type that does not read as it looks (issue 480): string(!00) was a required string of length 0.
     * Said as an unclosed annotation is: by the 3.0 rule engine only, once.
     *
     * @param where the entity or DTO and the field ("Product.memo")
     * @param line  the field line as written
     */
    protected void sayType(String where, Object line) {
        if (!(line instanceof String) || !io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes()) return;
        String domain = modelLoaderContext == null ? null : modelLoaderContext.getDomainId();
        String warning = typeWarning(domain, where, (String) line);
        if (warning == null || ConsoleLog.storedLogs("DSL_WARN").contains(warning)) return;
        ConsoleLog.storeLog("DSL_WARN", warning);
    }

    /** The types whose brackets are a precision and scale, which the loader keeps whole as the type. */
    private static final Pattern PRECISION_TYPE = Pattern.compile("decimal|bigdecimal|money", Pattern.CASE_INSENSITIVE);

    /** A precision and scale as TypeInfo reads them: decimal(10.2), bigdecimal(15,2), money(14.2). */
    private static final Pattern PRECISION = Pattern.compile(
            "(?:decimal|bigdecimal|money)\\s*\\(\\s*\\d+\\s*[.,]\\s*\\d+\\s*\\)", Pattern.CASE_INSENSITIVE);

    /** A type name whose brackets are a length: string, text, an enum. */
    private static final Pattern TYPE_NAME = Pattern.compile("[A-Za-z_]\\w*");

    /** A space or a tab: the loader ends the type at a space. */
    private static final Pattern SPACE = Pattern.compile("\\s");

    /** What a length whose '(' is not closed is said with - by sayUnclosed here, as the @length( it becomes. */
    private static final String LENGTH_NOT_CLOSED = " is not closed - the length is not read";

    /**
     * The warning for the type a field line starts with when the loader reads it otherwise than it is
     * written (issue 480); null when there is none. parseFieldLine takes a '!' anywhere in the type as
     * "required" and removes it, and reads the brackets of any type but a decimal as the length, so
     * "string(!00)" - shift held on the 1 - was a required string of length 0, a field that takes no value.
     * Said for a '!' before the end of the type; a length that is not a whole number above 0; a decimal,
     * bigdecimal or money whose brackets are not p.s or p,s, or are not closed, which is no type; a space
     * inside the brackets, where the type ends (decimal(10, 2)); an annotation against a decimal, which the
     * loader keeps in the type (decimal(10.2)@min(0)). Not said for the forms the guides write -
     * string(30)!, decimal(10.2), money(14.2)! - nor for a length written as @length's own arguments,
     * string(min=2, max=30), nor for an annotation against a length, string(30)!@id, which the loader reads
     * as the annotation it is. A length whose '(' is not closed, string(100, is said as the @length( it
     * becomes (sayUnclosed).
     *
     * @param domain the domain, as the warning names it; null for none
     * @param where  the entity or DTO and the field ("Product.memo")
     * @param line   the field line as written
     */
    protected static String typeWarning(String domain, String where, String line) {
        if (line == null) return null;
        // As parseFieldLine splits it: the type is the text before the first space ...
        String[] parts = line.split(" ", 2);
        String token = parts[0];
        String rest = parts.length > 1 ? parts[1] : "";
        // ... up to an annotation or a tab written against it outside its brackets: string(30)!@id.
        int end = typeEnd(token);
        String type = token.substring(0, end);
        String after = token.substring(end).trim();
        if (!after.isEmpty()) rest = after + " " + rest;
        // A line that starts with an annotation, or a '!' the loader keeps in the type: an unknown type, said as one.
        if (type.isEmpty() || type.charAt(0) == '!') return null;
        String at = (domain == null ? "" : "[" + domain + "] ") + where + ": ";
        String bare = type.replace("!", "");
        int open = bare.indexOf('(');
        String base = open > 0 ? bare.substring(0, open) : bare;
        boolean precision = PRECISION_TYPE.matcher(base).matches();
        String problem = bracketProblem(bare, rest);
        int bang = type.indexOf('!');
        if (bang >= 0 && bang < type.length() - 1) {
            // The type itself when its brackets read as written (string!(100) -> string(100)!), else an example.
            String example = problem == null || open <= 0 ? bare + "!" : base + (precision ? "(10.2)!" : "(30)!");
            return at + type + " - a ! inside the type is read as \"required\" and taken out; write it last, as in "
                    + example;
        }
        // A length is read up to its ')', and what follows as the annotation it is; a decimal keeps it in the type.
        if (precision && open > 0 && !after.isEmpty()) {
            return at + token + " is not a type - the type ends at a space, as in " + type + " " + after;
        }
        return problem == null || problem.endsWith(LENGTH_NOT_CLOSED) ? null : at + problem;
    }

    /** Where the type ends in the text before the first space: at an '@' or a tab outside its brackets. */
    private static int typeEnd(String token) {
        int depth = 0;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth = Math.max(0, depth - 1);
            } else if (depth == 0 && (c == '@' || Character.isWhitespace(c))) {
                return i;
            }
        }
        return token.length();
    }

    /**
     * Whether a type name that resolves to nothing is one the type warning says under the rule engine - a
     * decimal, bigdecimal or money whose brackets do not read, such as decimal(10, from "decimal(10, 2)" -
     * so the unresolved-type warning does not say the same field a second time (issue 480).
     *
     * @param typeName the type as the loader kept it
     */
    public static boolean saysType(String typeName) {
        int open = typeName == null ? -1 : typeName.indexOf('(');
        return open > 0 && PRECISION_TYPE.matcher(typeName.substring(0, open)).matches();
    }

    /**
     * What is wrong with the brackets of a type, as the warning says it after the field, the type first;
     * null when they are read as written or the type has none.
     *
     * @param bare the type without its '!'
     * @param rest the line after the type
     */
    private static String bracketProblem(String bare, String rest) {
        int open = bare.indexOf('(');
        if (open <= 0) return null;
        String base = bare.substring(0, open);
        boolean precision = PRECISION_TYPE.matcher(base).matches();
        // Kept whole as the type, which TypeInfo reads with p.s or p,s.
        if (precision && PRECISION.matcher(bare).matches()) return null;
        // biginteger(n) is kept whole too, an unresolved type said as one; a generic or a class name is not a length.
        if (!precision
                && ("biginteger".equalsIgnoreCase(base)
                        || !TYPE_NAME.matcher(base).matches())) return null;
        // The brackets as the loader reads them, up to the ')' that closes them on the line.
        String text = "@length" + bare.substring(open) + " " + beforeText(rest);
        Matcher m = ANNOTATION.matcher(text);
        if (!m.lookingAt() || m.end() == m.end(1)) {
            return bare + (precision ? " is not closed - it is not a type" : LENGTH_NOT_CLOSED);
        }
        String inside = m.group(2);
        // @length's own arguments, string(min=2, max=30), are read as written.
        if (!precision && inside.indexOf('=') >= 0) return null;
        if (SPACE.matcher(inside).find()) {
            // decimal(10, 2): the type ends at the space, and a '!' after its ')' is not read.
            boolean later = bare.indexOf(')', open) < 0;
            String bang = later && m.end() < text.length() && text.charAt(m.end()) == '!' ? "!" : "";
            String joined = base + "(" + SPACE.matcher(inside).replaceAll("") + ")";
            String example = bracketProblem(joined, "") == null ? joined : base + (precision ? "(10.2)" : "(30)");
            return (later ? base + "(" + inside + ")" : bare) + bang + " - a type is written without spaces, as in "
                    + example + bang + (bang.isEmpty() ? "" : "; the ! after the space is not read");
        }
        if (precision) {
            return bare + " is not a type - its precision and scale are p.s or p,s, as in " + base + "(10.2)";
        }
        if (inside.matches("[0-9]{1,10}")) {
            long n = Long.parseLong(inside);
            if (n > 0 && n <= Integer.MAX_VALUE) return null;
        }
        return bare + " - a length is a whole number above 0, as in " + base + "(30)";
    }

    /** A line without its "--" text. */
    private static String beforeText(String line) {
        int comment = line.indexOf(" --");
        if (comment < 0 && line.startsWith("--")) comment = 0;
        return comment >= 0 ? line.substring(0, comment) : line;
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

    private String replaceEnvVariables(String input) {

        if(modelLoaderContext==null)
            return input;


        StringBuilder result = new StringBuilder();
        String[] tokens = input.split(" ");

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

        fieldLine = replaceEnvVariables(fieldLine);

        boolean chk = false;
        // The "--" text, as written: the label and, after " | ", the description.
        // They are never parsed as annotation parameters - "-- sum = price * qty"
        // or "-- months (1 = the same day, or the last)" is the label whatever
        // it holds, not key=value pairs (issue 345).
        String commentLabel = null;
        String commentDesc = null;
        int p0 = fieldLine.indexOf(" --");
        if(p0<0) {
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
            if(!comment.isEmpty() && comment.indexOf("@")<0) {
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
        Matcher matcher = ANNOTATION.matcher(fieldLine);

        Map<String, Annotation> annotationMap = Annotation.createAnnotationMap();
        unclosed.clear();
        while (matcher.find()) {
            String annotationName = matcher.group(1);
            if (opens(matcher, fieldLine)) unclosed.add(annotationName);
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


        // Automatically adds the "search" annotation if the "dto" annotation is defined in the entity
        if(metaInfo!=null && metaInfo.hasMetaAnnotation(EntityAnnotation.META_DTO)) {

            //if( !annotationMap.containsKey("s") && !annotationMap.containsKey("searchable")) {
            if(!StringUtils.hasKey(annotationMap, EntityAnnotation.SEARCH)) {

                annotationMap.put(EntityAnnotation.AUTOSEARCH, Annotation.create(EntityAnnotation.AUTOSEARCH));
                String typeNm = type.toLowerCase();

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
     * Placeholder method for completing the load process.
     * Override this method in subclasses to implement specific finalization steps if needed.
     */
    public void completeLoad() {
        // This method can be overridden to perform final steps after loading is complete
    }

}
