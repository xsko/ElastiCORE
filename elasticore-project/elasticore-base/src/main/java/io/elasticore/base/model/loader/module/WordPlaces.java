package io.elasticore.base.model.loader.module;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.loader.DslKeys;
import io.elasticore.base.model.loader.DslLocations;
import io.elasticore.base.model.loader.FileSource;
import io.elasticore.base.model.loader.ModelLoaderContext;
import io.elasticore.base.model.pub.rules.ClassLines;
import io.elasticore.base.util.ConsoleLog;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words of a line that nothing reads there: one that is read at another place (@expose on a field), one that says
 * nothing without a value (@min), a parameter it does not take (@length(minimum=3)), a word of 2.x, a name for the code
 * without the prefix that writes it there. Each was dropped without a word.
 *
 * What is read where stands in one table, AnnotationWords.WORDS. A declaration is said once for each cause, with the
 * fields that have it, at the line of the first. A DTO's field is not said to have what the field of its entity has: the
 * line was copied, and the entity's does it.
 */
public final class WordPlaces {

    /** A file of a domain, as the loader read it. */
    private static final class Source {
        private final String domain;
        private final File file;
        private final Map<?, ?> content;
        /** annotations: of env.yml, what a line takes as @env:name. */
        private final Map<String, String> annotations;

        private final String store;

        Source(String domain, File file, Map<?, ?> content, Map<String, String> annotations, String store) {
            this.domain = domain;
            this.file = file;
            this.content = content;
            this.annotations = annotations;
            this.store = store;
        }
    }

    /** A line with words: its place in the table, what a warning calls it, and the keys that lead to it. */
    private static final class Line {
        private final String place;
        private final String name;
        private final String text;
        private final String[] path;

        /** The meta line it stands under, "" for a meta line itself: an entity's, a method's. */
        private String under = "";

        /** Whether it is a field of a value object, or of a parent only value objects have. */
        private boolean inValue;

        /** Whether an entity extends the declaration it stands in. */
        private boolean extended;

        /** Whether a declared DTO copies this relation with its words, as what @dtype names: it is a field of a DTO too. */
        private boolean carried;

        Line(String place, String name, Object text, String... path) {
            this.place = place;
            this.name = name;
            this.text = text instanceof String ? (String) text : "";
            this.path = path;
        }
    }

    /** One annotation of a line: its name as written, and what its brackets hold, null without them. */
    private static final class Word {
        private final String name;
        private final String arguments;

        Word(String name, String arguments) {
            this.name = name;
            this.arguments = arguments;
        }
    }

    private static final Pattern PARAMETER = Pattern.compile("(?:^|,)\\s*(\\w+)\\s*=(?!=)");

    private static final String FIELDS = "FOLTQC";

    /** The type a field line starts with, the entity's name in it: Order, List<Order>, shop:Order. */
    private static final Pattern TYPE =
            Pattern.compile("^\\s*(?:(List|Set)<)?\\s*(?:\\w+:)?(\\w+)", Pattern.CASE_INSENSITIVE);

    /** What each letter of the table is called. */
    private static final Map<String, String> PLACES = new LinkedHashMap<String, String>();

    static {
        PLACES.put("E", "the meta line of an entity");
        PLACES.put("F", "a value of an entity");
        PLACES.put("O", "a relation to one entity");
        PLACES.put("L", "a collection of entities");
        PLACES.put("D", "the meta line of a DTO");
        PLACES.put("T", "a field of a DTO");
        PLACES.put("S", "the meta line of a search DTO");
        PLACES.put("Q", "a field of a search DTO");
        PLACES.put("N", "the meta line of an enumeration");
        PLACES.put("C", "a field of an enumeration");
        PLACES.put("P", "the meta line of a port");
        PLACES.put("M", "the meta line of a port's method");
        PLACES.put("A", "a parameter of a port's method");
        PLACES.put("R", "the meta line of a repository");
        PLACES.put("X", "a parameter of a command");
    }

    private static final List<Source> SOURCES = new ArrayList<Source>();

    /** The names of the value objects, and of the parents no entity has. */
    private static final Set<String> VALUES = new HashSet<String>();

    /** The names of the @abstract parents an entity has. */
    private static final Set<String> EXTENDED = new HashSet<String>();

    /** The names of the entities with a service or a repository of their own. */
    private static final Set<String> SERVED = new HashSet<String>();

    /** The names of the entities, without the values an entity embeds. */
    private static final Set<String> ENTITIES = new HashSet<String>();

    /** The names of the entities a declared DTO is made from with @template, and of their parents. */
    private static final Set<String> TEMPLATES = new HashSet<String>();

    /** The language of the run. */
    private static String language = "Java";

    /** Whether the domain's rules are layered's, which hold a relation where those of ddd and hexagonal hold its id. */
    private static boolean layered = true;

    /** The domains that declare each name, and the one whose lines are looked at. */
    private static final Map<String, TreeSet<String>> DECLARED = new HashMap<String, TreeSet<String>>();

    private static String at = "";

    private WordPlaces() {}

