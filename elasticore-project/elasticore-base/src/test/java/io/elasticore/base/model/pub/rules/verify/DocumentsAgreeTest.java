package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.RulesConfig;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.yaml.snakeyaml.Yaml;

/**
 * Whatever the generator writes about a field says the same of it: the OpenAPI annotations of the DTO, GET /schema/info,
 * the TypeScript client and the semantic model. Every mark that says what a request sets or an answer shows, alone and with
 * each other one, required or not. What a running application does with them is EveryMarkTest's (elasticore-behavior).
 */
public class DocumentsAgreeTest {

    /** What a mark says: whether a create sets the field, whether an update does, whether an answer shows it. */
    private static final class Mark {
        final String line;
        final boolean created;
        final boolean updated;
        final boolean shown;

        Mark(String line, boolean created, boolean updated, boolean shown) {
            this.line = line;
            this.created = created;
            this.updated = updated;
            this.shown = shown;
        }
    }

    private static final Map<String, Mark> MARKS = new LinkedHashMap<String, Mark>();

    static {
        MARKS.put("pl", new Mark("", true, true, true));
        MARKS.put("ro", new Mark("@readonly", false, false, true));
        MARKS.put("ni", new Mark("@noinput", false, false, true));
        MARKS.put("wo", new Mark("@writeonly", true, true, false));
        MARKS.put("nt", new Mark("@nooutput", true, true, false));
        MARKS.put("pw", new Mark("@password", true, true, false));
        MARKS.put("ji", new Mark("@jsonignore", false, false, false));
        MARKS.put("vr", new Mark("@view(r)", false, false, true));
        MARKS.put("vw", new Mark("@view(cu)", true, true, false));
        MARKS.put("vc", new Mark("@view(cr)", true, false, true));
        MARKS.put("vu", new Mark("@view(ur)", false, true, true));
        MARKS.put("fx", new Mark("@updatable(false)", true, true, true));
        MARKS.put("nb", new Mark("@notblank", true, true, true));
        MARKS.put("df", new Mark("@default(\"d\")", true, true, true));
    }

    /** The fields, by name: a mark, or two of them, and an x before them where the field is required ("!"). */
    private static List<String> names(boolean ofAValueObject) {
        List<String> marks = new ArrayList<String>(MARKS.keySet());
        // Refused there: a value object has no service that would hash it.
        if (ofAValueObject) marks.remove("pw");
        List<String> names = new ArrayList<String>();
        for (int i = 0; i < marks.size(); i++) {
            names.add(marks.get(i));
            for (int j = i + 1; j < marks.size(); j++) {
                // A field says one @view, and nothing beside a mark that is none.
                boolean views = marks.get(i).startsWith("v") && marks.get(j).startsWith("v");
                if (i > 0 && !views) names.add(marks.get(i) + marks.get(j));
            }
        }
        for (String name : new ArrayList<String>(names)) names.add("x" + name);
        return names;
    }

