package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What names a row by its key - ports, adapters, services, controllers - for keys that are no long and no string. */
public class KeyKindsTest {

    private static final String[] MODES = {"jpa", "mybatis", "mongo"};
    private static final String[] ARCHITECTURES = {"layered", "ddd", "hexagonal"};

    /**
     * Every kind of key the DSL has, for the tests of what refers to an entity: its name, the lines of the key, and what
     * the entity's own line has beside. The entities and the enumeration they name are KEYED_BY and LEVELS.
     */
    public static final String[][] KEYS = {
        {"generated", "keyOf: int @id @sequence", ""},
        {"date", "keyOf: date @id", ""},
        {"biginteger", "keyOf: biginteger @id", ""},
        {"enumeration", "keyOf: Level @id", ""},
        {"text", "keyOf: string(20) @id", ""},
        {"genid", "keyOf: string(36) @id @genid", ""},
        {"named", "keyOf: long @id @column(key_no)", ""},
        {"several", "hall: string(10) @id\n      no: int @id", ""},
        {"severalWithAnEnumeration", "level: Level @id\n      no: int @id @column(line_no)", ""},
        {"relation", "bill: Bill @id @OneToOne", ""},
        {"severalWithRelations", "bill: Bill @id @ManyToOne\n      grade: Grade @id @ManyToOne\n      seq: int @id", ""
        },
        {"inherited", "", " @extend(KeyedByOne)"},
        {"severalInherited", "", " @extend(KeyedBySeveral)"},
    };

    /** The entities the keys of KEYS name. */
    public static final String KEYED_BY = entity("Grade", "level: Level @id")
            + entity("Bill", "billId: long @id @sequence")
            + "  KeyedByOne:\n    meta: entity @abstract\n    fields:\n      keyOf: Level @id\n"
            + "  KeyedBySeveral:\n    meta: entity @abstract\n    fields:\n      hall: string(10) @id\n      no: int @id\n";

    /** The line of the key of one field of that kind, without its name. */
    private static String keyOf(String kind) {
        for (String[] key : KEYS) if (key[0].equals(kind)) return key[1].substring("keyOf: ".length());
        throw new IllegalArgumentException(kind);
    }

    private static String entity(String name, String key) {
        return String.join(
                "\n",
                "  " + name + ":",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      " + key,
                "      label: string(20)",
                "");
    }

