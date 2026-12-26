package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.graphql.GraphQlSettings;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.util.FileOrder;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A run told of a part of a project's modules - one left out of the Gradle build, a shorter elasticore { modules } -
 * leaves alone what an earlier run wrote for the others, whose blueprint is still there: their files and the merge
 * base of them, the tables they have in the project's DDL and its migrations, their part of the files that hold the
 * whole project. What a deleted blueprint left is cleaned up as before.
 */
public class LeftOutModulesTest extends ModulesProject {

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
        put(project, "app/src/main/java/io/acme/shop/domain/model/Member.java", "");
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
        put(project, "app/src/main/java/io/acme/shop/domain/model/Member.java", "");
        // Its files are outside the project, so no base of it holds them.
        for (String base : new String[] {null, "src/main/java/a/A.java"}) {
            LeftOutModules modules =
                    new LeftOutModules(root, roots(project, "core"), base == null ? null : Collections.singleton(base));
            assertFalse(modules.declares("Club", ""));
            assertEquals("", modules.describe());
            assertTrue(modules.declares("Member", ""));
            assertTrue(modules.declares("Grade", ""));
            assertEquals("app (shop)", modules.describe());
        }
    }

    /** What says that the project generated a module: each of them alone is enough, and a base without the module is none. */
    @Test
    public void whatIsThereSaysWhetherTheProjectGeneratedAModule() throws Exception {
        String club = "entities:\n\n  Club:\n    table: club\n    java: io.acme.base.domain.model.Club\n";
        String member = "  Member:\n    table: member\n    java: io.acme.%s.domain.model.Member\n";
        String state = "{ \"tables\" : [ { \"name\" : \"%s\", \"source\" : \"%s\" } ] }";
        String db = "src/main/resources/db/";
        String[][] all = {
            // In the module's folder, or where a namespace of its domain goes.
            {"true", "app/src/main/java/io/acme/shop/domain/model/Member.java", ""},
            {"true", "app/src/main/kotlin/io/acme/shop/application/MemberService.kt", ""},
            {"true", "app/src/main/ts/api/member/MemberApi.ts", ""},
            {"true", "web/src/main/java/io/acme/web/MemberController.java", ""},
            {"false", "web/src/main/java/io/acme/web/ClubController.java", ""},
            {"false", "app/src/main/java/io/acme/own/MemberReport.java", ""},
            {"false", "app/src/main/java/io/acme/shop/application/Remembered.java", ""},
            // The files of the whole project, by the class where they say one.
            {"true", "core/" + BLUEPRINT + "schema.yml", club + String.format(member, "shop")},
            {"false", "core/" + BLUEPRINT + "schema.yml", club},
            {"false", "core/" + BLUEPRINT + "schema.yml", club + String.format(member, "base")},
            {"false", "core/" + BLUEPRINT + "schema.yml", club + "enumeration:\n\n  Grade:\n    meta: enum\n"},
            {"true", "app/" + BLUEPRINT + "schema.yml", club},
            {"false", "app/" + BLUEPRINT + "schema.yml", "entities:\n\n" + String.format(member, "shop")},
            {"true", "core/" + BLUEPRINT + "context-map.md", "| Context | Uses |\n| base | - |\n| shop | base |\n"},
            {"false", "core/" + BLUEPRINT + "context-map.md", "| Context | Uses |\n| base | - |\n"},
            {
                "true",
                "core/" + BLUEPRINT + "semantic_model.yml",
                "description: \"Domain model of base, shop, as its ElastiCORE DSL says it\"\n"
            },
            {
                "false",
                "core/" + BLUEPRINT + "semantic_model.yml",
                "description: \"Domain model of base, as its ElastiCORE DSL says it\"\n"
            },
            {
                "true",
                db + "migration/schema-state.json",
                String.format(state, "m", "io.acme.shop.domain.model.Member.phones")
            },
            {"true", db + "migration/schema-state.json", String.format(state, "m", "Shop.Member")},
            {
                "false",
                db + "migration/schema-state.json",
                String.format(state, "member", "io.acme.base.domain.model.Member")
            },
            {"false", db + "migration/schema-state.json", String.format(state, "member", "Base.Member")},
            {"true", db + "schema-h2.sql", "CREATE TABLE club (\n);\nCREATE TABLE member (\n);\n"},
            {"false", db + "schema-h2.sql", "CREATE TABLE club (\n);\nCREATE TABLE members (\n);\n"},
        };
        for (String[] one : all) {
            File project = project("jpa", "", "");
            File env = new File(project, "app/" + BLUEPRINT + "shop/env.yml");
            put(env, read(env).replace("control: ", "control: web://"));
            put(project, one[1], one[2]);
            for (String base : new String[] {null, "core/src/main/java/io/acme/base/domain/model/Club.java"}) {
                LeftOutModules modules = new LeftOutModules(
                        project, roots(project, "core"), base == null ? null : Collections.singleton(base));
                // Asked of an entity no file names: whether the module is one of the project's at all.
                assertEquals(one[0], String.valueOf(modules.declares("Grade", "")), one[1] + "\n" + one[2]);
                // Its own code may use a class of the others either way.
                assertEquals(
                        Collections.singletonList(new File(project, "app/src").getCanonicalFile()), modules.sources());
            }
        }

        File project = project("jpa", "", "");
        Set<String> base = Collections.singleton("app/src/main/java/a/A.java");
        assertTrue(new LeftOutModules(project, roots(project, "core"), base).declares("Grade", ""));
        // Every module told: nothing is left out.
        assertFalse(new LeftOutModules(project, roots(project, "core", "app"), base).declares("Member", ""));
    }

    /** Where two modules have a type of one name, its class says whose it is. */
    @Test
    public void aTypeOfOneNameInTwoModulesIsToldByItsPackage() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project = project(mode, "", "");
            String room = ROOM.replace("@expose(20)", "@expose(20) @table(%s)");
            put(
                    project,
                    "app/" + BLUEPRINT + "shop/env.yml",
                    env("shop", mode, "").replace("io.acme.web", "io.acme.shop.web"));
            put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB + String.format(room, "base_room"));
            put(project, "app/" + BLUEPRINT + "shop/model/model.yml", "entity:\n" + String.format(room, "shop_room"));
            run(project, 0, "core", "app");
            Map<String, String> whole = withoutBase(snapshot(project));
            assertTrue(
                    state(project).contains("\"base_room\"") && state(project).contains("\"shop_room\""));

            // Only the class says that one of the two Rooms is not core's.
            checkout(project, true);
            String log = "";
            for (int i = 0; i < 2; i++) {
                log = run(project, 0, "core");
                assertSame(whole, withoutBase(snapshot(project)), mode + i + log);
            }

            // The one of core goes with the next whole build, the other stays.
            put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB);
            log = run(project, 0, "core") + run(project, 0, "core", "app");
            assertFalse(state(project).contains("\"base_room\""), log);
            assertTrue(state(project).contains("\"shop_room\""), log);
            String change = migrations(project).get(1);
            assertTrue(change.contains("-- DROP TABLE base_room") && !change.contains("shop_room"), change);
        }
    }

    /**
     * Built again and again without a module, a project stays as it is, and the build that has them all finds what it
     * wrote: no migration in any of them. From a repository without the merge base, as the first build after a clone is.
     */
    @Test
    public void theTenthBuildWithoutAModuleLeavesAloneWhatTheFirstDid() throws Exception {
        String context = "    context:\n      uses: %s\n";
        String[][] all = {
            {"jpa", "core", "true"},
            {"jpa", "app", "true"},
            {"jpa", "core", "false"},
            {"mybatis", "core", "true"},
            {"mybatis", "app", "false"},
        };
        for (String[] one : all) {
            File project = project(one[0], String.format(context, "[]"), String.format(context, "base"));
            System.setProperty("elasticore.publisher.rules.add", "ossie-export");
            // The export of a model across two modules is refused.
            put(
                    project,
                    "app/" + BLUEPRINT + "shop/model/model.yml",
                    MEMBER.replace("club: Club @ManyToOne", "clubId: long"));
            run(project, 0, "core", "app");
            Map<String, String> whole = withoutBase(snapshot(project));
            for (String name : new String[] {"schema.yml", "semantic_model.yml", "context-map.md"}) {
                assertTrue(
                        whole.containsKey("core/" + BLUEPRINT + name),
                        whole.keySet().toString());
            }
            checkout(project, one[2].equals("true"));

            String last = null;
            for (int i = 1; i <= 3; i++) {
                String what = String.join(" ", one) + ", build " + i + "\n";
                String log = run(project, 0, one[1]);
                Map<String, String> now = withoutBase(snapshot(project));
                // Without its code in the repository, the module left out has none.
                if (one[2].equals("false"))
                    whole.keySet().removeIf(path -> !now.containsKey(path) && path.endsWith(".java"));
                assertSame(whole, now, what + log);
                // The line says the same each time, but for the number of files once the base knows them.
                String line = log.substring(log.indexOf("[elcore3] left alone: "));
                line = line.substring(0, line.indexOf('\n'));
                assertTrue(line.contains("the DDL (db/), schema.yml, context-map.md, semantic_model.yml - "), line);
                if (last != null) assertEquals(last, line, what);
                last = line;

                System.setProperty("elasticore.validate", "true");
                System.setProperty("elasticore.validate.strict", "true");
                run(project, 0, one[1]);
                System.clearProperty("elasticore.validate");
                System.clearProperty("elasticore.validate.strict");
            }
            String log = run(project, 0, "core", "app");
            for (Map.Entry<String, String> en : whole.entrySet()) {
                assertEquals(en.getValue(), snapshot(project).get(en.getKey()), en.getKey() + log);
            }
            assertEquals(1, migrations(project).size(), log);
        }
    }

    /** A domain is one of the project's wherever its module is; a name that is nowhere is still said. */
    @Test
    public void aContextMayUseADomainOfAModuleLeftOut() throws Exception {
        String context = "    context:\n      uses: %s\n";
        File project = project("jpa", String.format(context, "[]"), String.format(context, "[base, bsae]"));
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", "entity:\n" + ROOM);
        String said = "context uses %s, which is no domain of this project.";

        // The first of them before core was ever generated.
        for (String[] modules : new String[][] {{"app"}, {"core", "app"}, {"app"}}) {
            String log = run(project, 0, modules);
            assertFalse(log.contains(String.format(said, "base")), log);
            assertTrue(log.contains(String.format(said, "bsae")), log);
        }
    }

    /** An entity goes from core into a module that is new, and core is built before both are: its table stays. */
    @Test
    public void anEntityMovedIntoANewModuleKeepsItsTable() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String migration : new String[] {"flyway", "none"}) {
                for (boolean base : new boolean[] {true, false}) {
                    String what = mode + " " + migration + " " + base + "\n";
                    File project = project(mode, "", "");
                    System.setProperty(DdlConfig.MIGRATION, migration);
                    for (String each : new String[] {"env.yml", "model/model.yml"}) {
                        assertTrue(new File(project, "app/" + BLUEPRINT + "shop/" + each).delete());
                    }
                    put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB + ROOM);
                    run(project, 0, "core");
                    String schema = read(new File(project, "src/main/resources/db/schema-h2.sql"));
                    if (!base) checkout(project, true);

                    put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB);
                    put(project, "app/" + BLUEPRINT + "shop/env.yml", env("shop", mode, ""));
                    put(project, "app/" + BLUEPRINT + "shop/model/model.yml", "entity:\n" + ROOM);
                    for (int i = 0; i < 2; i++) {
                        String log = run(project, 0, "core");
                        // The class of a JPA entity stays without a base, and so its table is in the DDL anyway.
                        String said = mode.equals("jpa") && !base ? "schema.yml" : "the DDL (db/), schema.yml";
                        assertTrue(log.contains("left alone: " + said + " - app (shop)"), what + log);
                        assertEquals(schema, read(new File(project, "src/main/resources/db/schema-h2.sql")), what);
                    }
                    String log = run(project, 0, "core", "app");
                    assertTrue(
                            read(new File(project, "src/main/resources/db/schema-h2.sql"))
                                    .contains("CREATE TABLE room"),
                            what + log);
                    if (migration.equals("none")) continue;
                    assertTrue(state(project).contains("\"name\" : \"room\""), what + log);
                    assertFalse(
                            String.join(
                                            "\n",
                                            migrations(project)
                                                    .subList(
                                                            1,
                                                            migrations(project).size()))
                                    .contains("TABLE room"),
                            what + migrations(project));

                    // Taken out of the new module too, it goes; without a base the class in core stays, and its table.
                    if (!base) continue;
                    put(project, "app/" + BLUEPRINT + "shop/model/model.yml", "entity:\n" + ROOM.replace("oom", "ack"));
                    // The tables are read off the sources, and the first run removes the entity's.
                    log = run(project, 0, "core", "app") + run(project, 0, "core", "app");
                    assertFalse(state(project).contains("\"name\" : \"room\""), what + log);
                }
            }
        }
    }

    /** An example with a build of its own has an entity of the name: the one that leaves core did not go there. */
    @Test
    public void anEntityDoesNotMoveIntoAnotherProject() throws Exception {
        for (String migration : new String[] {"flyway", "none"}) {
            File project = project("mybatis", "", "");
            System.setProperty(DdlConfig.MIGRATION, migration);
            for (String each : new String[] {"env.yml", "model/model.yml"}) {
                assertTrue(new File(project, "app/" + BLUEPRINT + "shop/" + each).delete());
            }
            put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB + ROOM);
            run(project, 0, "core");
            put(project, "examples/demo/settings.gradle", "");
            put(project, "examples/demo/" + BLUEPRINT + "demo/env.yml", env("demo", "mybatis", ""));
            put(project, "examples/demo/" + BLUEPRINT + "demo/model/model.yml", "entity:\n" + ROOM);

            put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB);
            String log = run(project, 0, "core");
            assertFalse(log.contains("left alone"), log);
            String schema = read(new File(project, "src/main/resources/db/schema-h2.sql"));
            assertFalse(schema.contains("CREATE TABLE room"), migration + schema);
        }
    }

    /** The base is of builds that knew no app: what a colleague generated since comes with a pull. */
    @Test
    public void aModuleThatCameWithAPullIsNotForgottenByAnOlderBase() throws Exception {
        File mine = project("jpa", "", "");
        File theirs = project("jpa", "", "");
        run(theirs, 0, "core", "app");
        Map<String, String> pulled = withoutBase(snapshot(theirs));
        for (String each : new String[] {"env.yml", "model/model.yml"}) {
            assertTrue(new File(mine, "app/" + BLUEPRINT + "shop/" + each).delete());
        }
        run(mine, 0, "core");
        assertTrue(FileOrder.list(new File(mine, "src/main/resources/db/migration/h2"))[0].delete());
        for (Map.Entry<String, String> en : pulled.entrySet()) put(mine, en.getKey(), en.getValue());

        String log = run(mine, 0, "core");

        assertSame(pulled, withoutBase(snapshot(mine)), log);
        assertTrue(log.contains("left alone: the DDL (db/), schema.yml - app (shop)"), log);
        log = run(mine, 0, "core", "app");
        assertSame(pulled, withoutBase(snapshot(mine)), log);
    }

    /** What names a module says that the project generated it, never that it has it still: that is its blueprint. */
    @Test
    public void whatIsNamedStillGoesWithTheBlueprint() throws Exception {
        String context = "    context:\n      uses: %s\n";
        File project = project("jpa", String.format(context, "[]"), String.format(context, "base"));
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        put(
                project,
                "app/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace("club: Club @ManyToOne", "clubId: long"));
        run(project, 0, "core", "app");
        checkout(project, true);
        for (String each : new String[] {"env.yml", "model/model.yml"}) {
            assertTrue(new File(project, "app/" + BLUEPRINT + "shop/" + each).delete());
        }

        String log = run(project, 0, "core");

        assertEquals(0, count(log, "left alone"), log);
        assertFalse(read(new File(project, "core/" + BLUEPRINT + "schema.yml")).contains("Member"), log);
        assertFalse(
                read(new File(project, "core/" + BLUEPRINT + "semantic_model.yml"))
                        .contains("shop"),
                log);
        assertFalse(
                read(new File(project, "core/" + BLUEPRINT + "context-map.md")).contains("shop"), log);
        assertFalse(state(project).contains("\"name\" : \"member\""), log);
        assertTrue(migrations(project).get(1).contains("-- DROP TABLE member"), log);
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
    public void aModuleWithoutADomainKeepsWhatItsOwnCodeUsesAndNoFileOfTheWholeProject() throws Exception {
        File project = project("jpa", "", "");
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        put(
                project,
                "app/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace("club: Club @ManyToOne", "clubId: long"));
        run(project, 0, "core", "app");
        put(
                project,
                "core/src/main/java/io/acme/own/Uses.java",
                "package io.acme.own;\n\nimport io.acme.base.dto.ClubDTO;\n\nclass Uses {\n    ClubDTO club;\n}\n");
        put(project, "core/" + BLUEPRINT + "notes.yml", "mine: true\n");
        for (String each : new String[] {"env.yml", "model/model.yml"}) {
            assertTrue(new File(project, "core/" + BLUEPRINT + "base/" + each).delete());
        }

        // elasticore { modules } names app alone from now on.
        String log = run(project, 0, "app");

        assertTrue(exists(project, "core", "ClubDTO.java"), log);
        assertFalse(exists(project, "core", "ClubRepository.java"), log);
        assertTrue(log.contains("core/src/main/java/io/acme/own/Uses.java still uses it"), log);
        for (String each : new String[] {"schema.yml", "semantic_model.yml"}) {
            assertTrue(new File(project, "app/" + BLUEPRINT + each).isFile(), each + log);
            assertFalse(new File(project, "core/" + BLUEPRINT + each).exists(), each + log);
        }
        assertTrue(new File(project, "core/" + BLUEPRINT + "notes.yml").isFile());

        // Used by nobody any more, it goes.
        assertTrue(new File(project, "core/src/main/java/io/acme/own/Uses.java").delete());
        log = run(project, 0, "app");
        assertFalse(exists(project, "core", "ClubDTO.java"), log);

        // Another module comes first: the project has one schema.yml, and what the developer called so stays.
        put(project, "a/" + BLUEPRINT + "base/env.yml", env("base", "jpa", ""));
        put(project, "a/" + BLUEPRINT + "base/model/model.yml", CLUB);
        put(project, "web/" + BLUEPRINT + "schema.yml", "mine: true\n");
        log = run(project, 0, "a", "app", "web");
        assertTrue(read(new File(project, "a/" + BLUEPRINT + "schema.yml")).contains("Member"), log);
        assertFalse(new File(project, "app/" + BLUEPRINT + "schema.yml").exists(), log);
        assertFalse(new File(project, "app/" + BLUEPRINT + "semantic_model.yml").exists(), log);
        assertTrue(new File(project, "web/" + BLUEPRINT + "schema.yml").isFile(), log);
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
        put(project, "app/settings.gradle", "");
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

    /** Its generated code is on disk, and its base is not in the repository. */
    @Test
    public void aProjectOfItsOwnInsideThisOneKeepsNoTableOfIt() throws Exception {
        for (String settings : new String[] {"", "settings.gradle", "settings.gradle.kts"}) {
            for (String migration : new String[] {"none", "flyway"}) {
                File project = project("jpa", "", "");
                System.setProperty(DdlConfig.MIGRATION, migration);
                for (String each : new String[] {"env.yml", "model/model.yml"}) {
                    assertTrue(new File(project, "app/" + BLUEPRINT + "shop/" + each).delete());
                }
                put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB + ROOM);
                run(project, 0, "core");
                String demo = "examples/demo/";
                put(project, demo + BLUEPRINT + "demo/env.yml", env("demo", "jpa", ""));
                put(project, demo + BLUEPRINT + "demo/model/model.yml", "entity:\n" + ROOM.replace("oom", "ack"));
                put(project, demo + "src/main/java/io/acme/demo/domain/model/Rack.java", "class Rack {}\n");
                if (!settings.isEmpty()) put(project, demo + settings, "");

                put(project, "core/" + BLUEPRINT + "base/model/model.yml", CLUB);
                String log = run(project, 0, "core");
                String schema = read(new File(project, "src/main/resources/db/schema-h2.sql"));
                assertTrue(schema.contains("CREATE TABLE club"), schema);
                assertFalse(schema.contains("CREATE TABLE room"), settings + migration + log);
                assertFalse(log.contains("left alone"), log);
            }
        }
    }

    @Test
    public void aCopyOfTheProjectInsideItIsNoneOfItsModules() throws Exception {
        // app writes its controllers into core, so the copies of app write files the base has.
        File project = project("jpa", "", "");
        File env = new File(project, "app/" + BLUEPRINT + "shop/env.yml");
        put(env, read(env).replace("control: ", "control: core://"));
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", MEMBER + ROOM);
        run(project, 0, "core", "app");
        for (Map.Entry<String, String> en : snapshot(project).entrySet()) {
            // A git worktree, and a backup of one module.
            if (en.getKey().matches("(core|app)/.*")) put(project, "wt/feature/" + en.getKey(), en.getValue());
            if (en.getKey().startsWith("app/")) put(project, "old/" + en.getKey(), en.getValue());
        }
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", MEMBER);

        // The tables are read off the sources, and the first run removes the entity's.
        String log = run(project, 0, "core", "app") + run(project, 0, "core", "app");

        assertEquals(0, count(log, "left alone"), log);
        assertFalse(exists(project, "core", "RoomController.java"), log);
        assertTrue(migrations(project).get(1).contains("-- DROP TABLE room"), log);
        // app itself left out: it is the one named, not its copies.
        log = run(project, 0, "core");
        assertTrue(log.contains(" - app (shop) has a blueprint"), log);
    }

    @Test
    public void withoutABaseABlueprintOfTheSameDomainsOrOfAnotherBuildIsNoneOfItsModules() throws Exception {
        File project = project("jpa", "", "");
        put(project, "app/src/main/java/io/acme/shop/domain/model/Member.java", "");
        LeftOutModules modules = new LeftOutModules(project, roots(project, "core"), null);
        assertTrue(modules.declares("Member", ""));

        // What the run has itself: a copy, or another module for the same domain.
        put(project, "examples/core/" + BLUEPRINT + "base/env.yml", env("base", "jpa", ""));
        put(project, "examples/core/" + BLUEPRINT + "base/model/model.yml", "entity:\n" + ROOM);
        put(project, "examples/core/src/main/java/io/acme/base/domain/model/Room.java", "");
        modules = new LeftOutModules(project, roots(project, "core"), null);
        assertFalse(modules.declares("Room", ""));

        // A domain of its own: one of the project's as far as anyone can tell, but for a base of its own.
        put(project, "examples/core/" + BLUEPRINT + "demo/env.yml", env("demo", "jpa", ""));
        put(project, "examples/core/" + BLUEPRINT + "demo/model/model.yml", "entity:\n" + ROOM);
        put(project, "examples/core/src/main/java/io/acme/demo/domain/model/Room.java", "");
        modules = new LeftOutModules(project, roots(project, "core"), null);
        assertTrue(modules.declares("Room", ""));
        put(project, "examples/.elasticore/generated-base.zip", "");
        modules = new LeftOutModules(project, roots(project, "core"), null);
        assertFalse(modules.declares("Room", ""));
        assertTrue(modules.declares("Member", ""));
    }

    @Test
    public void aTableIsKeptWhateverItsEntityIsCalled() throws Exception {
        for (String name : new String[] {"shelf", "\uace0\uac1d"}) {
            for (String mode : new String[] {"jpa", "mybatis"}) {
                File project = project(mode, "", "");
                put(
                        project,
                        "app/" + BLUEPRINT + "shop/model/model.yml",
                        "entity:\n" + ROOM.replace("Room", name).replace("roomId", "shelfId"));
                run(project, 0, "core", "app");
                Map<String, String> whole = snapshot(project);
                assertTrue(state(project).contains("\"name\" : \"" + name + "\""), state(project));
                assertUnchanged(whole, project, run(project, 0, "core"));
                assertUnchanged(whole, project, run(project, 0, "core", "app"));
            }
        }
    }

    @Test
    public void twoModulesHoldOneDomainOneAtATime() throws Exception {
        // As two Maven profiles, or two Gradle builds, have it: each its own shop, with a database of its own.
        File project = project("jpa", "", "    ddl:\n      separate: true\n");
        put(
                project,
                "shop-b/" + BLUEPRINT + "shop/env.yml",
                read(new File(project, "app/" + BLUEPRINT + "shop/env.yml")));
        put(project, "shop-b/" + BLUEPRINT + "shop/model/model.yml", MEMBER + "      phone: string(20)\n" + ROOM);
        run(project, 0, "core", "app");
        String log = run(project, 0, "core", "shop-b");
        assertTrue(log.contains(" - app (shop) has a blueprint"), log);
        Map<String, String> both = snapshot(project);
        assertTrue(
                both.get("shop-b/src/main/java/io/acme/shop/dto/MemberDTO.java").contains("phone"), log);
        assertFalse(
                both.get("app/src/main/java/io/acme/shop/dto/MemberDTO.java").contains("phone"), log);

        assertUnchanged(both, project, run(project, 0, "core", "app"));
        assertUnchanged(both, project, run(project, 0, "core", "shop-b"));

        // Room, which the module left out has too, goes: from the code, and from the history of its own that app has.
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", MEMBER + ROOM);
        run(project, 0, "core", "app");
        put(
                project,
                "app/src/main/java/io/acme/own/Uses.java",
                "package io.acme.own;\n\nimport io.acme.shop.dto.RoomDTO;\n\nclass Uses {\n    RoomDTO room;\n}\n");
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", MEMBER);
        log = run(project, 0, "core", "app") + run(project, 0, "core", "app");
        assertFalse(exists(project, "app", "Room.java"), log);
        String state = read(new File(project, "app/src/main/resources/db/shop/migration/schema-state.json"));
        assertFalse(state.contains("\"name\" : \"room\""), state);
        // But not what app's own code uses: the other module's is not there for it.
        assertTrue(exists(project, "app", "RoomDTO.java"), log);
        assertTrue(exists(project, "shop-b", "Room.java"), log);
    }

    @Test
    public void twoModulesWithADomainOfOneNameInOneRunAreSaid() throws Exception {
        File project = project("jpa", "", "");
        // Named as its folder is, and in packages of its own.
        put(
                project,
                "shop-b/" + BLUEPRINT + "shop/env.yml",
                env("shop", "jpa", "").replace("    domainName: shop\n", "").replace("io.acme.", "io.acme.b."));
        put(project, "shop-b/" + BLUEPRINT + "shop/model/model.yml", "entity:\n" + ROOM);
        String said =
                "app/" + BLUEPRINT + "shop/env.yml:4: [shop] env.yml config.domainName is the name of two domains,"
                        + " here and in shop-b/" + BLUEPRINT + "shop/env.yml:1 - ";
        assertEquals(1, count(run(project, 0, "core", "app", "shop-b"), said));
        assertEquals(0, count(run(project, 0, "core", "app"), "the name of two domains"));

        // The 2.x generator, whose build a DSL warning fails, says it and goes on.
        System.setProperty("elasticore.rules.v2", "true");
        assertEquals(1, count(extract(project, "core", "app", "shop-b"), said));
        assertEquals(
                0,
                io.elasticore.base.util.ConsoleLog.storedLogs("DSL_WARN").stream()
                        .filter(w -> w.contains("the name of two domains"))
                        .count());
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

    /** The semantic model is checked as the other files are, where the run would write it. */
    @Test
    public void theSemanticModelOfAPartIsNotCalledStale() throws Exception {
        File project = project("jpa", "", "");
        put(
                project,
                "app/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace("club: Club @ManyToOne", "clubId: long"));
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        run(project, 0, "core", "app");
        System.setProperty("elasticore.validate", "true");
        // Of the two: the one with the file, and the one that has none of its own beside it.
        for (String module : new String[] {"core", "app"}) {
            String log = run(project, 0, module);
            assertFalse(log.contains("stale: "), log);
        }
        // The whole project's is.
        put(project, "core/" + BLUEPRINT + "semantic_model.yml", "version: old\n");
        String log = run(project, 1, "core", "app");
        assertTrue(log.contains("semantic_model.yml"), log);
    }

    /** A name YAML reads as something else is in quotes in schema.yml, and a type of its module like the others. */
    @Test
    public void aTypeInQuotesKeepsTheSchemaToo() throws Exception {
        File project = project("jpa", "", "");
        put(
                project,
                "app/" + BLUEPRINT + "shop/model/model.yml",
                "entity:\n  On:\n    meta: entity @table(switches)\n    fields:\n      switchId: long @id @sequence\n");
        run(project, 0, "core", "app");
        String schema = read(new File(project, "core/" + BLUEPRINT + "schema.yml"));
        assertTrue(schema.contains("\n  \"On\":\n"), schema);

        String log = run(project, 0, "core");

        assertEquals(schema, read(new File(project, "core/" + BLUEPRINT + "schema.yml")), log);
        assertTrue(log.contains("schema.yml - app (shop)"), log);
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
        assertTrue(read(new File(project, "core/" + BLUEPRINT + "schema.yml")).contains("  Member:"), log);
        Map<String, String> first = snapshot(project);
        assertUnchanged(first, project, run(project, 0, "core"));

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
}