    private static List<String> marksOf(String name) {
        String marks = name.startsWith("x") ? name.substring(1) : name;
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < marks.length(); i += 2) out.add(marks.substring(i, i + 2));
        return out;
    }

    /** What the marks say together: words of "required readOnly writeOnly", or "nowhere". */
    private static String expected(String name, boolean whole) {
        boolean created = true;
        boolean updated = true;
        boolean shown = true;
        for (String mark : marksOf(name)) {
            Mark m = MARKS.get(mark);
            // A value object is sent whole: of its fields' views only read counts.
            if (!whole || !mark.startsWith("v")) {
                created &= m.created;
                updated &= m.updated;
            }
            shown &= m.shown;
        }
        if (!created && !updated) return shown ? "readOnly" : "nowhere";
        boolean asked = (name.startsWith("x") || name.contains("nb")) && created && !name.contains("df");
        return ((asked ? "required " : "") + (shown ? "" : "writeOnly")).trim();
    }

    private static String fields(boolean ofAValueObject) {
        StringBuilder out = new StringBuilder();
        for (String name : names(ofAValueObject)) {
            out.append("      ").append(name).append(": string(100)").append(name.startsWith("x") ? "!" : "");
            for (String mark : marksOf(name)) out.append(' ').append(MARKS.get(mark).line);
            out.append('\n');
        }
        return out.toString();
    }

    /** What the persistence layer, the lifecycle, the domain model and a relation set, of a root with a behaviour class. */
    private static final String DEAL = String.join(
            "\n",
            "  Deal:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      dealId: long @id @sequence",
            "      name: string(20)! @editable",
            "      kept: string(20)!",
            "      count: int @editable",
            "      version: long @jpa:Version",
            "      made: datetime @jpa:org.springframework.data.annotation.CreatedDate",
            "      gone: datetime @deleted",
            "      snap: string(100) @snapshot(maker.name)",
            "      twice: int @compute(count * 2)",
            "      doneAt: datetime @stamp(DONE)",
            "      own: string(20) @behavior",
            "      stage: Stage",
            "      maker: Maker @ManyToOne",
            "      told: Maker @ManyToOne @writeonly",
            "      seen: Maker @ManyToOne @readonly",
            "    states:",
            "      stage:",
            "        initial: OPEN",
            "        finish: OPEN -> DONE",
            "");

    private static final String MODEL = String.join(
                    "\n",
                    "enumeration:",
                    "  Stage:",
                    "    meta: enum @db(code) @json(code)",
                    "    fields:",
                    "      code: string(3) @code",
                    "      label: string(20)",
                    "    enum:",
                    "      OPEN: OPN, Open",
                    "      DONE: DON, Done",
                    "entity:",
                    "  Maker:",
                    "    meta: entity @root @editable @expose(20)",
                    "    fields:",
                    "      makerId: long @id @sequence",
                    "      name: string(100)",
                    "  Pane:",
                    "    meta: entity @embeddable @dto @jsonview",
                    "    fields:",
                    "")
            + fields(true)
            + String.join(
                    "\n",
                    "  Sill:",
                    "    meta: entity @root @editable @expose(20)",
                    "    fields:",
                    "      sillId: long @id @sequence",
                    "      pane: Pane @Embedded",
                    "  Veil:",
                    "    meta: entity @root @editable @expose(20) @jsonview",
                    "    fields:",
                    "      veilId: long @id @sequence",
                    "")
            + fields(false)
            + DEAL;

    private static final String EXPORT = RulesConfig.PROP_RULES_ADD;

    private static GeneratedProject generated(String architecture, String language, String mode) throws Exception {
        String saved = System.getProperty(EXPORT);
        System.setProperty(EXPORT, "ossie-export");
        try {
            return GeneratedProject.ok(architecture, language, mode, "    schemaInfo: model\n", MODEL);
        } finally {
            if (saved == null) System.clearProperty(EXPORT);
            else System.setProperty(EXPORT, saved);
        }
    }

    @ParameterizedTest(name = "{0}, {1}, {2}")
    @CsvSource({
        "layered, java, jpa",
        "hexagonal, kotlin, jpa",
        "ddd, java, jpa",
        "layered, kotlin, mybatis",
        "hexagonal, java, mybatis",
        "layered, java, mongo",
        "ddd, kotlin, mongo"
    })
    @DisplayName("the DTO, /schema/info, the TypeScript client and the semantic model say the same of every field")
    public void everyDocument(String architecture, String language, String mode) throws Exception {
        List<String> wrong = new ArrayList<String>();
        try (GeneratedProject server = generated(architecture, language, mode);
                GeneratedProject client = GeneratedProject.typescript(architecture, mode, MODEL)) {
            Map<String, String> veil = agreed(wrong, server, client, "Veil");
            for (String field : names(false)) {
                same(wrong, field + " in /schema/info", expected(field, false), veil.getOrDefault(field, "nowhere"));
            }
            Map<String, String> deal = agreed(wrong, server, client, "Deal");
            Map<String, String> expected = new LinkedHashMap<String, String>();
            expected.put("version", "version");
            expected.put("name", "required");
            for (String field : new String[] {"made", "gone", "stage", "doneAt"}) expected.put(field, "readOnly");
            // The domain rule sets write these; a layered service stores what a request sends.
            for (String field : new String[] {"snap", "twice", "own"}) {
                expected.put(field, architecture.equals("layered") ? "" : "readOnly");
            }
            for (Map.Entry<String, String> f : expected.entrySet()) {
                same(wrong, "Deal." + f.getKey(), f.getValue(), deal.get(f.getKey()));
            }
            // The columns of the table: what no answer shows is none of the model's.
            if (!mode.equals("mongo")) {
                Set<String> ofVeil = exported(server, "Veil");
                for (String field : names(false)) {
                    same(
                            wrong,
                            field + " in the semantic model",
                            shown(expected(field, false)),
                            ofVeil.contains(field));
                }
                Set<String> ofSill = exported(server, "Sill");
                for (String field : names(true)) {
                    same(
                            wrong,
                            "pane." + field + " in the semantic model",
                            shown(expected(field, true)),
                            ofSill.contains(field));
                }
            }
            // Held as itself it is sent whole; layered JPA alone holds its DTO, whose views count as the row's do.
            String type = architecture.equals("layered") && mode.equals("jpa") ? "PaneDTO" : "Pane";
            same(wrong, "the type of SillDTO.pane", type, typeOfPane(server));
            same(wrong, "the type of the client's SillDTO.pane", type, typeOfPane(client));
            // What a file of the client imports is a file of the client.
            for (String file : new String[] {"SillDTO", "VeilDTO", "DealDTO", type}) {
                Matcher from = IMPORTED.matcher(client.file(file));
                while (from.find()) assertNotNull(client.file(from.group(1)), file + " imports " + from.group(1));
            }
            Map<String, String> pane = described(client, type, "Pane");
            for (String field : names(true)) {
                String said = pane.getOrDefault(field, "nowhere");
                same(
                        wrong,
                        type + "." + field + " in the TypeScript client",
                        expected(field, type.equals("Pane")),
                        said);
            }
        }
        assertEquals(Collections.emptyList(), wrong);
    }

    private static final Pattern PANE = Pattern.compile("(?m)\\b(Pane\\w*) pane;|\\bpane\\s*\\??:\\s*(Pane\\w*)");

    private static final Pattern IMPORTED = Pattern.compile("(?m)^import .* from '\\./(?:.*/)?(\\w+)';?$");

    private static String typeOfPane(GeneratedProject p) throws Exception {
        Matcher m = PANE.matcher(p.file("SillDTO"));
        assertTrue(m.find(), p.file("SillDTO"));
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    /** What /schema/info says of each field of the entity, once the DTO and the TypeScript client say the same. */
    private static Map<String, String> agreed(
            List<String> wrong, GeneratedProject server, GeneratedProject client, String entity) throws Exception {
        Map<String, String> info = schemaInfo(server, entity);
        Map<String, String> dto = annotated(server, entity + "DTO");
        Map<String, String> typescript = described(client, entity + "DTO", entity);
        Set<String> all = new TreeSet<String>(info.keySet());
        all.addAll(dto.keySet());
        all.addAll(typescript.keySet());
        for (String field : all) {
            String said = info.getOrDefault(field, "nowhere");
            same(wrong, entity + "." + field + " in the DTO", said, dto.getOrDefault(field, "nowhere"));
            same(
                    wrong,
                    entity + "." + field + " in the TypeScript client",
                    said,
                    typescript.getOrDefault(field, "nowhere"));
        }
        return info;
    }

    private static boolean shown(String said) {
        return !said.contains("writeOnly") && !said.equals("nowhere");
    }

    private static void same(List<String> wrong, String what, Object expected, Object said) {
        if (!expected.equals(said)) wrong.add(what + ": " + said + ", not " + expected);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> at(Object map, String... path) {
        for (String key : path) map = ((Map<String, Object>) map).get(key);
        return (Map<String, Object>) map;
    }

    private static String words(boolean required, boolean readOnly, boolean writeOnly, boolean version) {
        return ((required ? "required " : "")
                        + (readOnly ? "readOnly " : "")
                        + (writeOnly ? "writeOnly " : "")
                        + (version ? "version" : ""))
                .trim();
    }

    /** What GET /schema/info answers from. */
    private static Map<String, String> schemaInfo(GeneratedProject p, String entity) throws Exception {
        String json = p.named("crm-schema.json");
        assertNotNull(json, p.log);
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Object> f :
                at(new Yaml().load(json), "entities", entity, "fields").entrySet()) {
            Map<String, Object> said = at(f.getValue());
            out.put(
                    f.getKey(),
                    words(
                            Boolean.TRUE.equals(said.get("required")),
                            Boolean.TRUE.equals(said.get("readOnly")),
                            Boolean.TRUE.equals(said.get("writeOnly")),
                            Boolean.TRUE.equals(said.get("version"))));
        }
        return out;
    }

    private static final Pattern DECLARED = Pattern.compile("(?:private\\s.*\\s|\\b(?:var|val)\\s+)(\\w+)\\s*[:=;].*");

    /** What springdoc reads off the DTO: the annotations above each field. */
    private static Map<String, String> annotated(GeneratedProject p, String dto) throws Exception {
        Map<String, String> out = new LinkedHashMap<String, String>();
        StringBuilder above = new StringBuilder();
        for (String line : p.file(dto).split("\n")) {
            Matcher declared = DECLARED.matcher(line.trim());
            if (line.trim().startsWith("@") || !declared.matches()) {
                above.append(line).append('\n');
                continue;
            }
            String said = above.toString();
            above.setLength(0);
            if (!said.contains("@Schema(") && !said.contains("@field:Schema(") && !said.contains("@get:Schema("))
                continue;
            if (said.contains("hidden = true")) continue;
            boolean readOnly = said.contains("AccessMode.READ_ONLY");
            // Of a field no request sets, REQUIRED says that every answer has it.
            boolean required = said.contains("RequiredMode.REQUIRED") && !readOnly;
            out.put(
                    declared.group(1),
                    words(
                            required,
                            readOnly,
                            said.contains("Access.WRITE_ONLY"),
                            said.contains("an update sends it back")));
        }
        return out;
    }

    private static final Pattern DESCRIBED = Pattern.compile("(?m)^    (\\w+): \\{ (.*) \\},$");

    /** What the TypeScript client's XxxFields says, once the interface declares the field. */
    private static Map<String, String> described(GeneratedProject p, String file, String name) throws Exception {
        String text = p.file(file);
        assertNotNull(text, file + "\n" + p.log);
        int from = text.indexOf("export const " + name + "Fields = {");
        assertTrue(from > 0, text);
        Map<String, String> out = new LinkedHashMap<String, String>();
        Matcher m = DESCRIBED.matcher(text.substring(from, text.indexOf("} as const;", from)));
        while (m.find()) {
            String said = m.group(2);
            out.put(
                    m.group(1),
                    words(
                            said.contains("required: true"),
                            said.contains("readOnly: true"),
                            said.contains("writeOnly: true"),
                            said.contains("version: true")));
        }
        return out;
    }

    /** The columns the semantic model has of the entity. */
    @SuppressWarnings("unchecked")
    private static Set<String> exported(GeneratedProject p, String entity) throws Exception {
        String yaml = p.named("semantic_model.yml");
        assertNotNull(yaml, p.log);
        Set<String> out = new TreeSet<String>();
        for (Object dataset : (List<Object>) at(new Yaml().load(yaml)).get("datasets")) {
            if (!entity.equals(at(dataset).get("name"))) continue;
            for (Object field : (List<Object>) at(dataset).get("fields"))
                out.add((String) at(field).get("name"));
        }
        assertTrue(!out.isEmpty(), yaml);
        return out;
    }
}
