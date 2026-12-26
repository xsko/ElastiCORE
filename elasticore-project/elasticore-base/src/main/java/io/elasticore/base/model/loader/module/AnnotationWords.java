package io.elasticore.base.model.loader.module;

import io.elasticore.base.Version;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words after '@' that ElastiCORE reads on an entity or DTO line, and the
 * warning for one it does not (issue 399): "@serch(like)" or "@requird" used
 * to be dropped without a word, and validation passed.
 *
 * Known is what the loaders, the 2.x publishers and the rule engine read -
 * names and aliases alike, since a project may write any of them - and, for
 * one domain, the names its env.yml annotations: setting declares. Never
 * warned about: a name with ':' or '.', which is written through to the code
 * or reads a property ({@code @jpa:Version}, {@code @dto:a.b.Mask(...)}, {@code @entity:Convert},
 * {@code @env:maskphone}, {@code @rollup.target}); a word in the "--" text, which LineText looks at; an '@' inside a
 * word (an e-mail address). A project that adds rule sets of its own reads
 * words ElastiCORE cannot know (a team marker such as @secret), so its words
 * are not checked at all.
 */
public final class AnnotationWords {

    private AnnotationWords() {}

    /**
     * Every annotation name ElastiCORE reads on a line of the DSL, lowercased as the loader stores it - names and
     * aliases alike - with where it is read, an example for one that says nothing without a value, and the parameters
     * it takes by name. WordPlaces says what a line has beyond that. A word added to a hasDsl / hasAnnotation /
     * getMetaAnnotationValue (or any other reader) must be added here too; AnnotationWordsTest checks the main sources
     * for it, and SilentWordsTest tries each word at its places.
     *
     * The places: E the meta line of an entity, F a field of it; D the meta line of a DTO, T a field of it and a
     * parameter of a command; S the meta line of a search DTO, Q a field of it; N the meta line of an enumeration, C a
     * field of it; P the meta line of a port, M that of a method, A a parameter of the method; * all of them. The
     * parameters: none for "", any for "..." - a word that takes the developer's own names, or says itself which it takes.
     *
     * A word without a place is none of the DSL's. The third column says what to write instead, or "-": a mark the
     * generator makes for itself. "0" there: the word takes no value.
     *
     * The fifth column, where there is one, names the stores and the language that do not read the word ("MongoDB F": a
     * field's), and the sixth what to write there.
     */
    private static final String[][] WORDS = {
        {"abstract", "EDS", "", ""},
        {"access", "EFOLDTSQ", "@access(admin)", "..."},
        {"aggregate", "E", "", ""},
        {"api", "", "", ""},
        {"audited", "E", "0", "", "MongoDB"},
        {"auth", "P", "@auth(\"token\")", ""},
        {"authorization", "P", "@authorization(\"token\")", ""},
        {"autogen", "", "-", ""},
        {"autoincrement", "F", "0", "", "JPA", "@sequence"},
        {"autorelation", "", "-", ""},
        {"autosearch", "", "-", ""},
        {"behavior", "EFOT", "0", ""},
        {"bidxdigits", "", "-", ""},
        {"bidxof", "", "-", ""},
        {"body", "A", "", ""},
        {"calcrequired", "", "", ""},
        {"cascade", "OL", "", ""},
        {"cascade_field", "", "-", ""},
        {"chkdelete", "", "", ""},
        {"client", "P", "", ""},
        {"code", "C", "", ""},
        {"col", "FOL", "@col(order_no)", "name, length, unique, nullable", "JPA L, MyBatis L"},
        {"column", "FOL", "@column(order_no)", "name, length, unique, nullable", "JPA L, MyBatis L"},
        {"columndef", "FOL", "@columnDef('jsonb')", "", "MyBatis, MongoDB"},
        {"columndefinition", "", "@columnDef('jsonb')", ""},
        {"comment", "*", "@comment(text)", ""},
        {"compute", "FOLT", "@compute(price * quantity)", "..."},
        {"contenttype", "MA", "@contentType(application/json)", ""},
        {"count", "FOL", "@count(Comment.post)", "..."},
        {"createdby", "FOL", "0", "", "JPA", "@jpa:org.springframework.data.annotation.CreatedBy"},
        {"createddate", "FOL", "0", "", "JPA", "@jpa:org.springframework.data.annotation.CreatedDate"},
        {"datasource", "P", "@datasource(\"order\")", ""},
        {"db", "FON", "@db(code)", "name, length, unique, nullable", "MongoDB F, MongoDB O", "@column(name)"},
        {"def", "", "@columnDef('jsonb')", ""},
        {"default", "FOLT", "@default(0)", ""},
        {"deferred", "", "-", ""},
        {"delete", "M", "@delete(\"/path\")", ""},
        {"deleted", "FOL", "0", ""},
        {"deletemapping", "M", "@deleteMapping(\"/path\")", ""},
        {"desc", "*", "@desc(text)", ""},
        {"description", "*", "@description(text)", ""},
        {"disable", "", "-", ""},
        {"discrim", "", "@discriminator", ""},
        {"discriminator", "FOL", "", "", "MongoDB"},
        {"dto", "EFOLT", "", ""},
        {"dtotype", "EFOLTQ", "@dtoType(OrderDTO)", ""},
        {"dtype", "FOLTQ", "@dtype(OrderDTO)", ""},
        {"dynamicinsert", "E", "0", "", "MyBatis, MongoDB"},
        {"dynamicupdate", "E", "", ""},
        {"editable", "EFOL", "0", ""},
        {"email", "FT", "0", ""},
        {"embeddable", "EDS", "0", ""},
        {"embedded", "FOL", "", "prefix"},
        {"encrypt", "FOL", "", "..."},
        {"entity", "", "", ""},
        {"event", "E", "@event(Paid)", "..."},
        {"example", "FTQ", "@example(A1)", ""},
        {"expose", "EDS", "", "..."},
        {"extend", "EDS", "@extend(AuditEntity)", ""},
        {"factory", "E", "@factory(place)", ""},
        {"fetch", "OL", "@fetch(EAGER)", ""},
        {"fetchjoin", "FOL", "0", ""},
        {"filter", "FQ", "", ""},
        {"fk", "FOL", "@fk(Board)", ""},
        {"fn", "", "", ""},
        {"forceupdate", "FT", "0", ""},
        {"foreignkey", "FOL", "@foreignKey(Board)", ""},
        {"format", "FTQ", "@format(yyyy-MM-dd)", ""},
        {"formula", "FOL", "@formula(\"price * quantity\")", ""},
        {"function", "", "", ""},
        {"future", "FT", "0", ""},
        {"futureorpresent", "FT", "0", ""},
        {"generated", "", "@sequence", ""},
        {"genid", "F", "", ""},
        {"get", "M", "@get(\"/path\")", ""},
        {"getmapping", "M", "@getMapping(\"/path\")", ""},
        {"grpc", "D", "0", ""},
        {"html", "FOL", "0", ""},
        {"httpendpoint", "M", "@HttpEndpoint(url=\"/path\", method=\"POST\")", "url, method, contentType"},
        {"id", "FOLT", "0", ""},
        {"identity", "F", "0", ""},
        {"idof", "", "-", ""},
        {"idref", "", "-", ""},
        {"idx", "", "@Index(name=\"ix\", columnList=\"a,b\")", ""},
        {"ignore", "FOLT", "0", ""},
        {"immutable", "E", "", "", "MyBatis, MongoDB"},
        {"implements", "D", "@implements(com.acme.Marked)", ""},
        {"includejson", "", "", ""},
        {"includenull", "D", "0", ""},
        {"index", "E", "@Index(name=\"ix\", columnList=\"a,b\")", "name, columnList, unique"},
        {"invariant", "E", "@invariant(total > 0, 'message')", "..."},
        {"jdbctype", "FOL", "@jdbcType('JSON')", "", "MyBatis, MongoDB"},
        {"join", "FOL", "@join('bigint')", "", "MyBatis, MongoDB"},
        {"joinby", "FOL", "@joinBy(customerId)", ""},
        {"joinfield", "FOL", "@joinField(customerId)", ""},
        {"joinkey", "", "-", ""},
        {"json", "FLTN", "@json(user_name)", ""},
        {"jsondeserialize", "", "@dto:com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = X.class)", ""},
        {"jsonignore", "FOLT", "0", ""},
        {"jsoninclude", "", "", ""},
        {"jsonproperty", "FT", "@jsonProperty(user_name)", ""},
        {"jsonserialize", "", "@dto:com.fasterxml.jackson.databind.annotation.JsonSerialize(using = X.class)", ""},
        {"jsonview", "ED", "", ""},
        {"kind", "", "", ""},
        {"label", "*", "", "..."},
        {"lastmodifiedby", "FOL", "0", "", "JPA", "@jpa:org.springframework.data.annotation.LastModifiedBy"},
        {"lastmodifieddate", "FOL", "0", "", "JPA", "@jpa:org.springframework.data.annotation.LastModifiedDate"},
        {"len", "FTQ", "@len(30)", "min, max"},
        {"length", "FTQ", "@length(30)", "min, max"},
        {"lob", "F", "0", ""},
        {"login", "F", "0", ""},
        {"longtext", "F", "0", ""},
        {"manytomany", "FOLTQ", "", "mappedBy"},
        {"manytoone", "FOTQ", "", ""},
        {"mapped", "", "@OneToMany(mappedBy=\"order\")", ""},
        {"mappedby", "", "@OneToMany(mappedBy=\"order\")", ""},
        {"mapping", "", "@table(name)", ""},
        {"max", "FOT", "@max(9)", ""},
        {"maxsize", "FLTQ", "@maxsize(9)", ""},
        {"maxval", "FOT", "@maxval(9)", ""},
        {"maxvalue", "FOT", "@maxvalue(9)", ""},
        {"min", "FOT", "@min(1)", ""},
        {"minsize", "FLTQ", "@minsize(1)", ""},
        {"minval", "FOT", "@minval(1)", ""},
        {"minvalue", "FOT", "@minvalue(1)", ""},
        {"name", "", "", ""},
        {"native", "", "query: below the method", ""},
        {"nn", "FOLTQ", "0", ""},
        {"noinput", "FOLT", "0", ""},
        {"nooutput", "FOLT", "0", ""},
        {"notaudited", "FOL", "0", "", "MongoDB"},
        {"notblank", "FOT", "0", ""},
        {"notnull", "FOLTQ", "0", ""},
        {"objectref", "O", "0", ""},
        {"ondelete", "FOL", "@onDelete(cascade)", ""},
        {"onetomany", "FOLTQ", "", "mappedBy"},
        {"onetoone", "FOTQ", "", "mappedBy"},
        {"orphanremoval", "", "@cascade", ""},
        {"owner", "E", "@owner(customerId)", ""},
        {"pageable", "E", "", ""},
        {"password", "FOLT", "0", ""},
        {"patch", "", "@HttpEndpoint(url=\"/path\", method=\"PATCH\")", ""},
        {"past", "FT", "0", ""},
        {"pastorpresent", "FT", "0", ""},
        {"pattern", "FTQ", "@pattern('^[0-9]+$', 'message')", "regexp, message"},
        {"pk", "FOLT", "0", ""},
        {"plain", "FOL", "@plain(contentText)", ""},
        {"post", "M", "@post(\"/path\")", ""},
        {"postmapping", "M", "@postMapping(\"/path\")", ""},
        {"prim", "FT", "0", "", "Kotlin"},
        {"primitive", "FT", "0", "", "Kotlin"},
        {"proto", "D", "0", ""},
        {"protobug", "D", "0", ""},
        {"put", "M", "@put(\"/path\")", ""},
        {"putmapping", "M", "@putMapping(\"/path\")", ""},
        {"query", "", "query: below the method", ""},
        {"readlate", "", "-", ""},
        {"readonly", "EFOLT", "0", ""},
        {"ref", "FTQ", "@ref(customer.name)", ""},
        {"reference", "", "@ref(customer.name)", ""},
        {"refresh", "", "", ""},
        {"repository", "E", "0", ""},
        {"required", "FOLTQ", "0", ""},
        {"restexclude", "E", "@restExclude(update)", ""},
        {"role", "F", "0", ""},
        {"rolldown", "", "", ""},
        {"rollup", "E", "", "entity, target, discriminator, value, type", "MongoDB"},
        {"rolluptarget", "", "-", ""},
        {"root", "E", "0", ""},
        {"runtime", "", "", ""},
        {"s", "FQ", "", ""},
        {"safe", "FOL", "", ""},
        {"schema", "E", "@schema(sales)", ""},
        {"search", "FOQ", "", "..."},
        {"searchable", "FDSQ", "", "entity, pageSize, pageable"},
        {"searchbypass", "FOLQ", "0", ""},
        {"searchflag", "FOLQ", "", ""},
        {"searchresult", "DE", "", "entity"},
        {"sensitive", "FOL", "0", ""},
        {"sequence", "FOL", "", ""},
        {"server", "P", "0", ""},
        {"service", "ED", "", "..."},
        {"signin", "E", "", "..."},
        {"size", "FTQ", "@size(max=30)", "min, max"},
        {"snapshot", "FOLT", "@snapshot(product.price)", ""},
        {"sort", "ES", "@sort(name+)", ""},
        {"specification", "E", "", "..."},
        {"sqlsource", "", "-", ""},
        {"srch", "FQ", "", ""},
        {"stamp", "FOLT", "@stamp(SHIPPED)", ""},
        {"statefield", "", "-", ""},
        {"staticvalues", "", "staticValues: below the entity", ""},
        {"table", "E", "@table(orders)", ""},
        {"target", "", "", ""},
        {"tbl", "", "@table(name)", ""},
        {"template", "DS", "@template(Order)", ""},
        {"terms", "EF", "@terms(revenue)", ""},
        {"text", "F", "0", ""},
        {"timeout", "P", "@timeout(connect=3000, read=15000)", "connect, read, write, response"},
        {"transient", "FOL", "0", ""},
        {"type", "", "", ""},
        {"unique", "FOL", "", ""},
        {"updatable", "FO", "@updatable(false)", "", "MongoDB F"},
        {"url", "P", "@url(\"https://api.example.com\")", ""},
        {"version", "", "@jpa:Version", ""},
        {"view", "FOLT", "@view(read)", ""},
        {"writeonly", "FOLT", "0", ""},
        {"writeonlyshadow", "", "-", ""}
    };

