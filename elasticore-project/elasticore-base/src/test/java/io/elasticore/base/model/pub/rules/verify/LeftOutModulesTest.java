package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.extract.ModelExtractor;
import io.elasticore.base.model.pub.rules.graphql.GraphQlSettings;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * A run told of a part of a project's modules - one left out of the Gradle build, a shorter elasticore { modules } -
 * leaves alone what an earlier run wrote for the others, whose blueprint is still there: their files and the merge
 * base of them, the tables they have in the project's DDL and its migrations, their part of the files that hold the
 * whole project. What a deleted blueprint left is cleaned up as before.
 */
public class LeftOutModulesTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.modules",
        "elasticore.merge",
        "elasticore.rules.v2",
        "elasticore.rules.v3",
        "elasticore.publisher.rules.add",
        "elasticore.validate",
        "elasticore.validate.strict",
        "elasticore.migration.check",
        "elasticore.domain",
        "elasticore.ddl.now",
        "elasticore.ddl.only",
        "elasticore.erd.dir",
        "elasticore.runtime.packages",
        "elasticore.springBoot",
        DdlRun.BASELINE,
        DdlConfig.DATABASES,
        DdlConfig.MIGRATION,
        DdlConfig.ERD,
    };

    private static final String CLUB = String.join(
            "\n",
            "entity:",
            "  Club:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      clubId: long @id @sequence",
            "      name: string(30)",
            "");

    private static final String ROOM = String.join(
            "\n",
            "  Room:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      roomId: long @id @sequence",
            "      title: string(30)",
            "");

    private static final String MEMBER = String.join(
            "\n",
            "enumeration:",
            "  Grade:",
            "    meta: enum",
            "    fields:",
            "      label: string(20)",
            "    enum:",
            "      G: gold",
            "entity:",
            "  Member:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      name: string(30)",
            "      grade: Grade",
            "      club: Club @ManyToOne",
            "");

    private final Map<String, String> saved = new TreeMap<String, String>();
    private final List<File> projects = new ArrayList<File>();
    private int clock;

    {
        for (String key : KEYS) if (System.getProperty(key) != null) saved.put(key, System.getProperty(key));
    }

    @AfterEach
    void clean() throws IOException {
        for (String key : KEYS) {
            if (saved.get(key) == null) System.clearProperty(key);
            else System.setProperty(key, saved.get(key));
        }
        for (File p : projects) {
            List<Path> all;
            try (Stream<Path> found = Files.walk(p.toPath())) {
                all = found.collect(Collectors.toList());
            }
            for (int i = all.size() - 1; i >= 0; i--) Files.deleteIfExists(all.get(i));
        }
    }

    @Test
    public void nothingOfAModuleLeftOutChangesAndItsEditsGoOnMerging() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project = project(mode, "", "");
            run(project, 0, "core", "app");
            edit(find(project, "app", "MemberCoreService.java"));
            Map<String, String> whole = snapshot(project);

            String log = run(project, 0, "core");

            assertUnchanged(whole, project, mode + ": " + log);
            // Said, in one line, with what it holds.
            assertEquals(1, count(log, "left alone"), log);
            assertTrue(
                    log.contains("generated file(s), the DDL (db/), schema.yml - app (shop) has a blueprint and is not"
                            + " among this run's modules"),
                    log);

            log = run(project, 0, "core", "app");
            assertUnchanged(whole, project, mode + ": " + log);
            assertEquals(0, count(log, "left alone"), log);

            // The base was kept with the file: a change of the DSL still merges into what was edited.
            put(
                    project,
                    "app/" + BLUEPRINT + "shop/model/model.yml",
                    MEMBER.replace(
                            "(20)\n    fields:\n      memberId",
                            "(20) @access(delete=admin)\n    fields:\n      memberId"));
            log = run(project, 0, "core", "app");
            String merged = read(find(project, "app", "MemberCoreService.java"));
            assertTrue(merged.contains("written by hand") && merged.contains("admin"), merged);
            assertTrue(log.contains("MERGED(your edits kept)"), log);
        }
    }

    @Test
    public void theModulesToldChangeAndTheirTablesWaitForAWholeRun() throws Exception {
        File project = project("jpa", "", "");
        put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB + ROOM);
        run(project, 0, "core", "app");
        // Written by hand in the module left out: it uses a class the other is about to lose.
        put(
                project,
                "app/src/main/java/io/acme/own/Uses.java",
                "package io.acme.own;\n\nimport io.acme.base.dto.RoomDTO;\n\nclass Uses {\n    RoomDTO room;\n}\n");
        put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB + "      city: string(40)\n");

        String log = run(project, 0, "core");
        assertTrue(read(find(project, "core", "ClubDTO.java")).contains("city"), log);
        assertFalse(exists(project, "core", "RoomRepository.java"), log);
        assertTrue(exists(project, "core", "RoomDTO.java"), log);
        assertTrue(log.contains("app/src/main/java/io/acme/own/Uses.java still uses it"), log);
        assertEquals(1, migrations(project).size(), log);
        assertTrue(state(project).contains("\"name\" : \"room\""), log);

        log = run(project, 0, "core", "app");
        List<String> migrations = migrations(project);
        assertEquals(2, migrations.size(), log);
        String change = migrations.get(1);
        assertTrue(change.contains("ALTER TABLE club ADD COLUMN city"), change);
        assertTrue(change.contains("-- DROP TABLE room"), change);
        // The database has it: created again, the migration would fail.
        assertFalse(change.contains("member"), change);
    }

    @Test
    public void whatItWritesIntoAModuleThatIsToldStaysThere() throws Exception {
        String graphQl = "    graphql:\n      enable: true\n";
        File project =
                project("jpa", graphQl, graphQl + "      path: /shop\n    mapping: xml\n    schemaInfo: model\n");
        // Its entities and its controllers go into web, as core's controllers do - into one package.
        String env = project + "/app/" + BLUEPRINT + "shop/env.yml";
        put(
                new File(env),
                read(new File(env))
                        .replace("    dto:", "    entity: web://io.acme.shop.entity\n    dto:")
                        .replace("control: ", "control: web://"));
        env = project + "/core/" + BLUEPRINT + "base/env.yml";
        put(new File(env), read(new File(env)).replace("control: ", "control: web://"));
        run(project, 0, "core", "web", "app");
        Map<String, String> whole = snapshot(project);
        assertTrue(
                whole.containsKey("web/src/main/resources/META-INF/orm.xml"),
                whole.keySet().toString());
        assertTrue(
                whole.containsKey("web/src/main/resources/i18n/shop-messages.properties"),
                whole.keySet().toString());
        assertTrue(
                whole.containsKey("web/src/main/resources/elasticore/shop-schema.json"),
                whole.keySet().toString());
        assertTrue(
                whole.containsKey("web/src/main/java/io/acme/web/MemberController.java"),
                whole.keySet().toString());
        assertTrue(
                whole.containsKey("core/" + GraphQlSettings.PROPERTIES),
                whole.keySet().toString());

        String log = run(project, 0, "core", "web");

        assertUnchanged(whole, project, log);
        assertTrue(log.contains("core/" + GraphQlSettings.PROPERTIES), log);

        // Of its own the module told has an entity mapped there now: the classes of the other stay in the file.
        env = project + "/core/" + BLUEPRINT + "base/env.yml";
        put(
                new File(env),
                read(new File(env))
                        .replace("    dto:", "    entity: web://io.acme.base.entity\n    dto:")
                        .replace("  namespace:", "    mapping: xml\n  namespace:"));
        log = run(project, 0, "core", "web");
        String orm = read(new File(project, "web/src/main/resources/META-INF/orm.xml"));
        assertTrue(orm.contains("io.acme.base.entity.Club") && orm.contains("io.acme.shop.entity.Member"), orm);
    }

    @Test
    public void aProtoFileWrittenIntoAnotherModuleIsToldByItsPackage() throws Exception {
        File project = project("jpa", "", "");
        LeftOutModules modules = new LeftOutModules(project, roots(project, "core", "web"), null);
        String env = project + "/app/" + BLUEPRINT + "shop/env.yml";
        put(new File(env), read(new File(env)) + "    port: web://io.acme.shop.port\n");
        String proto = "syntax = \"proto3\";\noption java_package = \"io.acme.%s.port\";\n";
        assertTrue(modules.wrote("web/src/main/proto/Stock.proto", String.format(proto, "shop")));
        assertFalse(modules.wrote("web/src/main/proto/Stock.proto", String.format(proto, "base")));
        assertFalse(modules.wrote("core/src/main/proto/Stock.proto", String.format(proto, "shop")));
        assertTrue(modules.wrote("web/src/main/java/io/acme/shop/port/StockPort.java", ""));
        assertFalse(modules.wrote("web/src/main/java/io/acme/base/port/StockPort.java", ""));
        assertFalse(modules.wrote("src/main/java/io/acme/shop/port/StockPort.java", ""));
        assertEquals("app (shop)", modules.describe());
    }

    @Test
    public void aModuleBesideTheProjectIsFoundNextToTheOnesTold() throws Exception {
        File project = project("jpa", "", "");
        File root = new File(project, "root");
        assertTrue(root.mkdirs());
        LeftOutModules modules = new LeftOutModules(root, roots(project, "core"), null);
        assertFalse(modules.known());
        assertFalse(modules.declares("Club"));
        assertEquals("", modules.describe());
        assertTrue(modules.declares("Member"));
        assertEquals("app (shop)", modules.describe());
        // Its files are outside the project, so the base does not say whether it was generated.
        modules = new LeftOutModules(root, roots(project, "core"), Collections.singleton("src/main/java/a/A.java"));
        assertTrue(modules.known());
        assertTrue(modules.declares("Grade"));
        // Within the project the base does.
        modules = new LeftOutModules(
                project, roots(project, "core"), Collections.singleton("core/src/main/java/a/A.java"));
        assertFalse(modules.declares("Grade"));
        assertTrue(modules.sources().isEmpty());
        modules = new LeftOutModules(
                project, roots(project, "core"), Collections.singleton("app/src/main/java/a/A.java"));
        assertTrue(modules.declares("Grade"));
        assertEquals(Collections.singletonList(new File(project, "app/src").getCanonicalFile()), modules.sources());
        // Every module told: nothing is left out.
        assertFalse(new LeftOutModules(project, roots(project, "core", "app"), null).declares("Member"));
    }

    @Test
    public void aBlueprintThatIsGoneIsCleanedUp() throws Exception {
        File project = project("jpa", "", "");
        run(project, 0, "core", "app");
        for (String each : new String[] {"env.yml", "model/model.yml"}) {
            assertTrue(new File(project, "app/" + BLUEPRINT + "shop/" + each).delete());
        }

        // Told of the module or not: it has no domain any more.
        String log = run(project, 0, "core");

        assertFalse(exists(project, "app", "Member.java"), log);
        assertEquals(0, count(log, "left alone"), log);
        assertFalse(read(new File(project, "core/" + BLUEPRINT + "schema.yml")).contains("Member"));
        assertFalse(state(project).contains("\"name\" : \"member\""));
        assertTrue(migrations(project).get(1).contains("-- DROP TABLE member"), log);
    }

    @Test
    public void aModuleWhoseFolderIsRenamedTakesItsBaseAlong() throws Exception {
        File project = project("jpa", "", "");
        run(project, 0, "core", "app");
        edit(find(project, "app", "MemberCoreService.java"));
        assertTrue(new File(project, "app").renameTo(new File(project, "store")));
        put(
                project,
                "store/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace(
                        "(20)\n    fields:\n      memberId",
                        "(20) @access(delete=admin)\n    fields:\n      memberId"));

        // Left out in the same go: nothing of it is the run's to forget.
        String log = run(project, 0, "core");
        assertTrue(state(project).contains("\"name\" : \"member\""), log);

        log = run(project, 0, "core", "store");
        assertTrue(log.contains("renamed   : app/ is store/ now"), log);
        String merged = read(find(project, "store", "MemberCoreService.java"));
        assertTrue(merged.contains("written by hand") && merged.contains("admin"), merged);
        assertEquals(1, migrations(project).size(), log);
        for (String path : snapshot(project).keySet()) assertFalse(path.startsWith("base:app/"), path);
        assertEquals(0, count(run(project, 0, "core", "store"), "renamed   :"));
    }

    @Test
    public void twoModulesOfOneFolderNameAreBothOfTheRun() throws Exception {
        File project = project("jpa", "", "");
        Files.createDirectories(new File(project, "shop").toPath());
        Files.move(new File(project, "app").toPath(), new File(project, "shop/core").toPath());
        run(project, 0, "shop/core", "core");
        put(project, "shop/core/" + BLUEPRINT + "shop/model/model.yml", "entity:\n" + ROOM);
        String log = run(project, 0, "shop/core", "core");
        assertFalse(exists(project, "shop/core", "Member.java"), log);
        assertEquals(0, count(log, "left alone"), log);
    }

    @Test
    public void aDomainSwitchedOffIsCleanedUp() throws Exception {
        File project = project("jpa", "", "");
        run(project, 0, "core", "app");
        File env = new File(project, "app/" + BLUEPRINT + "shop/env.yml");
        put(env, read(env).replace("enable: true", "enable: false"));
        String log = run(project, 0, "core");
        assertFalse(exists(project, "app", "Member.java"), log);
        // One that cannot be read says nothing of the sort.
        put(env, read(env).replace("enable: false", "enable: true"));
        run(project, 0, "core", "app");
        put(env, "elasticore:\n<<<<<<< ours\n  enable: true\n");
        log = run(project, 0, "core");
        assertTrue(exists(project, "app", "Member.java"), log);
        assertTrue(state(project).contains("\"name\" : \"member\""), log);
    }

    @Test
    public void aModuleThisProjectNeverGeneratedIsNoneOfIt() throws Exception {
        File project = project("jpa", "", "");
        put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB + ROOM);
        // A build of its own generates app, which has a Room too.
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", "entity:\n" + ROOM);
        run(project, 0, "core");
        put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB);

        String log = run(project, 0, "core");
        // The tables are read off the sources, and this run removed the entity's: the next one has its table to drop.
        log += run(project, 0, "core");

        assertFalse(exists(project, "core", "Room.java"), log);
        assertEquals(0, count(log, "left alone"), log);
        assertFalse(read(new File(project, "core/" + BLUEPRINT + "schema.yml")).contains("Room"));
        assertTrue(migrations(project).get(1).contains("-- DROP TABLE room"), log);
    }

    @Test
    public void theFilesOfTheWholeProjectAreNotWrittenFromAPart() throws Exception {
        String context = "    context:\n      uses: %s\n";
        File project = project("jpa", String.format(context, "[]"), String.format(context, "base"));
        put(
                project,
                "app/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace("club: Club @ManyToOne", "clubId: long"));
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        run(project, 0, "core", "app");
        Map<String, String> whole = snapshot(project);
        for (String name : new String[] {"schema.yml", "semantic_model.yml", "context-map.md"}) {
            assertTrue(
                    whole.containsKey("core/" + BLUEPRINT + name),
                    whole.keySet().toString());
        }

        String log = run(project, 0, "core");
        assertUnchanged(whole, project, log);
        assertTrue(log.contains("schema.yml, context-map.md, semantic_model.yml - app (shop)"), log);

        // The first module, which has them, left out: no second set beside the one module told.
        log = run(project, 0, "app");
        assertUnchanged(whole, project, log);

        // Without schema.yml the others are known by the domains they name.
        assertTrue(new File(project, "core/" + BLUEPRINT + "schema.yml").delete());
        log = run(project, 0, "core");
        assertFalse(read(new File(project, "core/" + BLUEPRINT + "schema.yml")).contains("Member"), log);
        for (String name : new String[] {"semantic_model.yml", "context-map.md"}) {
            assertEquals(
                    whole.get("core/" + BLUEPRINT + name), read(new File(project, "core/" + BLUEPRINT + name)), log);
        }
    }

    @Test
    public void whatIsToBeWrittenWithoutTheModuleIsDeletedFirst() throws Exception {
        // As the guide says it: app has a build of its own now, and keeps its blueprint.
        File project = project("jpa", "", "");
        run(project, 0, "core", "app");
        assertTrue(new File(project, "core/" + BLUEPRINT + "schema.yml").delete());
        String state = state(project);
        int member = state.indexOf("}, {\n    \"name\" : \"member\"");
        put(
                project,
                "src/main/resources/db/migration/schema-state.json",
                state.substring(0, member) + state.substring(state.indexOf("} ],\n  \"sequences\"")));
        put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB + "      city: string(40)\n");

        String log = run(project, 0, "core");

        assertFalse(read(new File(project, "core/" + BLUEPRINT + "schema.yml")).contains("Member"), log);
        assertFalse(
                read(new File(project, "src/main/resources/db/schema-h2.sql")).contains("CREATE TABLE member"), log);
        assertEquals(2, migrations(project).size(), log);
        assertTrue(migrations(project).get(1).contains("ALTER TABLE club ADD COLUMN city"), log);
        assertFalse(migrations(project).get(1).contains("member"), log);
        // Its own files are its build's.
        assertTrue(exists(project, "app", "Member.java"), log);
    }

    @Test
    public void theChecksCallNothingStaleThatIsLeftAlone() throws Exception {
        File project = project("jpa", "", "");
        run(project, 0, "core", "app");
        System.setProperty("elasticore.validate", "true");
        System.setProperty("elasticore.validate.strict", "true");
        String log = run(project, 0, "core");
        assertTrue(read(new File(project, "build/elasticore/validate.md")).contains("the DDL (db/) - app (shop)"), log);

        System.clearProperty("elasticore.validate");
        System.clearProperty("elasticore.validate.strict");
        System.setProperty("elasticore.migration.check", "true");
        log = run(project, 0, "core");
        assertTrue(log.contains("  removed: 0,"), log);
        String report = read(new File(project, "build/elasticore/migration-check.md"));
        assertTrue(report.contains("left alone: ") && report.contains(" - app (shop)"), report);
    }

    @Test
    public void aSchemaWithoutMigrationsIsNotWrittenFromAPart() throws Exception {
        for (String merge : new String[] {"true", "false"}) {
            File project = project("jpa", "", "");
            System.setProperty("elasticore.merge", merge);
            System.setProperty(DdlConfig.MIGRATION, "none");
            run(project, 0, "core", "app");
            File schema = new File(project, "src/main/resources/db/schema-h2.sql");
            String whole = read(schema);
            assertTrue(whole.contains("CREATE TABLE member"), whole);
            String log = run(project, 0, "core");
            assertEquals(whole, read(schema), log);
            assertTrue(log.contains("the DDL (db/)"), log);

            // The task that writes the DDL alone; and the diagrams, which are drawn of what there is.
            System.setProperty("elasticore.ddl.only", "true");
            log = run(project, 0, "core");
            assertEquals(whole, read(schema), log);
            assertTrue(log.contains("left alone: the DDL (db/) - app (shop)"), log);
            System.clearProperty("elasticore.ddl.only");
            System.setProperty(DdlConfig.ERD, "true");
            log = run(project, 0, "core");
            assertEquals(1, count(log, "erd: drawn without the tables of app (shop)"), log);
            System.clearProperty(DdlConfig.ERD);

            // Its env.yml says it writes none: a table that goes is one of the modules told.
            File env = new File(project, "app/" + BLUEPRINT + "shop/env.yml");
            put(env, read(env).replace("  namespace:", "    ddl: false\n  namespace:"));
            log = run(project, 0, "core");
            assertFalse(read(schema).contains("CREATE TABLE member"), log);
        }
    }

    @Test
    public void aSchemaWhoseTablesAreAllOfTheModuleLeftOutIsNotStale() throws Exception {
        File project = project("jpa", "    ddl: false\n", "");
        run(project, 0, "core", "app");
        Map<String, String> whole = snapshot(project);
        assertTrue(
                whole.containsKey("src/main/resources/db/schema-h2.sql"),
                whole.keySet().toString());
        String log = run(project, 0, "core");
        assertUnchanged(whole, project, log);
    }

    @Test
    public void aHistoryIsNotStartedFromAPartOfTheDatabaseItIsFor() throws Exception {
        File project = project("jpa", "", "");
        run(project, 0, "core", "app");
        assertTrue(new File(project, "src/main/resources/db/migration/schema-state.json").delete());
        System.setProperty(DdlRun.BASELINE, "");
        String log = run(project, 0, "core");
        assertFalse(new File(project, "src/main/resources/db/migration/schema-state.json").isFile(), log);
        run(project, 0, "core", "app");
        assertTrue(state(project).contains("\"name\" : \"member\""));
    }

    @Test
    public void theTwoXGeneratorLeavesTheWholeSchemaToo() throws Exception {
        File project = project("jpa", "", "");
        System.setProperty("elasticore.rules.v2", "true");
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        File schema = new File(project, "core/" + BLUEPRINT + "schema.yml");
        extract(project, "core", "app");
        String whole = read(schema);
        String model = read(new File(project, "core/" + BLUEPRINT + "semantic_model.yml"));
        assertTrue(whole.contains("  Member:") && model.contains("name: Member"), whole);
        String log = extract(project, "core");
        assertEquals(whole, read(schema));
        assertEquals(model, read(new File(project, "core/" + BLUEPRINT + "semantic_model.yml")));
        assertTrue(log.contains("semantic_model.yml beside it - app (shop)"), log);
    }

    @Test
    public void aModuleLeftOutOfTheFirstThreeZeroRunMergesItsEditsOnceItIsThere() throws Exception {
        // As 2.2 left it, and as output = 'v2' of a 3.x release does, which stamps the same code with its own version.
        for (String stamp : new String[] {"2.2", "3.1"}) leftOutOfTheFirstRun(stamp);
    }

    private void leftOutOfTheFirstRun(String stamp) throws Exception {
        File project = project("jpa", "", "");
        System.setProperty("elasticore.rules.v2", "true");
        System.clearProperty("elasticore.rules.v3");
        extract(project, "core", "app");
        System.clearProperty("elasticore.rules.v2");
        System.setProperty("elasticore.rules.v3", "true");
        // One file of each module edited since.
        for (String module : new String[] {"core", "app"}) {
            try (Stream<Path> all = Files.walk(new File(project, module).toPath())) {
                for (Path p : all.filter(f -> f.toString().endsWith(".java")).collect(Collectors.toList())) {
                    put(p.toFile(), read(p.toFile()).replaceFirst("(?<=_V)\\S+", stamp));
                }
            }
        }
        edit(find(project, "app", "MemberDTO.java"));
        edit(find(project, "core", "ClubDTO.java"));

        String log = run(project, 0, "core");
        assertTrue(log.contains("upgrade   :"), log);
        // One of the module that is there: the 2.x code is read for a project of modules as for one without.
        String club = read(find(project, "core", "ClubDTO.java"));
        assertTrue(club.startsWith("package ") && club.contains("written by hand"), club + log);

        log = run(project, 0, "core", "app");
        String merged = read(find(project, "app", "MemberDTO.java"));
        assertTrue(merged.startsWith("package ") && merged.contains("written by hand"), merged + log);
        assertFalse(log.contains("still stamped: app"), log);
        assertFalse(run(project, 0, "core", "app").contains("upgrade   :"));
    }

    @Test
    public void theDdlOfOneDomainIsTheProjects() throws Exception {
        File project = project("jpa", "", "    ddl:\n      separate: true\n");
        run(project, 0, "core", "app");
        Map<String, String> whole = snapshot(project);
        // elcoreDdl -Pdomain=base: app's tables are of a database of their own, whichever domain is asked for.
        System.setProperty("elasticore.ddl.only", "true");
        System.setProperty("elasticore.domain", "base");
        String log = run(project, 0, "core", "app");
        assertUnchanged(whole, project, log);
    }

    // ---- the project ---------------------------------------------------------

    private static final String BLUEPRINT = "src/main/resources/blueprint/";

    /** core (base), app (shop), whose Member points at core's Club, and web, which has no blueprint. */
    private File project(String mode, String coreConfig, String appConfig) throws IOException {
        File dir = Files.createTempDirectory("elcore-modules").toFile();
        projects.add(dir);
        put(dir, "core/" + BLUEPRINT + "base/env.yml", env("base", mode, coreConfig));
        put(dir, "core/" + BLUEPRINT + "base/model/model.yml", CLUB);
        put(dir, "app/" + BLUEPRINT + "shop/env.yml", env("shop", mode, appConfig));
        put(dir, "app/" + BLUEPRINT + "shop/model/model.yml", MEMBER);
        assertTrue(new File(dir, "web").mkdirs());
        System.setProperty("elasticore.springBoot", "3");
        System.setProperty("elasticore.rules.v3", "true");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.clearProperty("elasticore.merge");
        return dir;
    }

    private static String env(String domain, String mode, String config) {
        return String.join(
                "\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: " + domain,
                "    framework: springboot",
                "    mode: " + mode,
                "    j2ee: jakarta",
                config + "  namespace:",
                "    base: io.acme." + domain,
                "    dto: io.acme." + domain + ".dto",
                "    control: io.acme.web",
                "");
    }

    private static List<String> roots(File project, String... modules) {
        List<String> out = new ArrayList<String>();
        for (String module : modules) out.add(new File(project, module).getAbsolutePath());
        return out;
    }

    private String run(File project, int expected, String... modules) throws Exception {
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        System.setProperty("elasticore.modules", String.join(",", roots(project, modules)));
        System.setProperty("elasticore.ddl.now", String.format("202601010000%02d", ++clock));
        int[] code = new int[1];
        String log = heard(() -> code[0] = RulesGenRunner.run(new String[0]));
        assertEquals(expected, code[0], log);
        return log;
    }

    private static String extract(File project, String... modules) throws Exception {
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        return heard(() -> new ModelExtractor().extractMultiModule(String.join(",", roots(project, modules))));
    }

    private interface Step {
        void run() throws Exception;
    }

    private static String heard(Step step) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        System.setOut(new PrintStream(bytes, true, "UTF-8"));
        try {
            step.run();
        } finally {
            System.setOut(out);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    private static int count(String log, String words) {
        return log.split(java.util.regex.Pattern.quote(words), -1).length - 1;
    }

    /** The files are as they were: none gone, none new, none with another text - said by their names. */
    private static void assertUnchanged(Map<String, String> was, File project, String log) throws IOException {
        Map<String, String> now = snapshot(project);
        List<String> differ = new ArrayList<String>();
        for (Map.Entry<String, String> en : was.entrySet()) {
            String text = now.remove(en.getKey());
            if (!en.getValue().equals(text)) differ.add((text == null ? "gone " : "changed ") + en.getKey());
        }
        for (String path : now.keySet()) differ.add("new " + path);
        assertEquals(Collections.emptyList(), differ, log);
    }

    /** Every file under src, and the merge base, by path. */
    private static Map<String, String> snapshot(File project) throws IOException {
        Map<String, String> out = new TreeMap<String, String>();
        try (Stream<Path> all = Files.walk(project.toPath())) {
            for (Path p : all.filter(Files::isRegularFile).collect(Collectors.toList())) {
                String path = project.toPath().relativize(p).toString().replace('\\', '/');
                if (path.contains("build/") || path.contains("/blueprint/elasticore-")) continue;
                if (path.endsWith(".zip")) {
                    for (Map.Entry<String, String> en :
                            GeneratedCache.read(Files.readAllBytes(p)).entrySet()) {
                        out.put("base:" + en.getKey(), en.getValue());
                    }
                    continue;
                }
                out.put(path, read(p.toFile()));
            }
        }
        return out;
    }

    private static List<String> migrations(File project) throws IOException {
        File[] files = new File(project, "src/main/resources/db/migration/h2").listFiles();
        if (files == null) return Collections.emptyList();
        Arrays.sort(files);
        List<String> out = new ArrayList<String>();
        for (File f : files) out.add(read(f));
        return out;
    }

    private static String state(File project) throws IOException {
        return read(new File(project, "src/main/resources/db/migration/schema-state.json"));
    }

    private static boolean exists(File project, String module, String name) throws IOException {
        try (Stream<Path> all = Files.walk(new File(project, module).toPath())) {
            return all.anyMatch(p -> p.getFileName().toString().equals(name));
        }
    }

    private static File find(File project, String module, String name) throws IOException {
        try (Stream<Path> all = Files.walk(new File(project, module).toPath())) {
            return all.filter(p -> p.getFileName().toString().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no " + name + " in " + module))
                    .toFile();
        }
    }

    private static void edit(File source) throws IOException {
        String text = read(source);
        put(source, text.substring(0, text.lastIndexOf('}')) + "    // written by hand\n}\n");
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void put(File project, String path, String text) throws IOException {
        put(new File(project, path), text);
    }

    private static void put(File file, String text) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
}
