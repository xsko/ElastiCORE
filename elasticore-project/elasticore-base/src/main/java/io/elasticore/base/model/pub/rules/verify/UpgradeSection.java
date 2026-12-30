package io.elasticore.base.model.pub.rules.verify;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The section "Changes 3.1 makes in this project" of elcoreMigrationCheck's
 * report (issue 406), for a project 3.0 generated: what this run writes
 * differently from 3.0, each item with the subsection of the migration
 * guide's "3.0 -> 3.1" that says what to do. Built from facts the run has -
 * what the rules recorded (UpgradeNotes), the merge base, the project's
 * sources, the stored warnings and notices. What it cannot compute cheaply is
 * listed as a reminder, never guessed. Nothing here fails the check.
 */
final class UpgradeSection {

    /** Where each item is explained: the guide and its chapter. */
    static final String GUIDE = "elasticore-migration-guide.md, \"3.0 \u2192 3.1\"";

    // The guide's subsections, as titled there (English).
    static final String HTML = "html fields: the clean and plain methods";
    static final String HOOKS = "CoreService: searchCondition and shown";
    static final String GRPC = "gRPC client: the DTO classes again";
    static final String ONE_TO_ONE = "@OneToOne(mappedBy) under JPA: the inverse column";
    static final String COLUMN = "@column on an enumeration field";
    static final String ENUM_KEY = "A key that is an enumeration";
    static final String TEXT = "The text after -- is a description";
    static final String LIFECYCLE = "Layered states: commands and read-only fields";
    static final String NESTED = "Nested rows for the holder's readers";
    static final String EMBEDDED = "Embedded values in layered JPA DTOs";
    static final String SEARCH = "Search DTO properties";
    static final String WORDS = "Words search under MyBatis and MongoDB";
    static final String TRANSIENT = "@transient fields";
    static final String WARNINGS = "Misspelled annotations and @relation";
    static final String REMOVED = "Removed DSL: domainService, processManager, @specification";
    static final String ROOT_ENV = "The root blueprint/env.yml";
    static final String FIELD_ERRORS = "fieldErrors: values and labels";
    static final String TYPESCRIPT = "TypeScript client: XxxColumns";
    static final String SMALLER = "Smaller changes";

    /** The section's heading in the report. */
    static final String HEADING = "Changes 3.1 makes in this project";

    final Map<String, String> carriedRows = new LinkedHashMap<String, String>();
    final Map<String, String> embeddedDtos = new LinkedHashMap<String, String>();
    final Map<String, String> searchDtos = new TreeMap<String, String>();

    /** Whether the search DTOs could be compared: the project has a merge base. */
    boolean searchCompared = true;

    final List<String> cleanClashes = new ArrayList<String>();
    final List<String> hookClashes = new ArrayList<String>();
    final List<String> rootEnvs = new ArrayList<String>();
    final List<String> notices = new ArrayList<String>();
    final Map<String, String> inverseOneToOnes = new LinkedHashMap<String, String>();
    final Map<String, String> namedColumns = new LinkedHashMap<String, String>();

    /** What enumKeys says of the project; null where no row is kept by the number of a constant. */
    String enumKeys;

    /** The lines whose text after "--" names annotations that were read there (LineText). */
    final List<String> texts = new ArrayList<String>();

    final Map<String, String> lifecycles = new LinkedHashMap<String, String>();

    /** The project's own methods with a command's name, and its own lines that set a state on a DTO. */
    final List<String> commandClashes = new ArrayList<String>();

    final List<String> stateWrites = new ArrayList<String>();
    final Map<String, String> wordsSearches = new LinkedHashMap<String, String>();
    final Map<String, String> grpcClients = new LinkedHashMap<String, String>();
    final Map<String, String> transients = new LinkedHashMap<String, String>();
    final List<String> unknownAnnotations = new ArrayList<String>();
    final List<String> apiErrorsKept = new ArrayList<String>();

    /** The DSL warning a word after @ that nothing reads gets (issues 399, 403). */
    static final String UNKNOWN_ANNOTATION = "is not an annotation ElastiCORE reads";