    /** The words of the table, by name. */
    private static final Map<String, String[]> ROWS = rows();

    private static Map<String, String[]> rows() {
        Map<String, String[]> out = new TreeMap<String, String[]>();
        for (String[] row : WORDS) out.put(row[0], row);
        return Collections.unmodifiableMap(out);
    }

    /** Every name of the table. */
    static final Set<String> KNOWN = ROWS.keySet();

    /** The row of a word, null for one the table does not have. */
    static String[] row(String word) {
        return ROWS.get(word.toLowerCase(Locale.ROOT));
    }

    /**
     * What is said of a word where the fifth column leaves it out - "is not read over MongoDB" - with what to write
     * there, when the sixth has it; null where it is read.
     *
     * @param place the letter of the place
     * @param over  the store and the language of the run: JPA, MyBatis or MongoDB; Java or Kotlin
     */
    static String missingOver(String[] row, String place, Collection<String> over) {
        if (row.length < 5) return null;
        for (String each : row[4].split(", ")) {
            int at = each.indexOf(' ');
            if (at > 0 && !each.substring(at + 1).contains(place)) continue;
            String left = at > 0 ? each.substring(0, at) : each;
            if (!over.contains(left)) continue;
            return "is not read " + ("Kotlin".equals(left) ? "in " : "over ") + left
                    + ("L".equals(place) && at > 0 ? " on a collection of entities" : "")
                    + (row.length > 5 ? "; write " + row[5] : "");
        }
        return null;
    }