    /**
     * What a domain means by a name, as domain:name: the domain written before it, its own, else the first by name that
     * has it. The sets above hold their names so.
     */
    private static String meant(String domain, String written) {
        String name = written.substring(written.indexOf(':') + 1).trim();
        TreeSet<String> having = DECLARED.get(name);
        String said = written.indexOf(':') < 0
                ? domain
                : written.substring(0, written.indexOf(':')).trim();
        if (having == null || having.contains(said)) return said + ":" + name;
        return (having.contains(domain) ? domain : having.first()) + ":" + name;
    }

    /** A run of the rule engine starts: the files of an earlier one are forgotten. */
    public static synchronized void forget() {
        SOURCES.clear();
    }

    /** The files a domain is made from - none of a project with rule sets of its own, which may read any word. */
    static synchronized void loaded(ModelLoaderContext context, List<FileSource> sources) {
        if (!BaseFieldType.ruleEngineTypes() || AnnotationWords.teamRules(context.getConfigMap())) return;
        String mode = context.getConfig("mode", "jpa").toLowerCase(Locale.ROOT);
        String store = mode.contains("mybatis") ? "MyBatis" : mode.contains("mongo") ? "MongoDB" : "JPA";
        Object named =
                context.getConfigMap() == null ? null : context.getConfigMap().get("annotations");
        Map<String, String> annotations = new LinkedHashMap<String, String>();
        for (Map.Entry<?, ?> e : entries(named)) annotations.put(name(e), String.valueOf(e.getValue()));
        for (FileSource s : sources) {
            if (s.getInfoMap() == null) continue;
            SOURCES.add(new Source(
                    context.getDomainId(), new File(s.getFilepath()), copy(s.getInfoMap()), annotations, store));
        }
    }