    /** Whether any item was found - the reminders aside. */
    boolean found() {
        return !carriedRows.isEmpty()
                || !embeddedDtos.isEmpty()
                || !searchDtos.isEmpty()
                || !cleanClashes.isEmpty()
                || !hookClashes.isEmpty()
                || !rootEnvs.isEmpty()
                || !notices.isEmpty()
                || !inverseOneToOnes.isEmpty()
                || !namedColumns.isEmpty()
                || enumKeys != null
                || !texts.isEmpty()
                || !lifecycles.isEmpty()
                || !wordsSearches.isEmpty()
                || !grpcClients.isEmpty()
                || !transients.isEmpty()
                || !unknownAnnotations.isEmpty()
                || !apiErrorsKept.isEmpty();
    }

    /** The section, as markdown. */
    String render() {
        StringBuilder b = new StringBuilder();
        b.append("\n## ").append(HEADING).append("\n\n");
        b.append("What 3.1 generates differently from 3.0, found in this project's model and in what this run would\n")
                .append("write. Each item names the subsection of ")
                .append(GUIDE)
                .append(
                        " that says what to do and how to keep the 3.0\nbehaviour where there is a way. The items come from"
                                + " the model, so a project already built with 3.1 sees them again:\nonce done, they need nothing"
                                + " more. None of it fails the check.\n");

        item(
                b,
                HTML,
                "Owned services that declare a method of a name the CoreService now has - make yours the"
                        + " override (same parameters, protected or public; Kotlin: `override`), or rename it:",
                cleanClashes);

        item(
                b,
                HOOKS,
                "Owned services that declare a method of a name every CoreService now has. One with the same parameters"
                        + " is called from now on: keep it where it does what the guide says of that name, or rename it:",
                hookClashes);

        List<String> grpc = new ArrayList<String>();
        for (Map.Entry<String, String> en : grpcClients.entrySet()) grpc.add(grpcMethod(en.getKey(), en.getValue()));
        item(
                b,
                GRPC,
                "Calls that pass or read the protobuf messages change - `meta: dto @proto` keeps the message for a"
                        + " type:",
                grpc);

        item(b, ONE_TO_ONE, INVERSE_SAYS, inverseColumns(inverseOneToOnes));

        item(
                b,
                COLUMN,
                "The columns are called as the DSL names them now - rename them in the database before the new code"
                        + " runs (a Flyway migration of `ddl { migration }` does), and in SQL you wrote yourself:",
                renamedColumns(namedColumns));

        if (enumKeys != null) b.append('\n').append(enumKeys);

        item(b, TEXT, TEXT_SAYS, texts);

        List<String> moves = new ArrayList<String>();
        for (Map.Entry<String, String> en : lifecycles.entrySet()) {
            String[] v = en.getValue().split("\t", -1);
            moves.add("`" + en.getKey() + "`: commands " + backquoted(v[0])
                    + (v.length > 1 && !v[1].isEmpty() ? "; no longer written by a request: " + backquoted(v[1]) : ""));
        }
        item(b, LIFECYCLE, "A client that changed the state with an update calls the command instead:", moves);
        more(
                b,
                "Services of yours that declare a method with a command's name. The generated one is public and returns the"
                        + " DTO: yours with the same parameters does not compile, or takes its place without its checks"
                        + " - remove it, or rename it. A controller of your own at `POST /{id}/<command>` goes too:",
                commandClashes);
        more(
                b,
                "Lines that set the state on a DTO, which a save or an update no longer stores - call the command:",
                stateWrites);
        if (!moves.isEmpty()) {
            b.append(
                            "\nA row made before without a state has none, and every command refuses it: set the column to the")
                    .append(" initial state in SQL.\n");
        }

        List<String> rows = new ArrayList<String>();
        for (Map.Entry<String, String> en : carriedRows.entrySet()) {
            String[] v = en.getValue().split(", ", 2);
            rows.add("`" + en.getKey() + "` now carries `" + v[0] + "`" + (v.length > 1 ? " (" + v[1] + ")" : ""));
        }
        item(b, NESTED, "Responses gain these rows; `config: nestedRows: public` keeps them out as 3.0 did:", rows);

        List<String> values = new ArrayList<String>();
        for (Map.Entry<String, String> en : embeddedDtos.entrySet()) {
            values.add("`" + en.getKey() + "` now holds `" + en.getValue() + "`");
        }
        item(
                b,
                EMBEDDED,
                "DTO fields 3.0 left out, now copied both ways (an update keeps the parts it does not send) - remove a"
                        + " copy you added by hand:",
                values);

        List<String> search = new ArrayList<String>();
        for (Map.Entry<String, String> en : searchDtos.entrySet()) {
            search.add("`" + en.getKey() + "`: " + en.getValue());
        }
        if (searchCompared) {
            item(
                    b,
                    SEARCH,
                    "Search DTOs whose properties differ from the last build (`.elasticore/generated-base.zip`)"
                            + " - from 3.1, or from a DSL change since; the TypeScript `XxxSrchDTO.ts` changes the same way:",
                    search);
        } else {
            b.append("\n### ")
                    .append(SEARCH)
                    .append("\n\n")
                    .append("Not compared: the project has no `.elasticore/generated-base.zip` (merge = false). After"
                            + " the build, read the diff of the search DTO files.\n");
        }

        List<String> words = new ArrayList<String>();
        for (Map.Entry<String, String> en : wordsSearches.entrySet()) {
            String[] v = en.getValue().split("\t", -1);
            int dot = en.getKey().lastIndexOf('.');
            String entity = dot > 0 ? en.getKey().substring(0, dot) : en.getKey();
            String property = dot > 0 ? en.getKey().substring(dot + 1) : "";
            words.add("the search of `" + entity + "` by `" + property + "` (mode: " + v[0] + "): now looks in "
                    + backquoted(v.length > 1 ? v[1] : ""));
        }
        item(
                b,
                WORDS,
                "A search that sends these now narrows; 3.0 left the condition out and matched every row:",
                words);

        List<String> kept = new ArrayList<String>();
        for (Map.Entry<String, String> en : transients.entrySet()) {
            kept.add("`" + en.getKey() + "`: no longer in the " + en.getValue());
        }
        item(
                b,
                TRANSIENT,
                "Fields 3.0 stored though they say `@transient`, and 3.1 keeps in memory alone - take the word off a"
                        + " field whose values you keep, before you build:",
                kept);

        item(
                b,
                WARNINGS,
                "DSL warnings `-Pstrict` now fails on - fix the spelling, or write what `@relation` meant:",
                unknownAnnotations);

        item(b, REMOVED, "Notices - the build passes; write the replacement, then delete the declaration:", notices);

        item(
                b,
                ROOT_ENV,
                "Read from 3.1 and inherited by every domain of its folder (the build prints the count) - a"
                        + " `config: nestedRows` written only there was not read by 3.0 either:",
                rootEnvs);

        item(
                b,
                FIELD_ERRORS,
                "Edited `ApiErrors` files the build leaves as they are - they answer without `values`"
                        + " until you take over the change:",
                apiErrorsKept);

        b.append("\n### Not computed here\n\n");
        b.append("- ")
                .append(FIELD_ERRORS)
                .append(": every `fieldErrors` entry gains `values`, and a message"
                        + " written with `{0}` says the field's label.\n");
        b.append("- ")
                .append(TYPESCRIPT)
                .append(
                        ": the check does not run the TypeScript client (`elcore3ts`); an"
                                + " enumeration with other columns gains `XxxColumns`, and `apiSupport.ts` gains `fieldValues`.\n");
        b.append("- ")
                .append(SMALLER)
                .append(": contract tests (`testCode: contract`) gain cases; fewer search"
                        + " warnings under MyBatis and MongoDB.\n");
        return b.toString();
    }