    /**
     * What to write instead of @relation(mappedBy=...), named in place of a guess.
     * It is how schema.yml describes a relation, and the annotation and DSL guides
     * used to show it as a DSL annotation: a project that copied it believes it set
     * mappedBy, while the field stayed what it is without it. mappedBy is written on
     * the relation itself - @OneToMany for a collection, @OneToOne for one entity.
     */
    static String relationInstead(String line) {
        // As the loader reads a type name: List in any case.
        String type = line == null ? "" : line.trim().toLowerCase(Locale.ROOT);
        return type.startsWith("list<") || type.startsWith("set<")
                ? "OneToMany(mappedBy=...)"
                : "OneToOne(mappedBy=...)";
    }

    /** An annotation and its brackets, as the loader reads them (AbstractModelLoader.loadAnnotationMap). */
    static final Pattern ANNOTATION = Pattern.compile(
            "@([\\w:.]+(?:[:]\\w+)?)(?:\\((([^()]*|\\((?:[^()]|\\([^()]*\\))*\\)|\"[^\"]*\")*?)\\))?", Pattern.DOTALL);

    /** A class name: a word with a dot in it, which is how a project names a rule set of its own. */
    private static final Pattern CLASS_NAME = Pattern.compile("[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)+");

    /**
     * The words after '@' written on a line, as written, that are to be checked:
     * before the "--" text, at the start or after a non-word character, without
     * ':' or '.'.
     */
    static List<String> written(String line) {
        List<String> out = new ArrayList<String>();
        if (line == null) return out;
        String text = line;
        int comment = text.indexOf(" --");
        if (comment < 0 && text.startsWith("--")) comment = 0;
        if (comment >= 0) text = text.substring(0, comment);
        Matcher m = ANNOTATION.matcher(text);
        while (m.find()) {
            String name = m.group(1);
            if (m.start() > 0) {
                char before = text.charAt(m.start() - 1);
                if (Character.isLetterOrDigit(before) || before == '_') continue;
            }
            if (name.indexOf(':') >= 0 || name.indexOf('.') >= 0) continue;
            out.add(name);
        }
        return out;
    }