    @Test
    @DisplayName("Kotlin: an int key is an Int in the port and its adapter, as it is in the service that calls them")
    public void anIntKeyInKotlinPorts() throws Exception {
        String model = "entity:\n" + entity("Coin", "coinId: int @id @sequence") + entity("Bag", "bagNo: int @id");
        for (String mode : MODES) {
            for (String architecture : new String[] {"ddd", "hexagonal"}) {
                String at = mode + " " + architecture;
                try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", mode, "", model)) {
                    for (String[] key : new String[][] {{"Coin", "coinId"}, {"Bag", "bagNo"}}) {
                        String port = p.file(key[0] + "RepositoryPort");
                        assertTrue(
                                port.contains("fun findById(" + key[1] + ": Int): Optional<" + key[0] + ">"),
                                at + port);
                        assertTrue(port.contains("fun existsById(" + key[1] + ": Int): Boolean"), at + port);
                        String adapter = p.file(key[0] + "RepositoryAdapter");
                        assertTrue(
                                adapter.contains(
                                        "override fun findById(" + key[1] + ": Int): Optional<" + key[0] + ">"),
                                at + adapter);
                        assertTrue(
                                adapter.contains("override fun existsById(" + key[1] + ": Int): Boolean"),
                                at + adapter);
                        assertFalse((port + adapter).contains("Integer"), at + port + adapter);
                    }
                }
            }
            // Java names the wrapper, as it did.
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", mode, "", model)) {
                assertTrue(
                        p.file("CoinRepositoryPort").contains("Optional<Coin> findById(Integer coinId);"),
                        p.file("CoinRepositoryPort"));
                assertTrue(
                        p.file("CoinRepositoryAdapter").contains("public boolean existsById(Integer coinId) {"),
                        p.file("CoinRepositoryAdapter"));
            }
        }
    }

    @Test
    @DisplayName("Kotlin: the generated service test asks its repository for a key of its type")
    public void aKeyInAServiceTest() throws Exception {
        String deleted = "      goneAt: datetime @deleted\n      ver: long @jpa:Version\n";
        String[][] keys = {
            {"Coin", keyOf("generated"), "Int", "1"},
            {"Feast", keyOf("date"), "java.time.LocalDate", "java.time.LocalDate.now()"},
            {"Census", keyOf("biginteger"), "java.math.BigInteger", "java.math.BigInteger(\"1\")"},
            {"Rung", keyOf("enumeration"), "Level", "Level.values().first()"},
            {"Bag", keyOf("text"), "String", "\"SampleKeyOf\""},
        };
        StringBuilder model = new StringBuilder("entity:\n");
        for (String[] key : keys)
            model.append(entity(key[0], "keyOf: " + key[1])).append(deleted);
        model.append(LEVELS.substring(LEVELS.indexOf("enumeration:")));
        for (String architecture : ARCHITECTURES) {
            try (GeneratedProject p =
                    GeneratedProject.ok(architecture, "kotlin", "jpa", "    testCode: \"true\"\n", model.toString())) {
                for (String[] key : keys) {
                    String test = p.file(key[0] + "ServiceTest");
                    assertTrue(
                            test.contains("`when`(repository.findById((any(" + key[2] + "::class.javaObjectType) ?: "
                                    + key[3] + ")))"),
                            architecture + "\n" + test);
                    assertFalse(test.contains("any(Integer::class"), architecture + "\n" + test);
                }
                String rung = p.file("RungServiceTest");
                assertTrue(known(rung, "io.acme.crm.domain.model", "Level"), rung);
            }
        }
    }

    /** Grade, with the enumeration of its key: {@code enumeration:} is where the entities end. */
    public static final String LEVELS = String.join(
            "\n",
            "entity:",
            entity("Grade", "level: Level @id") + "enumeration:",
            "  Level:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(1) @code",
            "      name: string(10)",
            "    enum:",
            "      HIGH: H, high",
            "      LOW: L, low",
            "");

    @Test
    @DisplayName(
            "a key of an enumeration: each file that names it imports it, once, and the enumeration's own package does not")
    public void anEnumKeyIsImported() throws Exception {
        for (String mode : MODES) {
            for (String architecture : ARCHITECTURES) {
                for (String language : new String[] {"java", "kotlin"}) {
                    String at = mode + " " + architecture + " " + language + "\n";
                    try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", LEVELS)) {
                        String level = p.file("Level");
                        String pkg = level.substring(
                                        level.indexOf("package ") + 8, level.indexOf("\n", level.indexOf("package ")))
                                .replace(";", "");
                        String[] files = "layered".equals(architecture)
                                ? new String[] {"GradeController", "GradeRepository"}
                                : new String[] {
                                    "GradeController",
                                    "GradeRepository",
                                    "GradeRepositoryPort",
                                    "GradeRepositoryAdapter"
                                };
                        for (String file : files) {
                            String text = p.file(file);
                            assertTrue(names(text, "Level"), at + text);
                            assertTrue(known(text, pkg, "Level"), at + text);
                        }
                        assertFalse(p.file("Grade").contains("import " + pkg + ".Level"), at + p.file("Grade"));
                        assertFalse(level.contains("import " + pkg + "."), at + level);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("a key of an enumeration in the TypeScript client: imported, and the constant's name in the path")
    public void theClientOfAnEnumKey() throws Exception {
        // The JSON has the code, or the name itself: the server reads the name in a path either way.
        for (String model : new String[] {LEVELS, LEVELS.replace(" @json(code)", "")}) {
            for (String mode : MODES) {
                for (String architecture : ARCHITECTURES) {
                    String at = mode + " " + architecture + "\n";
                    try (GeneratedProject p = GeneratedProject.typescript(architecture, mode, model)) {
                        String api = p.file("GradeApi");
                        assertTrue(api.contains("import { Level } from './Level';"), at + api);
                        assertFalse(api.contains("import type { Level }"), at + api);
                        assertTrue(
                                api.contains("seg((Object.keys(Level) as (keyof typeof Level)[])"
                                        + ".find((k) => Level[k] === level) ?? level)"),
                                at + api);
                        assertFalse(api.contains("seg(level)"), at + api);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName(
            "a file that names another entity's enum key imports it: a row's it points at, its root's, its member's")
    public void anotherEntitysEnumKeyIsImported() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                entity("Grade", "level: Level @id")
                        + entity("Pupil", "pupilId: long @id\n      grade: Grade @ManyToOne")
                        + entity(
                                "Book",
                                "bookId: long @id\n      marks: List<Mark> @OneToMany(mappedBy=\"book\") @dtype(List<MarkDTO>)")
                        + "  Mark:\n    meta: entity @aggregate(Book) @dto @expose(20)\n    fields:\n      kept: Level @id\n"
                        + "      book: Book @ManyToOne",
                entity(
                                "Form",
                                "shape: Level @id\n      lines: List<Line> @OneToMany(mappedBy=\"form\") @dtype(List<LineDTO>)")
                        + "  Line:\n    meta: entity @aggregate(Form) @dto @expose(20)\n    fields:\n"
                        + "      lineId: long @id @sequence\n      form: Form @ManyToOne",
                LEVELS.substring(LEVELS.indexOf("enumeration:")));
        for (String mode : MODES) {
            for (String architecture : new String[] {"layered", "ddd"}) {
                for (String language : new String[] {"java", "kotlin"}) {
                    String at = mode + " " + architecture + " " + language + "\n";
                    try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
                        String pkg = p.file("Level").replaceFirst("(?s).*?package ([\\w.]+).*", "$1");
                        for (java.util.Map.Entry<String, String> file :
                                p.files().entrySet()) {
                            if (!file.getKey().matches(".*\\.(java|kt)")) continue;
                            String code = file.getValue()
                                    .replaceAll("(?s)/\\*.*?\\*/", "")
                                    .replaceAll("//[^\n]*|\"[^\"\n]*\"", "")
                                    .replaceAll("(?m)^import .*$|\\." + "Level\\b", "");
                            if (!code.matches("(?s).*\\bLevel\\b.*")) continue;
                            assertTrue(
                                    known(file.getValue(), pkg, "Level"), at + file.getKey() + "\n" + file.getValue());
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("JPA: a key of an enumeration is kept by its code through a type, as no converter is applied to an id")
    public void anEnumKeyIsKeptByItsCode() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                entity("Grade", "level: Level @id")
                        + entity("Pupil", "pupilId: long @id\n      grade: Grade @ManyToOne"),
                "  Mark:",
                "    meta: entity @repository",
                "    fields:",
                "      level: Level @id",
                "      no: int @id",
                "  Seat:",
                "    meta: entity @repository",
                "    fields:",
                "      grade: Grade @id @ManyToOne",
                "      no: int @id",
                "  Plain:",
                "    meta: entity @repository",
                "    fields:",
                "      tone: Tone @id",
                "      level: Level",
                LEVELS.substring(LEVELS.indexOf("enumeration:"))
                        + "  Tone:\n    meta: enum\n    fields:\n      label: string\n    enum:\n      LOUD: loud\n");
        String off = "@Convert(disableConversion = true)";
        for (String language : new String[] {"java", "kotlin"}) {
            String type = "@org.hibernate.annotations.Type(io.elasticore.springboot3.entity.EnumKeyType"
                    + ("java".equals(language) ? ".class)" : "::class)");
            try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
                for (String file : new String[] {"Grade", "Mark", "MarkIdentity", "SeatIdentity"}) {
                    String text = p.file(file);
                    assertTrue(text.contains(type) && text.contains(off), language + "\n" + text);
                    assertFalse(text.contains("EntityConverter"), language + "\n" + text);
                }
                // No key, and a key of an enumeration without a code: as before.
                String plain = p.file("Plain");
                assertFalse(plain.contains("EnumKeyType") || plain.contains(off), plain);
                assertTrue(plain.contains("Level.EntityConverter"), plain);
                assertFalse(p.file("Pupil").contains("EnumKeyType"), p.file("Pupil"));
            }
            // orm.xml has no converter for an <id>: the field keeps what it says, and a relation in a key is no <id>.
            try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "    mapping: xml\n", model)) {
                String grade = p.file("Grade");
                assertTrue(grade.contains("@Id") && grade.contains(off), grade);
                assertTrue(
                        grade.contains("name = \"converter\", value = \"") && grade.contains(".LevelConverter\")"),
                        grade);
                String xml = p.named("orm.xml");
                assertFalse(xml.contains("<id name=\"level\""), xml);
                assertTrue(xml.contains("<many-to-one name=\"grade\" id=\"true\""), xml);
            }
        }
    }

    @Test
    @DisplayName(
            "MyBatis: a key of an enumeration is bound and read through its handler in every statement that names it")
    public void anEnumKeyIsBoundAndReadAsItIsKept() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                entity("Grade", "level: Level @id")
                        + entity("Pupil", "pupilId: long @id\n      grade: Grade @ManyToOne @s(eq)")
                        + entity("Mark", "markId: long @id\n      pupil: Pupil @ManyToOne"),
                entity(
                                "Form",
                                "shape: Level @id\n      lines: List<Line> @OneToMany(mappedBy=\"form\") @dtype(List<LineDTO>)")
                        + "  Line:\n    meta: entity @aggregate(Form) @dto\n    fields:\n      kept: Level @id\n"
                        + "      form: Form @ManyToOne",
                "repository:",
                "  Grade:",
                "    methods:",
                "      - id: findByLevelIn",
                "        params:",
                "          levels: List<Level>",
                "        return: List<Grade>",
                "  Pupil:",
                "    methods:",
                "      - id: findByGrade",
                "        params:",
                "          grade: Grade",
                "        return: List<Pupil>",
                "      - id: ofGrade",
                "        params:",
                "          grade: Grade",
                "        return: List<Pupil>",
                "        nativeQuery: true",
                "        query: \"SELECT * FROM pupil WHERE grade_level = :grade\"",
                LEVELS.substring(LEVELS.indexOf("enumeration:")));
        String handler = "typeHandler=\"io.elasticore.springboot3.mybatis.ConvertedEnumTypeHandler\"";
        for (String architecture : new String[] {"layered", "ddd"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "mybatis", "", model)) {
                    int bound = 0;
                    for (String entity : new String[] {"Grade", "Pupil", "Mark", "Form", "Line"}) {
                        String xml = p.named(entity + "Repository.xml");
                        for (String line : xml.split("\n", -1)) {
                            String at = architecture + " " + language + " " + entity + ": " + line;
                            // Read: each mapping of a column that keeps a level, the row's or a joined one's.
                            if (line.matches(".*<(id|result) property=\"(level|shape|kept|grade_?[lL]evel)\".*"))
                                assertTrue(line.contains(handler), at);
                            // Bound: each parameter compared with such a column, or written into one.
                            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                                            "\\b(level|shape|kept|grade_level|form_shape) (?:=|IN <foreach[^>]*>) ?(#\\{[^}]*})")
                                    .matcher(line);
                            while (m.find()) {
                                bound++;
                                assertTrue(m.group(2).contains("ConvertedEnumTypeHandler"), at);
                            }
                        }
                    }
                    assertTrue(bound > 15, architecture + " " + language + ": " + bound);
                }
            }
        }
    }

    @Test
    @DisplayName("MongoDB: a key of an enumeration is the constant's name in every direction, any other field its code")
    public void anEnumKeyIsItsNameInADocument() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                entity("Grade", "level: Level @id @s(eq)\n      other: Level @s(eq)")
                        + entity("Pupil", "pupilId: long @id\n      grade: Grade @ManyToOne @s(eq)")
                        + entity(
                                "Form",
                                "formId: long @id\n      lines: List<Line> @OneToMany(mappedBy=\"form\") @dtype(List<LineDTO>)")
                        + "  Line:\n    meta: entity @aggregate(Form) @dto\n    fields:\n      kept: Level @id\n"
                        + "      form: Form @ManyToOne",
                LEVELS.substring(LEVELS.indexOf("enumeration:")));
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                String at = architecture + " " + language;
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "mongo", "", model)) {
                    // One converter, on the field that is no key: Spring Data writes an _id past it, and asks through
                    // it.
                    assertEquals(
                            2, p.file("Grade").split("@(field:)?ValueConverter\\(", -1).length, at + p.file("Grade"));
                    assertFalse(p.file("Line").contains("ValueConverter"), at + p.file("Line"));
                    String queries = p.file("GradeRepository");
                    assertTrue(
                            queries.matches(
                                    "(?s).*where\\(\"other\"\\)\\.`?is`?\\(\\S*AttributeValueConverter\\.stored\\(.*"),
                            at + queries);
                    assertTrue(
                            queries.matches("(?s).*where\\(\"level\"\\)\\.`?is`?\\((s\\.getLevel\\(\\)|v)\\).*"),
                            at + queries);
                }
            }
        }
    }

    /** Whether a line of the file's body names the type. */
    private static boolean names(String text, String type) {
        for (String line : text.split("\n", -1)) {
            if (!line.startsWith("import ") && line.matches(".*\\b" + type + "\\b.*")) return true;
        }
        return false;
    }

    /** Whether the file reaches the type: its own package, a wildcard, or one import of it. */
    private static boolean known(String text, String pkg, String type) {
        int imports = 0;
        for (String line : text.split("\n", -1)) {
            String l = line.replace(";", "").trim();
            if (l.equals("package " + pkg) || l.equals("import " + pkg + ".*")) return true;
            if (l.equals("import " + pkg + "." + type)) imports++;
        }
        return imports == 1;
    }

    @Test
    @DisplayName("a model without an enum key imports none")
    public void aStringKeyImportsNothing() throws Exception {
        String model = LEVELS.replace("level: Level @id", "code: string(1) @id\n      level: Level");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model)) {
            assertFalse(p.file("GradeRepositoryPort").contains("Level"), p.file("GradeRepositoryPort"));
            assertFalse(p.file("GradeController").contains("Level"), p.file("GradeController"));
        }
    }

    /** The parameter of each generated method that takes the key, by what the file is; the path and the argument beside it. */
    @Test
    @DisplayName("a key called as the generated methods call something of their own is a parameter with an underscore")
    public void aKeyCalledAsTheMethodsOwn() throws Exception {
        String[] inJava = {
            "e",
            "row",
            "refused",
            "found",
            "entity",
            "command",
            "helper",
            "repository",
            "entityManager",
            "mongo",
            "service"
        };
        String[] inKotlin = {"entity", "command", "helper", "repository", "entityManager", "mongo", "service"};
        for (String language : new String[] {"java", "kotlin"}) {
            boolean kotlin = "kotlin".equals(language);
            StringBuilder model = new StringBuilder("entity:\n");
            java.util.List<String> names =
                    new java.util.ArrayList<String>(java.util.Arrays.asList(kotlin ? inKotlin : inJava));
            for (String name : names) model.append(entity(named(name), name + ": string(20) @id"));
            // The field that holds the controller's service, and two names nothing else has.
            model.append(entity("Lot", "lotService: string(20) @id"));
            names.add("lotService");
            for (String name : new String[] {"id", "key", kotlin ? "e" : "dto"})
                model.append(entity(named(name), name + ": string(20) @id"));
            for (String mode : MODES) {
                for (String architecture : new String[] {"layered", "hexagonal"}) {
                    try (GeneratedProject p = GeneratedProject.ok(
                            architecture, language, mode, "    graphql:\n      enable: true\n", model.toString())) {
                        for (String name : names) {
                            String type = "lotService".equals(name) ? "Lot" : named(name);
                            parameters(p, architecture, kotlin, type, name, name + "_", mode + " " + architecture);
                        }
                        for (String name : new String[] {"id", "key", kotlin ? "e" : "dto"}) {
                            parameters(p, architecture, kotlin, named(name), name, name, mode + " " + architecture);
                        }
                    }
                }
            }
        }
    }

    private static String named(String key) {
        return Character.toUpperCase(key.charAt(0)) + key.substring(1) + "Lot";
    }

    private static void parameters(
            GeneratedProject p,
            String architecture,
            boolean kotlin,
            String type,
            String key,
            String parameter,
            String at)
            throws Exception {
        String controller = p.file(type + "Controller");
        String path =
                "@PathVariable(\"" + key + "\") " + (kotlin ? parameter + ": String" : "String " + parameter) + ")";
        assertEquals(2, occurrences(controller, path), at + "\n" + controller);
        assertTrue(controller.contains("Service.deleteById(" + parameter + ")"), at + "\n" + controller);
        assertTrue(controller.contains("\"/{" + key + "}\""), at + "\n" + controller);

        String service = p.file(type + "CoreService");
        for (String method : new String[] {"findById(", "deleteById("}) {
            String signature =
                    kotlin ? "fun " + method + parameter + ": String?)" : method + "String " + parameter + ") {";
            assertTrue(service.contains(signature), at + " " + signature + "\n" + service);
        }
        String graphql = p.file(type + "GraphQlController");
        String argument = "@Argument(\"" + key + "\") @NotNull "
                + (kotlin ? parameter + ": String" : "String " + parameter) + ")";
        assertEquals(2, occurrences(graphql, argument), at + "\n" + graphql);
        assertTrue(graphql.contains("service.findById(" + parameter + ")"), at + "\n" + graphql);
        if ("layered".equals(architecture)) return;
        for (String file : new String[] {type + "RepositoryPort", type + "RepositoryAdapter"}) {
            String text = p.file(file);
            for (String method : new String[] {"findById(", "existsById("}) {
                String signature = method + (kotlin ? parameter + ": String)" : "String " + parameter + ")");
                assertTrue(text.contains(signature), at + " " + signature + "\n" + text);
            }
        }
        assertTrue(
                p.file(type + "UseCase")
                        .contains("findById(" + (kotlin ? parameter + ": String?)" : "String " + parameter + ")")),
                at + "\n" + p.file(type + "UseCase"));
    }

    private static int occurrences(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    @Test
    @DisplayName("MyBatis: the members of a row with such a key are deleted by the same parameter")
    public void theMembersOfARowWithSuchAKey() throws Exception {
        String model = "entity:\n" + entity("Lot", "row: string(20) @id")
                + "      parts: List<Part> @OneToMany(mappedBy=\"lot\") @dtype(List<PartDTO>)\n"
                + "  Part:\n    meta: entity @aggregate(Lot) @dto\n    fields:\n      partNo: string(20) @id\n      lot: Lot @ManyToOne\n";
        for (String language : new String[] {"java", "kotlin"}) {
            String parameter = "kotlin".equals(language) ? "row" : "row_";
            try (GeneratedProject p = GeneratedProject.ok("layered", language, "mybatis", "", model)) {
                String service = p.file("LotCoreService");
                assertTrue(service.contains(".deleteAllByLot(" + parameter + ")"), service);
                assertEquals(1, occurrences(service, ".deleteAllBy"), service);
            }
        }
    }

    @Test
    @DisplayName("a command names its row by the same parameter, beside the request's own command")
    public void aCommandOfSuchAKey() throws Exception {
        String model =
                "entity:\n  Job:\n    meta: entity @root @expose(20)\n    fields:\n      command: string(20) @id\n"
                        + "      title: string(20) @editable\n      state: Level\n    states:\n      state:\n        initial: LOW\n"
                        + "        raise: LOW -> HIGH\n    commands:\n      rename:\n        to: string(20)!\n"
                        + LEVELS.substring(LEVELS.indexOf("enumeration:"));
        for (String mode : MODES) {
            for (String language : new String[] {"java", "kotlin"}) {
                boolean kotlin = "kotlin".equals(language);
                String parameter = kotlin ? "command_: String" : "String command_";
                for (String architecture : new String[] {"layered", "hexagonal"}) {
                    boolean layered = "layered".equals(architecture);
                    try (GeneratedProject p = GeneratedProject.ok(
                            architecture, language, mode, "    graphql:\n      enable: true\n", model)) {
                        String at = mode + " " + language + " " + architecture + "\n";
                        String service = p.file("JobCoreService");
                        assertTrue(service.contains("raise(" + parameter + ")"), at + service);
                        assertTrue(service.contains("findById(command_)"), at + service);
                        String controller = p.file("JobController");
                        assertTrue(
                                controller.contains("raise(@PathVariable(\"command\") " + parameter + ")"),
                                at + controller);
                        assertTrue(controller.contains("jobService.raise(command_)"), at + controller);
                        String graphql = p.file("JobGraphQlController");
                        assertTrue(
                                graphql.contains("raiseJob(@Argument(\"command\") @NotNull " + parameter + ")"),
                                at + graphql);
                        assertTrue(graphql.contains("service.raise(command_)"), at + graphql);
                        if (layered) continue;
                        assertTrue(
                                service.contains("rename(" + parameter
                                        + (kotlin ? ", command: JobRenameCommand)" : ", JobRenameCommand command)")),
                                at + service);
                        assertTrue(controller.contains("jobService.rename(command_, command)"), at + controller);
                        assertTrue(graphql.contains("service.rename(command_, command)"), at + graphql);
                        assertTrue(
                                p.file("JobUseCase").contains("rename(" + parameter + ", "), at + p.file("JobUseCase"));
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("JPA: a relation in a composite key is its row's key in the key class, which has no column of its own")
    public void aRelationInACompositeKey() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                entity("Grade", "level: Level @id") + entity("Bill", "billId: long @id @sequence"),
                "  Line:",
                "    meta: entity%s @dto",
                "    fields:",
                "      bill: Bill @id @ManyToOne",
                "      grade: Grade @id @ManyToOne",
                "      seq: int @id @column(line_no)",
                "  Seal:",
                "    meta: entity @dto",
                "    fields:",
                "      line: Line @id @ManyToOne",
                "      no: string(3) @id",
                LEVELS.substring(LEVELS.indexOf("enumeration:")).replace("\n    ", "\n    "));
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "jpa", "", String.format(model, " @repository"))) {
            String key = p.file("LineIdentity");
            assertTrue(key.contains("private Long bill;"), key);
            assertTrue(key.contains("private Level grade;"), key);
            assertTrue(key.contains("private Integer seq;"), key);
            // With one @Column here Hibernate adds a column for the relation to the entity's own.
            assertFalse(key.contains("@Column") || key.contains("@ManyToOne"), key);
            assertTrue(p.file("SealIdentity").contains("private LineIdentity line;"), p.file("SealIdentity"));
            assertTrue(p.file("Line").contains("private Bill bill;"), p.file("Line"));
        }
        try (GeneratedProject p =
                GeneratedProject.ok("ddd", "kotlin", "jpa", "", String.format(model, " @repository"))) {
            String key = p.file("LineIdentity");
            // Another aggregate's root is held by its id there: the id is in the key, and the relation is read-only.
            assertTrue(key.contains("var billId: Long? = null"), key);
            assertTrue(key.contains("constructor(billId: Long?, grade: Level?, seq: Int?)"), key);
            String line = p.file("Line");
            assertTrue(
                    line.matches("(?s).*@Id\\s+@Column\\(name = \"bill_bill_id\"\\)\\s+open var billId: Long\\?.*"),
                    line);
            assertFalse(
                    line.matches("(?s).*@Id\\s+@ManyToOne[^\\n]*\\s+@JoinColumn\\(name = \"bill_bill_id\".*"), line);
            assertFalse(key.contains("@Column") || key.contains("@ManyToOne"), key);
        }
        // A member under ddd and hexagonal has no repository, so nothing finds it by such a key: its root holds it.
        String member = String.join(
                "\n",
                "entity:",
                entity("Bill", "billId: long @id @sequence\n      seal: Seal @OneToOne(mappedBy=\"bill\")"),
                "  Seal:",
                "    meta: entity @aggregate(Bill) @repository @dto",
                "    fields:",
                "      bill: Bill @id @OneToOne",
                "      text: string(20)",
                "");
        for (String architecture : new String[] {"ddd", "hexagonal"}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", member)) {
                assertNull(p.file("SealRepository"), architecture);
            }
        }
        // Layered it has one, but for MyBatis, which writes none for the word.
        String alone = member.replace("@aggregate(Bill) ", "@root ").replaceAll("\n      seal: [^\n]*", "");
        for (String mode : MODES) {
            for (String model2 : new String[] {member, alone}) {
                boolean refused = !"mybatis".equals(mode);
                try (GeneratedProject p = GeneratedProject.of("layered", "java", mode, "3", "", model2)) {
                    assertEquals(refused ? 1 : 0, p.code, mode + "\n" + p.log);
                    assertEquals(
                            refused,
                            p.failures
                                    .toString()
                                    .contains("Crm.Seal: its key is the relation bill: Bill, and @repository"),
                            mode + p.failures);
                }
            }
            String served = alone.replace("@repository", "@service");
            try (GeneratedProject p = GeneratedProject.of("layered", "java", mode, "3", "", served)) {
                assertTrue(
                        p.failures.toString().contains("bill: Bill, and @service finds a row by"), mode + p.failures);
            }
        }
        for (String served : new String[] {"service", "expose(20)"}) {
            try (GeneratedProject p =
                    GeneratedProject.of("layered", "java", "jpa", "3", "", String.format(model, " @" + served))) {
                assertEquals(1, p.code, p.log);
                assertTrue(
                        p.failures
                                .toString()
                                .contains("Crm.Line: its composite key holds the relation bill: Bill, grade: Grade"),
                        p.failures.toString());
                assertTrue(p.failures.toString().contains("(billId: long @id)"), p.failures.toString());
            }
        }
    }

    private static final String INHERITED = String.join(
            "\n",
            "entity:",
            "  Base:",
            "    meta: entity @abstract",
            "    fields:",
            "      baseId: %s",
            "  Child:",
            "    meta: entity @root @editable @expose(20) @extend(Base)",
            "    fields:",
            "      label: string(20)",
            "  Quiet:",
            "    meta: entity @extend(Base)",
            "    fields:",
            "      label: string(20)",
            "  Keyless:",
            "    meta: entity @service",
            "    fields:",
            "      label: string(20)",
            "");

    @Test
    @DisplayName("an entity with @expose or @service and no key at all is said to be served by nothing")
    public void anEntityWithoutAKeyIsSaid() throws Exception {
        for (String mode : MODES) {
            for (String key : new String[] {"long @id @sequence", "string(20) @id"}) {
                try (GeneratedProject p =
                        GeneratedProject.ok("layered", "java", mode, "", String.format(INHERITED, key))) {
                    String at = mode + " " + key + "\n" + p.log;
                    assertNull(p.file("KeylessCoreService"), at);
                    assertTrue(
                            p.log.contains(
                                    "[Crm] Keyless: @service gives it no repository, service or controller: it has no"
                                            + " key (@id)"),
                            at);
                    // One that inherits its key is served over JPA, and named by its own warning over the others.
                    assertEquals("jpa".equals(mode), p.file("ChildController") != null, at);
                    assertEquals(
                            !"jpa".equals(mode),
                            p.log.contains(
                                    "[Child] @expose gives it no repository, service or controller over mode: " + mode),
                            at);
                    assertFalse(p.log.contains("Quiet: @") || p.log.contains("Base: @"), at);
                }
            }
        }
    }

    @Test
    @DisplayName("MyBatis: an inherited @sequence key is no generated value beside the key")
    public void anInheritedSequenceIsTheKey() throws Exception {
        String model = String.format(INHERITED, "long @id @sequence");
        try (GeneratedProject p = GeneratedProject.of(
                "layered",
                "java",
                "mybatis",
                "3",
                "",
                model.replace("label: string(20)\n  Quiet", "no: long @sequence\n  Quiet"))) {
            assertEquals(1, p.code, p.log);
            assertTrue(
                    p.failures.toString().contains("Crm.Child: mode: mybatis does not write no: a generated value"),
                    p.log);
            assertFalse(p.failures.toString().contains("baseId: a generated value"), p.log);
        }
    }

    /** With mapping: xml the domain names no persistence, but for such a key: the architecture test knows. */
    @Test
    public void theArchitectureTestLetsACodedKeyNameItsWords() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Metal:",
                "    meta: entity",
                "    fields:",
                "      kind: Kind @id",
                "enumeration:",
                "  Kind:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: string(1)",
                "    enum:",
                "      A: a",
                "");
        String config = "    mapping: xml\n    archTest: true\n";
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                String at = architecture + " " + language;
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", config, model)) {
                    String test = architectureTest(p);
                    assertTrue(test.contains("jakarta[.]persistence[.](Id|Column|Convert)"), at + test);
                    assertTrue(test.contains("A key that is an enumeration stays annotated"), at + test);
                }
                // One kept by its number has a form in the file, and nothing changes.
                String numbered = model.replace("enum @db(code)", "enum");
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", config, numbered)) {
                    assertFalse(architectureTest(p).contains("jakarta[.]"), at);
                }
            }
        }
    }

    private static String architectureTest(GeneratedProject p) throws Exception {
        for (java.util.Map.Entry<String, String> f : p.files().entrySet())
            if (f.getValue().contains("domainNamesNoPersistence") && f.getKey().startsWith("src/test/"))
                return f.getValue();
        throw new AssertionError("no architecture test in " + p.files().keySet());
    }
}