    /** The warnings of LineText among those of the run. */
    static List<String> texts(List<String> warned) {
        List<String> out = new ArrayList<String>();
        for (String w : warned) {
            if (w.contains(io.elasticore.base.model.loader.module.LineText.SAID)) out.add(w.trim());
        }
        return out;
    }

    /** What the list of those lines says first. */
    static final String TEXT_SAYS = "An annotation named in the text after `--` was read as if it stood before it. The"
            + " 3.0 code reads none there, so what it did is\ngone: an API, a guard, a column. Write it before the"
            + " `--` where it is meant, or without the `@`:";

    private static final String INVERSE_SAYS = "Copy the data to the owning side before you drop the old column:";

    /** The inverse sides of the one-to-one relations recorded, a line each. */
    private static List<String> inverseColumns(Map<String, String> recorded) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> en : recorded.entrySet()) {
            String[] v = en.getValue().split("\t", -1);
            out.add("`" + en.getKey() + "`: no column of its own in `" + v[0] + "` any more; the relation is the"
                    + " key column of `" + (v.length > 1 ? v[1] : "") + "`");
        }
        return out;
    }

    /** The same as a section of its own, for a project that 2.x generated: 2.x gave both sides a column too. */
    static String inverseSection(Map<String, String> recorded) {
        if (recorded.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        item(b, ONE_TO_ONE, INVERSE_SAYS, inverseColumns(recorded));
        return b.toString();
    }

    /** The same as a section of its own, for a project that 2.x generated. */
    static String textSection(List<String> texts) {
        StringBuilder b = new StringBuilder();
        item(b, TEXT, TEXT_SAYS, texts);
        return b.toString();
    }

    /** The columns that have the number of a constant where the new code looks for its code, and what to run. */
    static String enumKeys(String columns, String sql) {
        return "### " + ENUM_KEY
                + "\n\nThe rows made before have the constant's number, and the new code finds a row by the"
                + " code only. Run what fits your tables\nbefore it runs:\n\n- "
                + columns.replace("; ", "\n- ") + "\n\n```sql\n" + sql + "```\n";
    }

    /** The columns NamedColumns recorded, a line each. */
    static List<String> renamedColumns(Map<String, String> recorded) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> en : recorded.entrySet()) {
            String[] v = en.getValue().split("\t", -1);
            out.add("`" + en.getKey() + "`: column `" + v[0] + "` is now `" + v[1] + "`"
                    + (v.length > 2 ? " (" + v[2] + ")" : ""));
        }
        return out;
    }

    private static void item(StringBuilder b, String title, String what, List<String> items) {
        b.append("\n### ").append(title).append("\n\n");
        if (items.isEmpty()) {
            b.append("None found.\n");
            return;
        }
        b.append(what).append("\n\n");
        for (String i : items) b.append("- ").append(i).append('\n');
    }

    /** A second list of an item, where there is anything to list. */
    private static void more(StringBuilder b, String what, List<String> items) {
        if (items.isEmpty()) return;
        b.append('\n').append(what).append("\n\n");
        for (String i : items) b.append("- ").append(i).append('\n');
    }

    /**
     * One gRPC client method as GrpcStubRules records it (UpgradeNotes.Kind.GRPC_CLIENT): what it takes and returns
     * now, where 3.0 took and returned the messages.
     */
    static String grpcMethod(String key, String value) {
        String[] v = value.split("\t", -1);
        String in = v[0];
        String out = v.length > 1 ? v[1] : "";
        List<String> parts = new ArrayList<String>();
        if ("-".equals(in)) parts.add("takes no parameter (3.0: `_Empty request`)");
        else if (!in.isEmpty()) parts.add("takes `" + in + "`");
        if (!out.isEmpty()) parts.add("returns `" + out + "`");
        return "`" + key + "`: " + String.join(", ", parts);
    }

    /**
     * The gRPC client methods recorded (UpgradeNotes.Kind.GRPC_CLIENT) but those of a client the build leaves as the
     * developer's own, SKIP(user-owned) - a 2.x client kept on 3.0: nothing that calls it changes. statuses: each
     * file's status by its path, as the run printed it.
     */
    static Map<String, String> grpcClientsChanging(Map<String, String> methods, Map<String, String> statuses) {
        Set<String> kept = new java.util.HashSet<String>();
        for (Map.Entry<String, String> en : statuses.entrySet()) {
            if (!en.getValue().startsWith("SKIP(user-owned")) continue;
            String file = en.getKey().substring(en.getKey().lastIndexOf('/') + 1);
            int dot = file.lastIndexOf('.');
            kept.add(dot > 0 ? file.substring(0, dot) : file);
        }
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> en : methods.entrySet()) {
            int dot = en.getKey().lastIndexOf('.');
            if (!kept.contains(dot > 0 ? en.getKey().substring(0, dot) : en.getKey()))
                out.put(en.getKey(), en.getValue());
        }
        return out;
    }

    private static String backquoted(String list) {
        if (list == null || list.trim().isEmpty()) return "(none)";
        List<String> out = new ArrayList<String>();
        for (String s : list.split(",", -1)) {
            if (!s.trim().isEmpty()) out.add("`" + s.trim() + "`");
        }
        return String.join(", ", out);
    }

    // ---- search DTOs

    private static final Pattern JAVA_FIELD = Pattern.compile(
            "(?m)^\\s*(?:@[\\w.]+(?:\\([^)]*\\))?\\s+)*(?:private|protected|public)\\s+(?!static\\b)(?:final\\s+)?"
                    + "[\\w.<>\\[\\], ?]+?\\s+(\\w+)\\s*(?:=[^;]*)?;");
    private static final Pattern KOTLIN_FIELD = Pattern.compile("(?m)^\\s*(?:\\w+\\s+)*va[rl]\\s+`?(\\w+)`?\\s*:");

    /** The properties a search DTO source declares, in order: its fields (Java) or properties (Kotlin). */
    static Set<String> properties(String source, boolean kotlin) {
        Set<String> out = new LinkedHashSet<String>();
        Matcher m = (kotlin ? KOTLIN_FIELD : JAVA_FIELD).matcher(source);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** Whether a cache key names a source whose properties are read. */
    private static boolean isSource(String key) {
        return key.endsWith(".java") || key.endsWith(".kt");
    }

    /**
     * What a search DTO gains and loses against the base 3.0 wrote, or null when its properties are the same - or
     * there is no base. Which files are search DTOs, the run knows: one the DSL declares is not called XxxSrchDTO.
     */
    static String searchDtoChange(String key, String base, String generated) {
        if (base == null || generated == null || !isSource(key)) return null;
        List<String> gained = missing(key, generated, base);
        List<String> lost = missing(key, base, generated);
        if (gained.isEmpty() && lost.isEmpty()) return null;
        StringBuilder b = new StringBuilder();
        if (!gained.isEmpty()) b.append("gains ").append(String.join(", ", gained));
        if (!lost.isEmpty()) {
            if (b.length() > 0) b.append("; ");
            b.append("loses ")
                    .append(String.join(", ", lost))
                    .append(" (a request that still sends it is not refused:" + " the property is ignored)");
        }
        return b.toString();
    }

    /** The properties of the search DTO {@code from} that {@code in} does not have, each between backticks. */
    private static List<String> missing(String key, String from, String in) {
        boolean kotlin = key.endsWith(".kt");
        Set<String> there = properties(in, kotlin);
        List<String> out = new ArrayList<String>();
        for (String p : properties(from, kotlin)) if (!there.contains(p)) out.add("`" + p + "`");
        return out;
    }

    /** What the build that takes a property off a search DTO says of it, or null: no request is refused for it. */
    static String lostFromSearch(String key, String base, String generated) {
        if (base == null || generated == null || !isSource(key)) return null;
        List<String> lost = missing(key, base, generated);
        return lost.isEmpty()
                ? null
                : "the search DTO " + key + " no longer has " + String.join(", ", lost) + ". A request that still sends"
                        + " one is not refused: the property is ignored, and the search finds more. Change the screens"
                        + " that send it.";
    }

    // ---- the clean and plain methods

    /**
     * The owned services that declare a method named as one of the CoreService's new pair. pairs: Entity#method ->
     * the row type, as HtmlRules records them; sources: the project's sources by path. An owned service is a class
     * that extends EntityCoreService (Java) or : EntityCoreService (Kotlin).
     */
    static List<String> cleanClashes(Map<String, String> pairs, Map<String, String> sources) {
        return clashes(
                pairs,
                sources,
                (method, kotlin) -> kotlin
                        ? "protected open fun " + method[0] + "(row: " + method[1] + ", html: String?): String?"
                        : "protected String " + method[0] + "(" + method[1] + " row, String html)");
    }

    /**
     * The same for the methods every CoreService has for its extension service to override (ServiceHooks). hooks:
     * Entity#method -> the generated one's signature.
     */
    static List<String> hookClashes(Map<String, String> hooks, Map<String, String> sources) {
        return clashes(hooks, sources, (method, kotlin) -> method[1]);
    }

    /** The same for the commands of a layered lifecycle. commands: Entity#command -> the DTO it answers. */
    static List<String> commandClashes(Map<String, String> commands, Map<String, String> sources) {
        return clashes(
                commands,
                sources,
                (method, kotlin) -> kotlin
                        ? "fun " + method[0] + "(id): " + method[1]
                        : "public " + method[1] + " " + method[0] + "(id)");
    }

    /** signature: the generated method's, from its name and the value recorded for it, and whether the source is Kotlin. */
    private static List<String> clashes(
            Map<String, String> generated,
            Map<String, String> sources,
            java.util.function.BiFunction<String[], Boolean, String> signature) {
        Map<String, List<String[]>> byEntity = new LinkedHashMap<String, List<String[]>>();
        for (Map.Entry<String, String> en : generated.entrySet()) {
            int hash = en.getKey().indexOf('#');
            if (hash <= 0) continue;
            String entity = en.getKey().substring(0, hash);
            List<String[]> methods = byEntity.get(entity);
            if (methods == null) {
                methods = new ArrayList<String[]>();
                byEntity.put(entity, methods);
            }
            methods.add(new String[] {en.getKey().substring(hash + 1), en.getValue()});
        }
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, List<String[]>> en : byEntity.entrySet()) {
            String core = Pattern.quote(en.getKey() + "CoreService");
            Pattern extendsCore = Pattern.compile(
                    "(?:\\bextends\\s+(?:[\\w.]+\\.)?" + core + "\\b)|(?:[:,]\\s*(?:[\\w.]+\\.)?" + core + "\\s*\\()");
            for (Map.Entry<String, String> src : new TreeMap<String, String>(sources).entrySet()) {
                String text = src.getValue();
                if (text == null || !extendsCore.matcher(text).find()) continue;
                boolean kotlin = src.getKey().endsWith(".kt");
                for (String[] method : en.getValue()) {
                    if (!declares(text, method[0], kotlin)) continue;
                    out.add("`" + src.getKey() + "`: `" + method[0] + "` - the generated one is `"
                            + signature.apply(method, kotlin) + "`");
                }
            }
        }
        return out;
    }

    private static final Set<String> NOT_A_TYPE = new java.util.HashSet<String>(
            java.util.Arrays.asList("return", "else", "new", "throw", "case", "yield", "await"));

    /** Whether the source declares a method of that name - not only calls it. */
    static boolean declares(String text, String method, boolean kotlin) {
        String name = Pattern.quote(method);
        // A comment that names the method is no declaration: block comments and line comments go first.
        String source = text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\n]*", "");
        if (kotlin)
            return Pattern.compile("\\bfun\\s+" + name + "\\s*\\(")
                    .matcher(source)
                    .find();
        Matcher m = Pattern.compile("(?m)^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:(?:public|protected|private|static|final"
                        + "|synchronized|abstract)\\s+)*([A-Za-z_][\\w.<>\\[\\]?, ]*?)\\s+" + name + "\\s*\\(")
                .matcher(source);
        while (m.find()) {
            String type = m.group(1).trim();
            if (!NOT_A_TYPE.contains(type)) return true;
        }
        return false;
    }
}