    /**
     * The annotations written on a line, before the "--" text, whose '(' is not closed (issue 449). The
     * brackets are optional to {@link #ANNOTATION}: with no ')' that closes them the bare name matches,
     * and the arguments after its '(' are not read. A '(' or ')' inside a quoted value the loader reads
     * (issue 267) closes nothing early and is not one.
     */
    static List<String> unclosed(String line) {
        List<String> out = new ArrayList<String>();
        if (line == null) return out;
        String text = line;
        int comment = text.indexOf(" --");
        if (comment < 0 && text.startsWith("--")) comment = 0;
        if (comment >= 0) text = text.substring(0, comment);
        Matcher m = ANNOTATION.matcher(text);
        while (m.find()) {
            if (m.end() == m.end(1) && m.end() < text.length() && text.charAt(m.end()) == '(') out.add(m.group(1));
        }
        return out;
    }

    /** The warnings for the annotations of a line whose '(' is not closed; empty when there are none. */
    static List<String> unclosedWarnings(String domain, String where, String line) {
        List<String> out = new ArrayList<String>();
        for (String name : unclosed(line)) {
            out.add(String.format("[%s] %s: @%s( is not closed - its arguments are not read", domain, where, name));
        }
        return out;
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

    /** What a length whose '(' is not closed is said with. */
    private static final String LENGTH_NOT_CLOSED = " is not closed - the length is not read";

    /**
     * The warning for the type a field line starts with when the loader reads it otherwise than it is
     * written (issue 480); null when there is none. The loader takes a '!' anywhere in the type as
     * "required" and removes it, and reads the brackets of any type but a decimal as the length, so
     * "string(!00)" - shift held on the 1 - was a required string of length 0, a field that takes no value.
     * Said for a '!' before the end of the type; a length that is not a whole number above 0, or whose
     * '(' is not closed; a decimal, bigdecimal or money whose brackets are not p.s or p,s, which is no
     * type; a space inside the brackets, where the type ends (decimal(10, 2)); an annotation against a
     * decimal, which the loader keeps in the type (decimal(10.2)@min(0)). Not said for the forms the guides
     * write - string(30)!, decimal(10.2), money(14.2)! - nor for a length written as @length's own
     * arguments, string(min=2, max=30), nor for an annotation against a length, string(30)!@id, which the
     * loader reads as the annotation it is.
     *
     * @param domain the domain, as the warning names it
     * @param where  the entity or DTO and the field ("Product.memo")
     * @param line   the field line as written
     */
    static String typeWarning(String domain, String where, String line) {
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
        String at = "[" + domain + "] " + where + ": ";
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
        return problem == null ? null : at + problem;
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
            // string(20)[]: the length is read, and the array is not.
            if (bare.endsWith("[]"))
                return bare + " - an array takes no length, and this is read as one " + base + "(" + inside
                        + "): write " + base + "[]";
            if (n > 0 && n <= Integer.MAX_VALUE) return null;
        }
        return bare + " - a length is a whole number above 0, as in " + base + "(30)";
    }

