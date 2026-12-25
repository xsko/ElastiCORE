package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.runtime.DslLoader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A model that cannot be read is said with its file, its line and what to write. A list under entity:, a field without
 * a type or a number for a line ended in the stack trace of a loader's ClassCastException or NullPointerException,
 * which named neither; so did an env.yml without its sections, and an entity whose name is one letter.
 */
public class ModelNotReadTest {

    /** Lines 1 to 6 of a model file, as one that loads. */
    private static final String GOOD = String.join(
            "\n",
            "entity:",
            "  Club:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      clubId: long @id @sequence",
            "      name: string(30)",
            "");

    private static final String ENV = String.join(
            "\n",
            "elasticore:",
            "  enable: true",
            "  config:",
            "    domainName: shop",
            "    mode: jpa",
            "  namespace:",
            "    base: io.acme.shop",
            "");

    private static final String NOT_READ = ": LOAD ERROR - not read, nothing it declares was generated: ";

    private File project;

    @BeforeEach
    void project() throws Exception {
        project = Files.createTempDirectory("elcore-not-read").toFile();
        write("shop/env.yml", ENV);
    }

    /** What follows the good entity (; is a new line), the line that is wrong and what is said of it. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "dto:;  - ClubDTO | 7 | dto: is a list - write each entry by its name, with meta: and fields: under it",
                "dto: ClubDTO | 7 | dto: is text - write each entry by its name, with meta: and fields: under it",
                "dto:;  X: dto | 8 | X is text - write meta: and fields: under it",
                "dto:;  X: | 8 | X has nothing under it - write meta: and fields: under it",
                "dto:;  X:;    meta: [dto] | 9 | meta: of X is a list - write it as text on one line, meta: entity @dto",
                "dto:;  X:;    meta: '' | 9 | meta: of X is empty - write it as text on one line, meta: entity @dto",
                "dto:;  X:;    desc: 2024 | 9 | desc: of X is a number - write it as text on one line, desc: \"...\"",
                "dto:;  X:;    fields:;      - a | 9 | fields: of X is a list - write each one by its name, name:"
                        + " string(30)",
                "dto:;  X:;    fields:;      a: | 10 | X.a has no type - write its type and marks on one line, name:"
                        + " string(30)",
                "dto:;  X:;    fields:;      a: 30 | 10 | X.a is a number - write its type and marks on one line,"
                        + " name: string(30)",
                "dto:;  X:;    fields:;      a: no | 10 | X.a is true or false to YAML - write its type and marks on"
                        + " one line, name: string(30)",
                "dto:;  X:;    fields:;      a:;        b: c | 10 | X.a is a map - write its type and marks on one"
                        + " line, name: string(30)",
                "    commands:;      rename:;        to: | 9 | Club.rename.to has no type - write its type and marks on"
                        + " one line, name: string(30)",
                "    methods:;      - find | 8 | Club.methods[1] is text - write \"- id: findByName\", with params: and"
                        + " return: under it",
                "enumeration:;  - State | 7 | enumeration: is a list - write each entry by its name, with fields: and"
                        + " enum: under it",
                "enumeration:;  State: enum | 8 | State is text - write fields: and enum: under it",
                "enumeration:;  State:;    enum:;      OPEN: | 8 | State has no fields: - name what its constants hold,"
                        + " fields: with code: string(20) under it",
                "enumeration:;  State:;    fields:;      code: string(9);    enum:;      - OPEN | 11 | enum: of State is"
                        + " a list - write one line a constant, OPEN: OP, Open",
                "enumeration:;  State:;    fields:;      code: string(9);    enum:;      OPEN: [a] | 12 | State.OPEN is"
                        + " a list - write its values on one line, OPEN: OP, Open",
                "port: Pay | 7 | port: is text - write each entry by its name, with meta: and methods: under it",
                "port:;  Pay: | 8 | Pay has nothing under it - write meta: and methods: under it",
                "port:;  Pay:;    methods:;      - pay | 9 | methods: of Pay is a list - write each method by its name,"
                        + " with params: and return: under it",
                "port:;  Pay:;    methods:;      pay: | 10 | Pay.pay has nothing under it - write params: and return:"
                        + " under it",
                "port:;  Pay:;    methods:;      pay:;        return:;          a: b | 11 | return: of Pay.pay is a map"
                        + " - write it as text on one line",
                "port:;  Pay:;    methods:;      pay:;        params:;          a: | 12 | Pay.pay.a has no type - write"
                        + " its type and marks on one line, name: string(30)",
                "repository:;  - Club | 7 | repository: is a list - write each entry by its name, with methods: under"
                        + " it",
                "repository:;  Club: x | 8 | Club is text - write methods: under it",
                "repository:;  Club:;    methods:;      - id: find;        params:;          a: | 12 |"
                        + " Club.methods[1].a has no type - write its type and marks on one line, name: string(30)",
                "nothing | 7 | could not find expected ':' - a line is a name, a colon, a blank and its value: name:"
                        + " string(30)",
                "      owner:string(30) | 7 | could not find expected ':' - a line is a name, a colon, a blank and its"
                        + " value: name: string(30)",
                "\town: string(30) | 7 | found character '\\t(TAB)' that cannot start any token - indent with blanks, not"
                        + " with a tab",
                "     own: string(30) | 7 | expected <block end>, but found '<block mapping start>' - its indent is not"
                        + " that of the lines it belongs to",
                "        own: string(30) | 7 | mapping values are not allowed here - the line stands under a value, or"
                        + " its value holds a ': ' - quote it",
                "      own: @id long | 7 | found character '@' that cannot start any token - a type comes before its"
                        + " marks: long @id",
            },
            ignoreLeadingAndTrailingWhitespace = false)
    public void theLineAndWhatToWriteAreSaid(String more, String line, String why) throws Exception {
        String log = refused(GOOD + more.replaceAll(" $", "").replace(";", "\n") + "\n");
        String place = "src/main/resources/blueprint/shop/model/club.yml:" + line.trim();
        assertTrue(log.contains(" * LOAD ERROR: " + place + ": " + why.trim() + ConsoleReset.CODE), log);
        assertTrue(log.contains("  " + place + NOT_READ + why.trim() + ConsoleReset.CODE), log);
    }

    /** The colour code each warning ends with: nothing follows what is said. */
    private static final class ConsoleReset {
        private static final String CODE = io.elasticore.base.util.ConsoleLog.RESET;
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "entity:;  - Club | 1 | entity: is a list - write each entry by its name, with meta: and fields: under"
                        + " it",
                "entity: Club | 1 | entity: is text - write each entry by its name, with meta: and fields: under it",
                "# one;;entity:;  Club: entity | 4 | Club is text - write meta: and fields: under it",
                "entity:;  Club:;    - meta: entity | 2 | Club is a list - write meta: and fields: under it",
                "entity:;  Club:;    meta:;      kind: entity | 3 | meta: of Club is a map - write it as text on one"
                        + " line, meta: entity @dto",
                "hello | 1 | the file is text - write its sections by name",
                "# one;- entity | 2 | the file is a list - write its sections by name",
                "entity:;  Club:;    meta: \"entity;    fields:; | 3 | found unexpected end of stream - a quote is not"
                        + " closed",
            })
    public void aFileOfAnotherShapeIsSaid(String text, String line, String why) throws Exception {
        String log = refused(text.replace(";", "\n") + "\n");
        assertTrue(
                log.contains(" * LOAD ERROR: src/main/resources/blueprint/shop/model/club.yml:" + line + ": " + why),
                log);
    }

    /** Every place of a file, not the first alone; and the files that can be read are still generated. */
    @Test
    public void everyPlaceIsSaidAndTheOtherFilesAreGenerated() throws Exception {
        write("shop/model/pub.yml", GOOD.replace("Club", "Pub").replace("clubId", "pubId"));
        String log = refused(GOOD.replace("string(30)", "30") + "      city:\n");
        assertTrue(log.contains("club.yml:6: Club.name is a number"), log);
        assertTrue(log.contains("club.yml:7: Club.city has no type"), log);
        assertTrue(log.contains("the model check failed (2)"), log);
        assertTrue(new File(project, "src/main/java/io/acme/shop/domain/model/Pub.java").isFile(), log);
    }

    /** schema.yml is of the whole model: a run that could not read a file leaves it as it was. */
    @Test
    public void whatDescribesTheWholeModelStays() throws Exception {
        write("shop/model/pub.yml", GOOD.replace("Club", "Pub").replace("clubId", "pubId"));
        built(GOOD);
        File schema = new File(project, "src/main/resources/blueprint/schema.yml");
        byte[] before = Files.readAllBytes(schema.toPath());
        assertTrue(new String(before, StandardCharsets.UTF_8).contains("  Club:"));
        refused(GOOD.replace("string(30)", "30"));
        assertEquals(
                new String(before, StandardCharsets.UTF_8),
                new String(Files.readAllBytes(schema.toPath()), StandardCharsets.UTF_8));
    }

    /** What the loaders left out without a word: a warning at its line, and the build goes on. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "    commands:;      - rename | 7 | commands: of Club is a list, so it is left out - write each command"
                        + " by its name, ship:",
                "    commands:;      rename: name | 8 | the parameters of Club.rename is text, so it is left out - write"
                        + " each by its name, to: string(30)",
                "    states: OPEN | 7 | states: of Club is text, so it is left out - write the field that has the"
                        + " lifecycle, status:",
                "    states:;      name: OPEN | 8 | the lifecycle of Club.name is text, so it is left out - write"
                        + " initial: and the moves under it",
                "    states:;      name:;        ship: | 9 | Club.name.ship has nothing after it, so it is left out -"
                        + " write the states it moves between, PLACED -> SHIPPED",
                "enumeration:;  State: | 8 | State has nothing under it - it is left out",
                "repository:;  Club:;    methods:;      find: x | 9 | methods: of Club is a map, so it is left out -"
                        + " write a list, - id: findByName",
                "metrics:;  clubs: | 8 | metric clubs has nothing after it, so it is left out - write an aggregate,"
                        + " count(Order)",
                "---;entity:;  Pub: | 8 | the file is read up to the line ---, and this is after it - put it in a file"
                        + " of its own",
            },
            ignoreLeadingAndTrailingWhitespace = false)
    public void whatIsLeftOutIsSaid(String more, String line, String what) throws Exception {
        String log = built(GOOD + more.replaceAll(" $", "").replace(";", "\n") + "\n");
        String said = what.trim();
        String place = "src/main/resources/blueprint/shop/model/club.yml:" + line.trim() + ": ";
        assertTrue(log.contains(place + "[shop] " + said) || log.contains(place + said), log);
    }

    /** A section with nothing under it declares nothing, as a file of comments does. */
    @ParameterizedTest
    @CsvSource({"entity", "dto", "enumeration", "port", "repository", "metrics"})
    public void anEmptySectionDeclaresNothing(String section) throws Exception {
        write("shop/model/later.yml", section + ":\n#  X:\n");
        String log = built(GOOD);
        assertFalse(log.contains("later.yml") || log.contains("DSL validation warnings"), log);
    }

    /** A query whose entity was renamed ended the run in a stack trace, and with it hid every other mistake. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "repository:;  Club:;    methods:;      - id: byId;        query: SELECT c FROM Club c;      - id: names;"
                        + "        return: List<Club>;        query: SELECT c FROM Clubb c | 14 | Club.names: its query"
                        + " reads Clubb, and the domain has no entity of that name - did you mean Club?",
                "repository:;  Club:;    methods:;      - name: all;        query: SELECT c FROM Culb c | 11 | Club.all: its query"
                        + " reads Culb, and the domain has no entity of that name - did you mean Club?",
                "    methods:;      - id: names;        query: SELECT c FROM Zebra c | 9 | Club.names: its query reads"
                        + " Zebra, and the domain has no entity of that name - write the name of one",
                "    methods:;      - query: SELECT c FROM Clubb c | 8 | Club.methods[1]: its query reads Clubb, and the"
                        + " domain has no entity of that name - did you mean Club?",
                // Clxb is as near to Club as to Clab.
                "  Clab:;    meta: entity;    fields:;      clabId: long @id;    methods:;      - id: all;        query:"
                        + " SELECT c FROM Clxb c | 13 | Clab.all: its query reads Clxb, and the domain has no entity of"
                        + " that name - write the name of one",
                // JPQL, as it says: what says nothing is the database's SQL, of any table (PortTablesTest).
                "port:;  Look:;    methods:;      names:;        query: SELECT c FROM Clubb c;        nativeQuery: false"
                        + " | 11 | Look.names: its"
                        + " query reads Clubb, and the domain has no entity of that name - did you mean Club?",
            },
            ignoreLeadingAndTrailingWhitespace = false)
    public void aQueryOfAnEntityThatIsNotThere(String more, String line, String why) throws Exception {
        write("shop/model/pub.yml", GOOD.replace("Club", "Pub").replace("clubId", "pubId") + "      size: Nothing\n");
        String log = refused(GOOD + more.replaceAll(" $", "").replace(";", "\n") + "\n");
        String place = "src/main/resources/blueprint/shop/model/club.yml:" + line.trim() + ": ";
        assertTrue(log.contains(" * LOAD ERROR: " + place + why.trim() + ConsoleReset.CODE), log);
        assertTrue(log.contains("  " + place + "LOAD ERROR - " + why.trim() + ConsoleReset.CODE), log);
        assertTrue(log.contains("the model check failed (1)"), log);
        // The rest of the model is looked over, and generated.
        assertTrue(log.contains("pub.yml:7: [shop] Pub.size: unresolved type 'Nothing'"), log);
        assertTrue(repository("Club").contains("interface ClubRepository"), log);
    }

    /** Until the build stops the repository is written with the method: an edit of it is not merged away. */
    @Test
    public void theMethodOfSuchAQueryStays() throws Exception {
        refused(GOOD + "    methods:\n      - id: names\n        query: SELECT c FROM Clubb c\n");
        assertTrue(repository("Club").contains("List<Club> names("), repository("Club"));
    }

    private String repository(String entity) throws IOException {
        try (Stream<Path> files = Files.walk(project.toPath())) {
            Path found = files.filter(p -> p.endsWith(entity + "Repository.java"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no repository of " + entity));
            return new String(Files.readAllBytes(found), StandardCharsets.UTF_8);
        }
    }

    /** The fields of an order by were looked up for a method name nothing used, and c.name is no field's name. */
    @Test
    public void aQueryMayBeOrdered() throws Exception {
        built(GOOD
                + String.join(
                        "\n",
                        "    methods:",
                        "      - name: named",
                        "        query: SELECT c FROM Club c WHERE c.name = :name order by c.name, c.clubId desc",
                        ""));
        String repository = repository("Club");
        assertTrue(repository.contains("order by c.name, c.clubId desc"), repository);
        assertTrue(repository.contains("List<Club> named("), repository);
    }

    /** The DDL has no table without a column: it said to run elcore3 first, which had just run. */
    @Test
    public void anEntityWithoutFieldsIsSaidWhereItIs() throws Exception {
        String model = GOOD + "  Pub:\n    meta: entity @dto\n  Frame:\n    meta: entity @abstract\n  Place:\n    meta:"
                + " entity @embeddable\n  Bar:\n    meta: entity @extend(Club) @rollup\n";
        assertFalse(built(model).contains("has no fields"), "no DDL is written");
        System.setProperty("elasticore.ddl.databases", "h2");
        try {
            String log = refused(model);
            assertTrue(
                    log.contains(
                            "  src/main/resources/blueprint/shop/model/club.yml:7: [shop] Pub has no fields, so the"
                                    + " DDL has no column for its table - write fields: under it, its key first, pubId: long @id"
                                    + " @sequence" + ConsoleReset.CODE),
                    log);
            assertTrue(log.contains("the model check failed (1)"), log);
            assertFalse(log.contains("run elcore3 first"), log);
        } finally {
            System.clearProperty("elasticore.ddl.databases");
        }
    }

    /** OPEN: 1 for a code that is an int; 01 is the text of the line, not the number it is to YAML. */
    @Test
    public void aConstantWrittenAsANumberIsItsText() throws Exception {
        built(GOOD
                + String.join(
                        "\n",
                        "enumeration:",
                        "  Level:",
                        "    fields:",
                        "      rank: int",
                        "    enum:",
                        "      LOW: 1",
                        "  Kind:",
                        "    fields:",
                        "      code: string(4)",
                        "    enum:",
                        "      FIRST: 01",
                        "      YES: true",
                        "      NO: off",
                        ""));
        assertTrue(read("enums/Level").contains("LOW(1)"), read("enums/Level"));
        assertTrue(read("enums/Kind").contains("FIRST(\"01\")"), read("enums/Kind"));
        assertTrue(read("enums/Kind").contains("YES(\"true\")"), read("enums/Kind"));
        assertTrue(read("enums/Kind").contains("NO(\"off\")"), read("enums/Kind"));
    }

    @Test
    public void aTypeNameMayBeOneLetter() throws Exception {
        String log = built(String.join(
                "\n",
                "entity:",
                "  A:",
                "    meta: entity @dto @expose(20)",
                "    fields:",
                "      aId: long @id @sequence",
                "      up: A @ManyToOne",
                "      parts: List<A> @OneToMany(mappedBy=\"up\")",
                ""));
        assertFalse(log.contains("unresolved type"), log);
        String entity = new String(Files.readAllBytes(source("domain/model/A").toPath()), StandardCharsets.UTF_8);
        assertTrue(entity.contains("private A up;") && entity.contains("List<A> parts"), entity);
    }

    /** env.yml: what is said, without a stack trace, and nothing is written. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "elasti:;  config: | 1 | no elasticore: section - write elasticore: with config: and namespace: under"
                        + " it",
                "# nothing | 1 | no elasticore: section - write elasticore: with config: and namespace: under it",
                "elasticore: x | 1 | elasticore: is text - write config: and namespace: under it",
                "- elasticore | 1 | the file is a list - write its sections by name",
                "elasticore:;  enable: true | 1 | no config: - write config: with domainName: and mode: under it",
                "elasticore:;  config: jpa | 2 | config: is text - write domainName: and mode: under it",
                "elasticore:;  config:;    domainName: 12 | 3 | domainName: is a number - write a name",
                "elasticore:;  config:;    domainName: no | 3 | domainName: is true or false to YAML - write a name",
                "elasticore:;  config:;    mode: jpa;  namespace: io.acme | 4 | namespace: is text - write base:, or a"
                        + " package for each kind, under it",
                "elasticore:;  config:;    mode: jpa;  namespace:;    base: [x] | 5 | base: is a list - write the name"
                        + " of a package",
                "elasticore:;\tconfig: | 2 | found character '\\t(TAB)' that cannot start any token - indent with"
                        + " blanks, not with a tab",
            })
    public void anEnvFileThatCannotBeReadIsSaid(String env, String line, String why) throws Exception {
        write("shop/env.yml", env.replace(";", "\n") + "\n");
        write("shop/model/club.yml", GOOD);
        Run run = run();
        assertEquals(1, run.status, run.log);
        assertTrue(
                run.log.contains(
                        "[elcore3] src/main/resources/blueprint/shop/env.yml:" + line + ": " + why + ". No source"),
                run.log);
        assertNoTrace(run.log);
        assertFalse(new File(project, "src/main/java").exists(), "nothing is written");
    }

    @Test
    public void theRootEnvFileIsSaidTooAndOneOfCommentsGivesNothing() throws Exception {
        write("shop/model/club.yml", GOOD);
        write("env.yml", "elasticore:\n\tconfig:\n");
        Run run = run();
        assertEquals(1, run.status, run.log);
        assertTrue(run.log.contains("[elcore3] src/main/resources/blueprint/env.yml:2: found character"), run.log);
        assertNoTrace(run.log);

        write("env.yml", "# later\n");
        assertEquals(0, run().status);
    }

    /** Asking for the fields of an entity that extends itself had no end but a StackOverflowError. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Club | it extends itself (Club -> Club)",
                "Pub | it extends itself (Club -> Pub -> Club)",
            })
    public void aModelThatExtendsItselfIsSaid(String parent, String why) throws Exception {
        write(
                "shop/model/club.yml",
                GOOD.replace("entity @dto", "entity @extend(" + parent + ") @dto")
                        + "  Pub:\n    meta: entity @extend(Club) @dto\n    fields:\n      seats: int\n");
        Run run = run();
        assertEquals(1, run.status, run.log);
        assertTrue(
                run.log.contains("[elcore3] src/main/resources/blueprint/shop/model/club.yml:3: [shop] Club: " + why
                        + " - take one @extend out. No source was written."),
                run.log);
        assertNoTrace(run.log);
    }

    /** An application that loads a model has no build to stop: it gets an exception that says the same. */
    @Test
    public void anApplicationIsToldByAnException() throws Exception {
        write("shop/model/club.yml", "entity:\n  - Club\n");
        File model = new File(project, "src/main/resources/blueprint/shop/model/club.yml");
        for (String[] wrong : new String[][] {
            {"entity:\n  - Club\n", ":1: entity: is a list - write each entry by its name"},
            {"entity:\n\tClub:\n", ":2: found character '\\t(TAB)'"},
            {
                GOOD + "    methods:\n      - id: all\n        query: SELECT c FROM Clubb c\n",
                ":9: Club.all: its query reads Clubb, and the domain has no entity of that name - did you mean Club?"
            },
        }) {
            Files.write(model.toPath(), wrong[0].getBytes(StandardCharsets.UTF_8));
            DslLoader.getInstance().invalidateAll();
            RuntimeException told = assertThrows(
                    RuntimeException.class, () -> DslLoader.getInstance().load(model.getPath()));
            String expected = "Failed to load DSL from " + model.getPath() + ": "
                    + model.getAbsolutePath().replace('\\', '/') + wrong[1];
            assertEquals(expected, told.getMessage().substring(0, expected.length()));
        }
        // An enumeration without fields is no problem to one that writes no class for it.
        Files.write(
                model.toPath(),
                (GOOD + "enumeration:\n  State:\n    enum:\n      OPEN:\n").getBytes(StandardCharsets.UTF_8));
        ECoreModel read = DslLoader.getInstance().load(model.getPath());
        assertEquals(1, read.getEntityModels().getItems().size());
        assertEquals(1, read.getEnumModels().getItems().size());
    }

    // ---- the runs ---------------------------------------------------------------------

    private static final class Run {
        private final int status;
        private final String log;

        Run(int status, String log) {
            this.status = status;
            this.log = log;
        }
    }

    /** The run of a model it cannot read, its log: it ends 1, without a stack trace. */
    private String refused(String model) throws Exception {
        write("shop/model/club.yml", model);
        Run run = run();
        assertEquals(1, run.status, run.log);
        assertTrue(run.log.contains("[elcore3] the model check failed ("), run.log);
        assertNoTrace(run.log);
        return run.log;
    }

    private String built(String model) throws Exception {
        write("shop/model/club.yml", model);
        Run run = run();
        assertEquals(0, run.status, run.log);
        assertNoTrace(run.log);
        return run.log;
    }

    private static void assertNoTrace(String log) {
        assertFalse(log.contains("\tat ") || log.contains("Exception"), log);
    }

    private Run run() throws Exception {
        String[][] set = {
            {"elasticore.base.path", project.getAbsolutePath()},
            {"elasticore.architecture", "layered"},
            {"elasticore.language", "java"},
            {"elasticore.rules.v3", "true"},
        };
        String[] saved = new String[set.length];
        for (int i = 0; i < set.length; i++) saved[i] = System.getProperty(set[i][0]);
        PrintStream out = System.out;
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream both = new PrintStream(captured, true, "UTF-8");
        System.setOut(both);
        System.setErr(both);
        int status;
        try {
            for (String[] s : set) System.setProperty(s[0], s[1]);
            status = CheckedRun.run();
        } finally {
            System.setOut(out);
            System.setErr(err);
            for (int i = 0; i < set.length; i++) {
                if (saved[i] == null) System.clearProperty(set[i][0]);
                else System.setProperty(set[i][0], saved[i]);
            }
        }
        return new Run(status, new String(captured.toByteArray(), StandardCharsets.UTF_8));
    }

    private String read(String source) throws IOException {
        String name = source.substring(source.indexOf('/') + 1);
        return new String(Files.readAllBytes(source("domain/model/" + name).toPath()), StandardCharsets.UTF_8);
    }

    private File source(String name) {
        return new File(project, "src/main/java/io/acme/shop/" + name + ".java");
    }

    private void write(String path, String text) throws IOException {
        File f = new File(project, "src/main/resources/blueprint/" + path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void clean() throws Exception {
        ModelCheck.reset();
        DslLoader.getInstance().invalidateAll();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
        try (Stream<Path> files = Files.walk(project.toPath())) {
            files.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }
}