    /** The file as it is written: the loaders add the DTOs they make, and words of their own, to what they read. */
    private static Map<?, ?> copy(Map<?, ?> map) {
        Map<Object, Object> out = new LinkedHashMap<Object, Object>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            Object value = e.getValue();
            out.put(e.getKey(), value instanceof Map ? copy((Map<?, ?>) value) : value);
        }
        return out;
    }

    /**
     * Says what the lines of all domains have that nothing reads; once they are all loaded.
     *
     * @param kotlin whether the run writes Kotlin, which does not read every word Java does
     * @param byId   the domains whose rules hold another root by its id, as those of ddd and hexagonal do
     */
    public static synchronized void check(boolean kotlin, Set<String> byId) {
        language = kotlin ? "Kotlin" : "Java";
        Map<String, Map<?, ?>> models = new HashMap<String, Map<?, ?>>();
        ENTITIES.clear();
        VALUES.clear();
        SERVED.clear();
        TEMPLATES.clear();
        EXTENDED.clear();
        DECLARED.clear();
        for (Source s : SOURCES) {
            for (String section : new String[] {
                ConstantParam.KEYNAME_DTO, ConstantParam.KEYNAME_ENTITY, ConstantParam.KEYNAME_ENUMERATION
            }) {
                for (Map.Entry<?, ?> e : entries(s.content.get(section))) {
                    TreeSet<String> having = DECLARED.get(name(e));
                    if (having == null) {
                        having = new TreeSet<String>();
                        DECLARED.put(name(e), having);
                    }
                    having.add(s.domain);
                }
            }
        }
        for (Source s : SOURCES) {
            String in = s.domain + ":";
            for (String section : new String[] {ConstantParam.KEYNAME_DTO, ConstantParam.KEYNAME_ENTITY}) {
                for (Map.Entry<?, ?> e : entries(s.content.get(section))) models.put(in + name(e), body(e.getValue()));
            }
            for (Map.Entry<?, ?> e : entries(s.content.get(ConstantParam.KEYNAME_ENTITY))) {
                String meta = String.valueOf(body(e.getValue()).get(ConstantParam.PROPERTY_META));
                if (has(meta, "expose", "service", "repository")) SERVED.add(in + name(e));
                if (argumentsOf(meta, "embeddable") == null) ENTITIES.add(in + name(e));
                else VALUES.add(in + name(e));
            }
        }
        for (String value : new ArrayList<String>(VALUES)) parentsOf(value, models, VALUES);
        Set<String> ofEntities = new HashSet<String>();
        for (String entity : ENTITIES) {
            String kind = argumentsOf(metaOf(entity, models), "abstract");
            if (kind == null || kind.trim().equalsIgnoreCase("entity")) parentsOf(entity, models, ofEntities);
        }
        VALUES.removeAll(ofEntities);
        EXTENDED.addAll(ofEntities);
        for (Source s : SOURCES) {
            for (Map.Entry<?, ?> e : entries(s.content.get(ConstantParam.KEYNAME_DTO))) {
                String from =
                        argumentsOf(String.valueOf(body(e.getValue()).get(ConstantParam.PROPERTY_META)), "template");
                if (from == null) continue;
                for (String part : from.replaceAll("\\[[^\\]]*\\]", "").split(",", -1)) {
                    String name = meant(s.domain, part);
                    if (TEMPLATES.add(name)) parentsOf(name, models, TEMPLATES);
                }
            }
        }
        for (Source s : SOURCES) {
            layered = !byId.contains(s.domain);
            at = s.domain;
            for (String warning : warnings(s, models)) ConsoleLog.storeLog("DSL_WARN", warning);
        }
        SOURCES.clear();
    }

    private static String metaOf(String name, Map<String, Map<?, ?>> models) {
        return String.valueOf(body(models.get(name)).get(ConstantParam.PROPERTY_META));
    }

    private static void parentsOf(String name, Map<String, Map<?, ?>> models, Set<String> into) {
        String here = name;
        while (true) {
            String parent = argumentsOf(metaOf(here, models), "extend");
            if (parent == null) return;
            here = meant(here.substring(0, here.indexOf(':')), parent);
            if (!into.add(here)) return;
        }
    }

    // ---- the lines ----------------------------------------------------------------------

    private static List<String> warnings(Source s, Map<String, Map<?, ?>> models) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<?, ?> e : entries(s.content.get(ConstantParam.KEYNAME_ENTITY))) {
            Map<?, ?> body = body(e.getValue());
            List<Line> lines = lines(body, "E", "F");
            for (Line line : lines) {
                line.inValue = VALUES.contains(s.domain + ":" + name(e));
                line.extended = EXTENDED.contains(s.domain + ":" + name(e));
                line.carried = "OL".contains(line.place)
                        && TEMPLATES.contains(s.domain + ":" + name(e))
                        && has(line, "dtype", "dtotype", "dto");
            }
            for (Map.Entry<?, ?> c : entries(body.get(EntityModelLoader.PROPERTY_COMMANDS))) {
                for (Map.Entry<?, ?> p : entries(c.getValue())) {
                    lines.add(new Line(
                            "X",
                            name(c) + "(" + name(p) + ")",
                            p.getValue(),
                            EntityModelLoader.PROPERTY_COMMANDS,
                            name(c),
                            name(p)));
                }
            }
            say(s, out, ConstantParam.KEYNAME_ENTITY, name(e), lines, null, models);
        }
        for (Map.Entry<?, ?> e : entries(s.content.get(ConstantParam.KEYNAME_DTO))) {
            Map<?, ?> body = body(e.getValue());
            String meta =
                    String.valueOf(body.get(ConstantParam.PROPERTY_META)) + tieOf(s.domain, name(e), body, models);
            boolean search = argumentsOf(meta, "searchable") != null;
            List<Line> lines = search ? lines(body, "S", "Q") : lines(body, "D", "T");
            for (Line line : lines) if (!line.under.isEmpty()) line.under = meta;
            say(s, out, ConstantParam.KEYNAME_DTO, name(e), lines, meta, models);
        }
        for (Map.Entry<?, ?> e : entries(s.content.get(ConstantParam.KEYNAME_ENUMERATION))) {
            List<Line> lines = lines(body(e.getValue()), "N", "C");
            say(s, out, ConstantParam.KEYNAME_ENUMERATION, name(e), lines, null, models);
        }
        for (Map.Entry<?, ?> e : entries(s.content.get(ConstantParam.KEYNAME_PORT))) {
            Map<?, ?> body = body(e.getValue());
            List<Line> lines = lines(body, "P", "");
            for (Map.Entry<?, ?> m : entries(body.get(ConstantParam.PROPERTY_METHODS))) {
                String[] at = {ConstantParam.PROPERTY_METHODS, name(m), ConstantParam.PROPERTY_META};
                lines.add(new Line("M", name(m), body(m.getValue()).get(ConstantParam.PROPERTY_META), at));
                for (Map.Entry<?, ?> p : entries(body(m.getValue()).get("params"))) {
                    Line parameter = new Line(
                            "A",
                            name(m) + "(" + name(p) + ")",
                            p.getValue(),
                            ConstantParam.PROPERTY_METHODS,
                            name(m),
                            "params",
                            name(p));
                    parameter.under = String.valueOf(body(m.getValue()).get(ConstantParam.PROPERTY_META));
                    lines.add(parameter);
                }
            }
            say(s, out, ConstantParam.KEYNAME_PORT, name(e), lines, null, models);
        }
        for (Map.Entry<?, ?> e : entries(s.content.get(ConstantParam.KEYNAME_REPOSITORY))) {
            List<Line> lines = lines(body(e.getValue()), "R", "");
            say(s, out, ConstantParam.KEYNAME_REPOSITORY, name(e), lines, null, models);
        }
        return out;
    }

    /** What a DTO that replaces the one an entity makes is of, where it does not say so (DataTransfer.replaces). */
    private static String tieOf(String domain, String dto, Map<?, ?> body, Map<String, Map<?, ?>> models) {
        String meta = String.valueOf(body.get(ConstantParam.PROPERTY_META));
        if (has(meta, "template", "searchable", "searchresult") || !dto.endsWith("DTO")) return "";
        boolean search = dto.endsWith("SrchDTO");
        String entity = domain + ":" + dto.substring(0, dto.length() - (search ? 7 : 3));
        if (!ENTITIES.contains(entity) && !VALUES.contains(entity) && !EXTENDED.contains(entity)) return "";
        if (!has(metaOf(entity, models), "expose", "service", "dto")) return "";
        String name = entity.substring(domain.length() + 1);
        return search ? " @searchable(entity=" + name + ")" : " @template(" + name + ")";
    }

    /** The meta line and the fields of a declaration. */
    private static List<Line> lines(Map<?, ?> body, String meta, String field) {
        List<Line> out = new ArrayList<Line>();
        out.add(new Line(meta, "", body.get(ConstantParam.PROPERTY_META), ConstantParam.PROPERTY_META));
        if (field.isEmpty()) return out;
        for (Map.Entry<?, ?> f : entries(body.get(ConstantParam.PROPERTY_FIELDS))) {
            // In a search DTO a collection of entities is no condition either.
            String kind = kind(f.getValue());
            String place = "F".equals(field) || ("Q".equals(field) && "L".equals(kind)) ? kind : field;
            Line line = new Line(place, name(f), f.getValue(), ConstantParam.PROPERTY_FIELDS, name(f));
            line.under = String.valueOf(body.get(ConstantParam.PROPERTY_META));
            out.add(line);
        }
        return out;
    }

    /** The letter of an entity's field: F a value, O an entity, L a collection of entities. */
    private static String kind(Object line) {
        Matcher m = TYPE.matcher(String.valueOf(line));
        if (!m.find() || !ENTITIES.contains(meant(at, m.group(2)))) return "F";
        return m.group(1) == null ? "O" : "L";
    }

    // ---- what is said of a declaration ------------------------------------------------------

    /**
     * @param dto the meta line of a DTO, whose fields may have what those of its entity have; null for the others
     */
    private static void say(
            Source s,
            List<String> out,
            String section,
            String declared,
            List<Line> lines,
            String dto,
            Map<String, Map<?, ?>> models) {
        // Each sentence with the lines it is about, and the words of a DTO's fields by where they belong.
        Map<String, List<Line>> said = new LinkedHashMap<String, List<Line>>();
        Map<String, Map<String, List<Line>>> away = new LinkedHashMap<String, Map<String, List<Line>>>();
        for (Line line : lines) {
            Map<String, Integer> times = new HashMap<String, Integer>();
            for (Word word : words(line.text)) {
                String[] row = AnnotationWords.row(word.name);
                String once = word.name.toLowerCase(Locale.ROOT);
                Integer before = times.get(once);
                times.put(once, before == null ? 1 : before + 1);
                if (before != null) {
                    // Said when the second is met: what a third would add is the same.
                    if (before == 1 && firstIsRead(s, line, word, row) && !readEachTime(line, once)) {
                        add(said, "@" + word.name + " is written more than once, and only the first is read", line);
                    }
                    continue;
                }
                String sentence = sentence(s, line, word, row);
                if (sentence != null) {
                    add(said, sentence, line);
                    continue;
                }
                if (row == null || row[1].isEmpty() || isReadAt(row, line)) continue;
                if (dto == null || !FIELDS.contains(line.place)) {
                    add(said, String.format("@%s is read on %s, not on %s", word.name, where(row), at(line)), line);
                } else if (!modelHas(models, s.domain, dto, line.name, word.name, 0)) {
                    Map<String, List<Line>> words = away.get(where(row));
                    if (words == null) {
                        words = new LinkedHashMap<String, List<Line>>();
                        away.put(where(row), words);
                    }
                    add(words, "@" + word.name, line);
                }
            }
        }
        for (Map.Entry<String, List<Line>> e : said.entrySet()) {
            out.add(String.format(
                    "%s: [%s] %s%s: %s",
                    place(s, section, declared, e.getValue().get(0)),
                    s.domain,
                    declared,
                    names(e.getValue(), "."),
                    e.getKey()));
        }
        // One line for the DTO, not one for each word: many copy the entity's lines.
        for (Map.Entry<String, Map<String, List<Line>>> e : away.entrySet()) {
            List<String> words = new ArrayList<String>();
            Line first = null;
            for (Map.Entry<String, List<Line>> w : e.getValue().entrySet()) {
                words.add(w.getKey() + " (" + names(w.getValue(), "") + ")");
                if (first == null) first = w.getValue().get(0);
            }
            out.add(String.format(
                    "%s: [%s] %s: %s %s read on %s, not on %s",
                    place(s, section, declared, first),
                    s.domain,
                    declared,
                    String.join(", ", words),
                    words.size() == 1 ? "is" : "are",
                    e.getKey(),
                    at(first)));
        }
    }

    /** Whether the first of a word that is written again is read here: else that is what is said of it. */
    private static boolean firstIsRead(Source s, Line line, Word again, String[] row) {
        for (Word word : words(line.text)) {
            if (!word.name.equalsIgnoreCase(again.name)) continue;
            return sentence(s, line, word, row) == null && (row == null || row[1].isEmpty() || isReadAt(row, line));
        }
        return false;
    }

    /** The words that may be written again, and those of which their own readers say it: @access, a length, @specification. */
    private static boolean readEachTime(Line line, String word) {
        switch (word) {
            case "invariant":
            case "searchflag":
            case "specification":
            case "access":
            case "length":
            case "len":
            case "size":
            case "index":
            case "idx":
                return true;
            case "label":
                // One label, and a translation in each of the others.
                return line.text.matches("(?is).*@label\\s*\\([^)]*=.*");
            default:
                return false;
        }
    }

    /** What is wrong with a word whose place is right, or that has none; null when nothing is. */
    private static String sentence(Source s, Line line, Word word, String[] row) {
        int colon = word.name.indexOf(':');
        if (colon >= 0) return prefixed(s, line, word, word.name.substring(0, colon), word.name.substring(colon + 1));
        if (word.name.indexOf('.') >= 0) return dotted(word);
        if (row == null) {
            if (s.annotations.containsKey(word.name)) {
                return String.format(
                        "@%s is an annotation of env.yml, which a line takes as @env:%s", word.name, word.name);
            }
            // An entity's and a DTO's unknown words are said where the loader reads the line.
            return "EFOLDTSQX".contains(line.place) ? null : AnnotationWords.unknown(word.name, line.text);
        }
        if (row[1].isEmpty()) {
            if ("-".equals(row[2]))
                return "@" + word.name + " is a mark the generator makes for itself, no word of the DSL";
            return "@" + word.name + " is not read by the 3.0 code" + (row[2].isEmpty() ? "" : "; write " + row[2]);
        }
        if (!isReadAt(row, line)) return null;
        String beside = beside(s, line, word);
        if (beside != null) return "@" + word.name + " " + beside;
        String without = AnnotationWords.missingOver(row, line.place, Arrays.asList(s.store, language));
        if (without != null) return "@" + word.name + " " + without;
        boolean empty = word.arguments == null || word.arguments.trim().isEmpty();
        if ("0".equals(row[2])) {
            return empty ? null : String.format("@%s takes no value; (%s) is not read", word.name, word.arguments);
        }
        if (empty) {
            // A bracket that is not closed has a line of its own, and so has an @access that names no operation
            // (GuardMarks).
            return row[2].isEmpty()
                            || AnnotationWords.unclosed(line.text).contains(word.name)
                            || ("access".equals(row[0]) && "E".equals(line.place))
                    ? null
                    : "@" + word.name + " needs a value, as in " + row[2];
        }
        return parameters(line, word, row);
    }

    /**
     * What the letters of the table cannot say: a word read beside another one, on one kind of value, or by one kind of
     * declaration. Null when it is read.
     */
    private static String beside(Source s, Line line, Word word) {
        String name = word.name.toLowerCase(Locale.ROOT);
        String value = word.arguments == null ? "" : word.arguments.trim();
        String type = line.text.trim().toLowerCase(Locale.ROOT);
        boolean jpa = "JPA".equals(s.store);
        boolean mongo = "MongoDB".equals(s.store);
        // Spring Data MongoDB writes who and when in a nested value too.
        boolean stamp = name.startsWith("created") || name.startsWith("lastmodified");
        if (line.inValue && NOT_IN_A_VALUE.contains(name) && !(mongo && stamp))
            return "belongs to the row of an entity, not to a value object";
        switch (name) {
            case "sequence":
            case "identity":
                if ("identity".equals(name) && jpa && "F".equals(line.place)) {
                    return "does not number the key over JPA; write @sequence";
                }
                return "F".equals(line.place) && !jpa && !has(line, "id", "pk")
                        ? "is read on the key, beside @id"
                        : null;
            case "column":
            case "col":
                if (mongo && has(line, "id", "pk")) return "is not read on the key over MongoDB, which is _id";
                return mongo && "O".equals(line.place) && !layered
                        ? "is not read over MongoDB on a relation of ddd and hexagonal, which hold its id"
                        : null;
            case "embedded":
                return mongo && !value.isEmpty() ? "takes no prefix over MongoDB: a document nests the value" : null;
            case "onetoone":
                if (mongo && value.matches("(?is).*\\b(cascade|orphanRemoval)\\s*=.*")) {
                    return "reads no cascade= and no orphanRemoval= over MongoDB";
                }
                // A member of ddd and hexagonal lies in the document of its root.
                return mongo && !value.contains("mappedBy") && (layered || !has(line, "cascade"))
                        ? "keeps no other document from the same row over MongoDB; "
                                + (layered ? "@unique beside it does" : UNIQUE_IN_EVERY)
                        : null;
            case "transient":
                if (!"F".equals(line.place)) return null;
                return jpa
                        ? "keeps its column over JPA; write @jpa:Transient"
                        : mongo ? "is stored in the document over MongoDB all the same" : null;
            case "searchresult":
                return "E".equals(line.place) && !has(line, "expose", "service")
                        ? "is read beside @expose or @service, whose search answers with it"
                        : null;
            case "cascade":
                if (jpa || !layered || !("L".equals(line.place) || has(line, "onetoone"))) return null;
                if (!mongo)
                    return "is not read over MyBatis in layered: the service of an entity writes its own row alone";
                // A row without a service lies in the document that holds it, and is saved with it.
                Matcher row = TYPE.matcher(line.text);
                return row.find() && SERVED.contains(meant(at, row.group(2)))
                        ? "is not read over MongoDB in layered on a row with a service of its own, which saves it"
                        : null;
            case "discriminator":
            case "rollup":
                if (mongo && !layered && "EF".contains(line.place)) {
                    return "makes no hierarchy over MongoDB; in ddd and hexagonal it leaves the entity without its behaviour class";
                }
                return "rollup".equals(name) && !jpa && !mongo && layered && value.isEmpty() && !has(line, "extend")
                        ? "says nothing without a parent: @extend(Parent), or (entity=Parent)"
                        : null;
            case "genid":
                return "F".equals(line.place) && !has(line, "id", "pk") ? "is read on the key, beside @id" : null;
            case "forceupdate":
                return "T".equals(line.place) && !has(line, "ref", "reference") ? "is read beside @ref" : null;
            case "default":
                return "T".equals(line.place) && value.equals("now")
                        ? "(now) is read on a value of an entity, not on a field of a DTO"
                        : null;
            case "length":
            case "size":
            case "len":
                return "Q".equals(line.place) && value.matches("(?s).*\\bmin\\s*=.*")
                        ? "(min=) is not checked on a field of a search DTO"
                        : null;
            case "pattern":
            case "format":
                return "Q".equals(line.place) && !type.matches("(?s)(local)?(date|time|datetime)\\b.*|timestamp\\b.*")
                        ? "is read on a date or a time of a search DTO, as its format"
                        : null;
            case "dtype":
            case "dtotype":
                return "Q".equals(line.place) && isBaseType(value)
                        ? "takes a DTO on a field of a search DTO, not " + value
                        : null;
            case "fetch":
                if ("L".equals(line.place) && jpa && !layered) {
                    return "is not read on the members of a root, which are loaded when they are asked for";
                }
                return "O".equals(line.place)
                                && has(line, "onetoone")
                                && !value.equalsIgnoreCase("EAGER")
                                && "JPA".equals(s.store)
                        ? "is not read on a @OneToOne, which is loaded with its row"
                        : null;
            case "notnull":
            case "nn":
            case "required":
                // Where ddd and hexagonal hold the relation by its id, IdReferences says what it does not take over.
                if ("O".equals(line.place)
                        && "nn".equals(name)
                        && mongo
                        && layered
                        && !has(line, "dtype", "dtotype", "dto")) {
                    return "is not read on a relation over MongoDB; write a ! after the type";
                }
                return "L".equals(line.place) && !has(line, "dtype", "dtotype", "dto")
                        ? "is read on a collection a DTO carries, with @dtype(List<...DTO>)"
                        : null;
            case "unique":
                if (line.inValue && !jpa && !mongo) {
                    return "is not read in a value object over MyBatis; write @Index(columnList=..., unique=\"true\") on the"
                            + " entity that holds it";
                }
                // Over MongoDB layered indexes the reference; the domain rules hold it by its id.
                if (!"O".equals(line.place) || (layered && mongo)) return null;
                return "is not read on a relation; "
                        + (mongo ? UNIQUE_IN_EVERY : "write @Index(columnList=..., unique=\"true\") on its column");
            case "updatable":
                return "F".equals(line.place) && has(line, "embedded") && !"MyBatis".equals(s.store)
                        ? "is not read on a value object; write it on the fields of the value"
                        : null;
            case "behavior":
                return "T".equals(line.place) && !has(line.under, "template")
                        ? "is read on a DTO made from an entity, with @template"
                        : null;
            case "body":
                return sentAsBody(line)
                        ? null
                        : "changes nothing: this parameter goes into the address - only an object is sent as"
                                + " the body, and none by a GET";
            case "table":
            case "schema":
            case "index":
            case "idx":
            case "audited":
                return "E".equals(line.place) && !hasTable(line)
                        ? "is read on an entity with a table of its own; write it on each entity that extends or embeds this one"
                        : null;
            default:
                return null;
        }
    }

    /** An index over MongoDB takes the documents without a value for equal ones, and refuses the second. */
    private static final String UNIQUE_IN_EVERY =
            "where every document has one, @Index(columnList=..., unique=\"true\") on its id does";

    /** What a row has, and a value inside of it has not: a key of its own, who wrote it and when, its kind. */
    private static final List<String> NOT_IN_A_VALUE = Arrays.asList(
            "sequence", "identity", "discriminator", "createdby", "createddate", "lastmodifiedby", "lastmodifieddate");

    /** An @embeddable value and an @abstract parent have no table; the root of a hierarchy, @abstract(entity), has. */
    private static boolean hasTable(Line line) {
        String kind = argumentsOf(line.text, "abstract");
        return !has(line, "embeddable") && (kind == null || kind.trim().equalsIgnoreCase("entity"));
    }

    /** An object is the body of a request, but of a GET; a simple value goes into the path or the query. */
    private static boolean sentAsBody(Line parameter) {
        boolean get = has(parameter.under, "get", "getmapping");
        String endpoint = argumentsOf(parameter.under, "httpendpoint");
        if (endpoint != null) get |= endpoint.matches("(?is).*\\bmethod\\s*=\\s*[\"']?get\\b.*");
        Matcher type = TYPE.matcher(parameter.text);
        return !get && type.find() && (type.group(1) != null || !isBaseType(type.group(2)));
    }

    private static boolean isBaseType(String name) {
        BaseFieldType type = BaseFieldType.findByName(name);
        return type != null && type != BaseFieldType.UNKNOWN;
    }

    private static boolean has(Line line, String... words) {
        return has(line.text, words);
    }

    private static boolean has(String line, String... words) {
        for (String word : words) if (argumentsOf(line, word) != null) return true;
        return false;
    }

    /** The parameters a word does not take. */
    private static String parameters(Line line, Word word, String[] row) {
        if ("...".equals(row[3])) return null;
        List<String> taken = row[3].isEmpty() ? Collections.<String>emptyList() : Arrays.asList(row[3].split(", "));
        List<String> unread = new ArrayList<String>();
        Matcher m = PARAMETER.matcher(word.arguments.replaceAll("\"[^\"]*\"|'[^']*'", "''"));
        while (m.find()) {
            // name= is how any annotation of a field may give its value.
            if (taken.contains(m.group(1)) || ("name".equals(m.group(1)) && !"ESDNPM".contains(line.place))) continue;
            unread.add(m.group(1));
        }
        if (unread.isEmpty()) return null;
        String close = unread.size() == 1 ? DslKeys.closest(unread.get(0), taken) : null;
        return String.format(
                "@%s does not take %s%s; it takes %s",
                word.name,
                String.join(", ", unread) + "=",
                close == null ? "" : " - did you mean " + close + "=?",
                taken.isEmpty()
                        ? row[2].isEmpty() ? "a value, without a name" : "its value alone, as in " + row[2]
                        : String.join(", ", taken));
    }

    /** {@code @jpa:}, {@code @entity:} and {@code @dto:} write a name through to the code, {@code @env:} takes one of env.yml. */
    private static String prefixed(Source s, Line line, Word word, String prefix, String name) {
        if ("env".equals(prefix)) {
            String declared = s.annotations.get(name);
            if (declared != null) {
                if (word.arguments != null) return "@" + word.name + " takes no brackets, and is not written with them";
                return behind(s, line, word, declared);
            }
            String close = DslKeys.closest(name, s.annotations.keySet());
            return String.format(
                    "@%s names no annotation of env.yml (annotations:)%s; nothing is written for it",
                    word.name, close == null ? "" : " - did you mean @env:" + close + "?");
        }
        String unwritten = unwritten(s, line, prefix, name);
        return unwritten == null ? null : "@" + word.name + " " + unwritten;
    }

    /** An @env: name does what the annotation it stands for does here. */
    private static String behind(Source s, Line line, Word word, String declared) {
        String first = null;
        for (Word one : words("@" + declared)) {
            int colon = one.name.indexOf(':');
            String unwritten = colon >= 0
                    ? unwritten(s, line, one.name.substring(0, colon), one.name.substring(colon + 1))
                    : AnnotationWords.row(one.name) != null
                            ? null
                            : "is written nowhere: env.yml declares it without @entity: or @dto:";
            if (unwritten == null) return null;
            if (first == null) first = unwritten;
        }
        return first == null ? null : "@" + word.name + " " + first;
    }

    /** Where a native annotation is not written: @jpa: and @entity: are the entity's, @dto: a field's of its DTOs. */
    private static String unwritten(Source s, Line line, String prefix, String name) {
        if ("dto".equals(prefix)) {
            // A collection goes out where @dtype names what of.
            boolean carried = line.carried || ("L".equals(line.place) && has(line, "dtype", "dtotype", "dto"));
            return "FTX".contains(line.place) || carried ? null : "is written on a field of a DTO, not on " + at(line);
        }
        if ("jpa".equals(prefix) || "entity".equals(prefix)) {
            if (!"EFOL".contains(line.place)) return "is written on an entity and its fields, not on " + at(line);
            // Without JPA the entity is a plain class: of its annotations the service reads who and when, and the
            // version.
            boolean kept = "JPA".equals(s.store)
                    || name.matches(
                            "(?:.*\\.)?(CreatedBy|CreatedDate|LastModifiedBy|LastModifiedDate|Version)(?:\\(.*)?");
            return kept || saidOfTheClass(line, name) ? null : "is written on a JPA entity alone, not over " + s.store;
        }
        return "is written nowhere - " + prefixes(name);
    }

    /** A filter, @SQLDelete and the like: the build says of the entity what does not hold, and what to write instead. */
    private static boolean saidOfTheClass(Line line, String name) {
        if (!"E".equals(line.place) || line.inValue || has(line, "embeddable")) return false;
        String kind = argumentsOf(line.text, "abstract");
        boolean frame = kind != null && !kind.trim().equalsIgnoreCase("entity");
        return ClassLines.saidWithoutJpa(name, frame, line.extended);
    }

    private static String dotted(Word word) {
        int dot = word.name.indexOf('.');
        String[] head = AnnotationWords.row(word.name.substring(0, dot));
        if (head != null) {
            return String.format(
                    "@%s is not read; a parameter stands in the brackets, @%s(%s=...)",
                    word.name, word.name.substring(0, dot), word.name.substring(dot + 1));
        }
        return String.format("@%s is written nowhere - %s", word.name, prefixes(word.name));
    }

    private static String prefixes(String name) {
        return String.format("@jpa:%s writes it on the entity, @dto:%s on its DTOs", name, name);
    }

    // ---- the table ------------------------------------------------------------------------

    /** Whether a word is read on a line. */
    private static boolean isReadAt(String[] row, Line line) {
        if (isReadAt(row, line.place) || (line.carried && isReadAt(row, "T"))) return true;
        // A value of another row: a list is not sorted by an encrypted one, and over MyBatis and MongoDB a @formula is
        // no condition, which the search says itself.
        return has(line, "ref", "reference")
                && ("encrypt".equals(row[0])
                        ? "T".equals(line.place)
                        : "formula".equals(row[0]) && "Q".equals(line.place));
    }

    /** What a field of a DTO takes from its entity's, which a parameter of a command does not have. */
    private static final List<String> NOT_OF_A_COMMAND =
            Arrays.asList("behavior", "forceupdate", "id", "pk", "ref", "reference", "stamp");

    /** Whether a word is read at a place; a parameter of a command is a field of the command's DTO. */
    private static boolean isReadAt(String[] row, String place) {
        if ("X".equals(place) && NOT_OF_A_COMMAND.contains(row[0])) return false;
        return row[1].equals("*") || row[1].contains("X".equals(place) ? "T" : place);
    }

    /** "a value of an entity", "a field of an entity and a field of a DTO". */
    private static String where(String[] row) {
        List<String> out = new ArrayList<String>();
        boolean every = row[1].contains("FOL");
        if (every) out.add("a field of an entity");
        for (Map.Entry<String, String> place : PLACES.entrySet()) {
            boolean said = every && "FOL".contains(place.getKey());
            if (!said && row[1].contains(place.getKey())) out.add(place.getValue());
        }
        return String.join(" and ", out);
    }

    private static String at(Line line) {
        return PLACES.get(line.place);
    }

    /** Whether the field of this name of one of the models a DTO is made from, or of their parents, has the word. */
    private static boolean modelHas(
            Map<String, Map<?, ?>> models, String domain, String meta, String field, String word, int depth) {
        for (String made : new String[] {"template", "searchable", "searchresult", "extend"}) {
            String arguments = argumentsOf(meta, made);
            if (arguments == null || depth > 9) continue;
            for (String part : arguments.replaceAll("\\[[^\\]]*\\]", "").split(",", -1)) {
                String of = part.replaceFirst("^\\s*entity\\s*=", "").trim();
                String key = meant(domain, of);
                Map<?, ?> model = models.get(key);
                if (model == null) continue;
                Object line = body(model.get(ConstantParam.PROPERTY_FIELDS)).get(field);
                for (Word w : words(String.valueOf(line))) if (w.name.equalsIgnoreCase(word)) return true;
                String its = String.valueOf(model.get(ConstantParam.PROPERTY_META));
                if (modelHas(models, key.substring(0, key.indexOf(':')), its, field, word, depth + 1)) return true;
            }
        }
        return false;
    }

    // ---- reading ----------------------------------------------------------------------------

    /** The annotations of a line, before its "--" text, as the loader reads them. */
    private static List<Word> words(String line) {
        List<Word> out = new ArrayList<Word>();
        String text = AnnotationWords.beforeText(line);
        Matcher m = AnnotationWords.ANNOTATION.matcher(text);
        while (m.find()) {
            if (m.start() > 0) {
                char before = text.charAt(m.start() - 1);
                if (Character.isLetterOrDigit(before) || before == '_') continue;
            }
            out.add(new Word(m.group(1), m.group(2)));
        }
        return out;
    }

    /** What the brackets of a line's annotation hold, "" without them; null when the line does not have it. */
    private static String argumentsOf(String line, String word) {
        for (Word w : words(line)) {
            if (w.name.equalsIgnoreCase(word)) return w.arguments == null ? "" : w.arguments;
        }
        return null;
    }

    private static void add(Map<String, List<Line>> to, String key, Line line) {
        List<Line> of = to.get(key);
        if (of == null) {
            of = new ArrayList<Line>();
            to.put(key, of);
        }
        if (!of.contains(line)) of.add(line);
    }

    /** ".name, memo" - nothing for the meta line. */
    private static String names(List<Line> lines, String before) {
        List<String> out = new ArrayList<String>();
        for (Line line : lines) if (!line.name.isEmpty()) out.add(line.name);
        return out.isEmpty() ? "" : before + String.join(", ", out);
    }

    private static String place(Source s, String section, String declared, Line line) {
        List<String> keys = new ArrayList<String>(Arrays.asList(section, declared));
        keys.addAll(Arrays.asList(line.path));
        return DslLocations.place(s.file, keys.toArray(new String[0]));
    }

    private static Collection<? extends Map.Entry<?, ?>> entries(Object map) {
        return body(map).entrySet();
    }

    private static Map<?, ?> body(Object value) {
        return value instanceof Map ? (Map<?, ?>) value : Collections.emptyMap();
    }

    private static String name(Map.Entry<?, ?> entry) {
        return String.valueOf(entry.getKey()).trim();
    }
}