    /** A line without its "--" text. */
    static String beforeText(String line) {
        int comment = LineText.at(line);
        return comment >= 0 ? line.substring(0, comment) : line;
    }

    /** The names a domain's env.yml annotations: setting declares, lowercased. */
    static Set<String> declared(Map<String, Object> config) {
        Set<String> out = new HashSet<String>();
        Object annotations = config == null ? null : config.get("annotations");
        if (annotations instanceof Map) {
            for (Object key : ((Map<?, ?>) annotations).keySet()) {
                if (key != null) out.add(String.valueOf(key).toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    /**
     * Whether the project adds rule sets of its own - a class name in the
     * domain's publisher.rules or in the build's rule properties. Its rules may
     * read any word, so none is checked.
     */
    public static boolean teamRules(Map<String, Object> config) {
        Object publisher = config == null ? null : config.get("publisher");
        Object rules = publisher instanceof Map ? ((Map<?, ?>) publisher).get("rules") : null;
        if (rules != null && CLASS_NAME.matcher(String.valueOf(rules)).find()) return true;
        for (String key : new String[] {
            io.elasticore.base.model.pub.rules.RulesConfig.PROP_RULES,
            io.elasticore.base.model.pub.rules.RulesConfig.PROP_RULES_ADD
        }) {
            String value = System.getProperty(key);
            if (value != null && CLASS_NAME.matcher(value).find()) return true;
        }
        return false;
    }

    /**
     * The warnings for the words of a line ElastiCORE does not read; empty when
     * there are none.
     *
     * @param domain   the domain, as the warning names it
     * @param where    the entity or DTO and the field ("Category.name"), or the meta line ("Category meta")
     * @param line     the line as written
     * @param declared the names env.yml declares for the domain
     */
    static List<String> warnings(String domain, String where, String line, Set<String> declared) {
        List<String> out = new ArrayList<String>();
        for (String word : written(line)) {
            String key = word.toLowerCase(Locale.ROOT);
            if (KNOWN.contains(key) || (declared != null && declared.contains(key))) continue;
            out.add(String.format("[%s] %s: %s", domain, where, unknown(word, line)));
        }
        return out;
    }

    /** The sentence for a word the table does not have, on a line. */
    static String unknown(String word, String line) {
        String key = word.toLowerCase(Locale.ROOT);
        String close = "relation".equals(key) ? relationInstead(line) : suggestion(key);
        return String.format(
                "@%s is not an annotation ElastiCORE reads%s"
                        + " (this is ElastiCORE %s; a word of a newer release needs that release)",
                word, close == null ? "; it is ignored" : " - did you mean @" + close + "?", Version.getVersion());
    }

    /**
     * The one known name close to a word, or null: the smallest edit distance
     * (a letter added, left out, changed or two swapped), at most 1 for a word of
     * four letters or less and 2 for a longer one, held by exactly one name. A
     * longer word is not matched with an abbreviation (srch, len): "serch" means search.
     */
    static String suggestion(String word) {
        String w = word.toLowerCase(Locale.ROOT);
        int limit = w.length() <= 4 ? 1 : 2;
        int best = limit + 1;
        List<String> at = new ArrayList<String>();
        for (String known : KNOWN) {
            // Nor with a name of one or two letters (s, nn, db): a short word near it is no evidence.
            if (known.length() <= 2 || (w.length() >= 5 && known.length() < 5)) continue;
            // Nor with one that is no word of the DSL.
            if (row(known)[1].isEmpty()) continue;
            if (Math.abs(known.length() - w.length()) > limit) continue;
            int d = distance(w, known);
            if (d < best) {
                best = d;
                at.clear();
                at.add(known);
            } else if (d == best) {
                at.add(known);
            }
        }
        return best <= limit && at.size() == 1 ? at.get(0) : null;
    }

    /** The optimal string alignment distance: insertions, deletions, substitutions and adjacent swaps. */
    public static int distance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }
}
