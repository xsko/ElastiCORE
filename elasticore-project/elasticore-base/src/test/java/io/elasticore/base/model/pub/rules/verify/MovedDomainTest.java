package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * A domain whose blueprint is put into another module takes along what was generated for it: each file is in the new
 * module and no longer in the old one, with what the developer wrote in it and the base it is merged with. The
 * developer's own files stay where they are, and are named. The tables, their migrations and the mapping are as before.
 */
public class MovedDomainTest extends ModulesProject {

    private static final String TICKET = String.join(
            "\n",
            "entity:",
            "  Ticket:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      ticketId: long @id @sequence",
            "      title: string(30)",
            "");

    private static final String USES = "src/main/java/io/acme/shop/own/Uses.java";
    private static final String KOREAN = "src/main/resources/i18n/shop-messages_ko.properties";

    /** app has shop and crm; a service of shop is edited, and a class beside it written by hand. */
    private File project(String mode, String config) throws Exception {
        File project = project(mode, "", config);
        put(project, "app/" + BLUEPRINT + "crm/env.yml", env("crm", mode, config));
        put(project, "app/" + BLUEPRINT + "crm/model/model.yml", TICKET);
        return project;
    }

    private static void write(File project) throws IOException {
        edit(find(project, "app", "MemberCoreService.java"));
        put(
                project,
                "app/" + USES,
                "package io.acme.shop.own;\n\nimport io.acme.shop.dto.MemberDTO;\n\nclass Uses {\n"
                        + "    MemberDTO member;\n}\n");
        put(project, "app/" + KOREAN, "elasticore.notFound=\n");
    }

    private static void move(File project) throws IOException {
        Files.createDirectories(new File(project, "web/" + BLUEPRINT).toPath());
        Files.move(
                new File(project, "app/" + BLUEPRINT + "shop").toPath(),
                new File(project, "web/" + BLUEPRINT + "shop").toPath());
    }

    /** The files with those of shop in web/ instead of app/, their bases too. */
    private static Map<String, String> moved(Map<String, String> before) {
        Map<String, String> out = new TreeMap<String, String>();
        for (Map.Entry<String, String> en : before.entrySet()) {
            String path = en.getKey();
            boolean goes = path.matches("(base:)?app/.*(Member|Shop|Grade|/shop).*")
                    && !path.endsWith(USES)
                    && !path.endsWith(KOREAN);
            out.put(goes ? path.replaceFirst("app/", "web/") : path, en.getValue());
        }
        return out;
    }

    @Test
    public void whatWasGeneratedForADomainGoesWithItAndNothingElseChanges() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project = project(mode, "    testCode: contract\n    schemaInfo: model\n");
            run(project, 0, "core", "app");
            write(project);
            Map<String, String> before = snapshot(project);
            move(project);

            String log = run(project, 0, "core", "app", "web");

            assertUnchanged(moved(before), project, mode + ": " + log);
            assertTrue(
                    log.contains(" of shop from app/ to web/, with what you wrote in them;"
                            + " written by hand and left in app/: " + USES + ", " + KOREAN + System.lineSeparator()),
                    log);
            assertEquals(1, count(log, "[elcore3] moved:"), log);
            assertFalse(log.contains("was generated, the DSL no longer produces it"), log);

            log = run(project, 0, "core", "app", "web");
            assertUnchanged(moved(before), project, mode + ": " + log);
            assertEquals(0, count(log, "[elcore3] moved:"), log);

            // Its base went along: the next change of the DSL is merged into what was edited.
            put(
                    project,
                    "web/" + BLUEPRINT + "shop/model/model.yml",
                    MEMBER.replace("@expose(20)", "@expose(20) @access(delete=admin)"));
            run(project, 0, "core", "app", "web");
            String merged = read(find(project, "web", "MemberCoreService.java"));
            assertTrue(merged.contains("written by hand") && merged.contains("admin"), merged);
        }
    }

    @Test
    public void itsFilesWaitForABuildThatHasTheNewModule() throws Exception {
        // Into a module this project generates, and into one it never did.
        for (String to : new String[] {"core", "web"}) {
            for (String config : new String[] {"", "    ddl:\n      separate: true\n", "    mapping: xml\n"}) {
                File project = project("jpa", config);
                run(project, 0, "core", "app");
                write(project);
                edit(find(project, "app", "MemberDTO.java"));
                Map<String, String> before = snapshot(project);
                Files.createDirectories(new File(project, to + "/" + BLUEPRINT).toPath());
                Files.move(
                        new File(project, "app/" + BLUEPRINT + "shop").toPath(),
                        new File(project, to + "/" + BLUEPRINT + "shop").toPath());
                Map<String, String> waiting = new TreeMap<String, String>();
                for (Map.Entry<String, String> en : before.entrySet()) {
                    waiting.put(
                            en.getKey().replace("app/" + BLUEPRINT + "shop", to + "/" + BLUEPRINT + "shop"),
                            en.getValue());
                }

                // app alone, twice: what was generated for shop is there as it was, and so is its base.
                String log = run(project, 0, "app");
                assertUnchanged(waiting, project, to + config + log);
                assertTrue(log.contains("has a blueprint and is not among this run's modules"), log);
                assertTrue(log.contains(to.equals("core") ? " - core (base, shop) has" : "web (shop) has"), log);
                log = run(project, 0, "app");
                assertUnchanged(waiting, project, to + config + log);

                log = run(project, 0, "core", "app", "web");
                assertTrue(log.contains("from app/ to " + to + "/, with what you wrote in them"), log);
                put(
                        project,
                        to + "/" + BLUEPRINT + "shop/model/model.yml",
                        MEMBER.replace("@expose(20)", "@expose(20) @access(delete=admin)") + "      size: int\n");
                log = run(project, 0, "core", "app", "web");
                assertFalse(exists(project, "app", "MemberDTO.java"), log);
                String dto = read(find(project, to, "MemberDTO.java"));
                assertTrue(dto.contains("written by hand") && dto.contains("size"), dto + log);
                String service = read(find(project, to, "MemberCoreService.java"));
                assertTrue(service.contains("written by hand") && service.contains("admin"), service + log);
            }
        }
    }

    /** Two domains of one module whose entities are in one package. */
    private static int withOneQ() {
        return CheckedRun.runWithout(
                CheckedRun.Rule.NO_FILE_TWICE,
                "each domain writes the Q class of the package, and that of the first one is gone");
    }

    @Test
    public void whatTheDslNoLongerSaysIsStillCleanedUpBesideIt() throws Exception {
        // shop is in core now, which the build does not have, and writes into the packages crm does. A class of crm's
        // goes with its entity all the same.
        File project = project("jpa", "");
        File crm = new File(project, "app/" + BLUEPRINT + "crm/env.yml");
        put(crm, read(crm).replace("io.acme.crm", "io.acme.shop"));
        put(project, "app/" + BLUEPRINT + "crm/model/model.yml", TICKET + ROOM);
        run(MovedDomainTest::withOneQ, project, 0, "core", "app");
        Files.move(
                new File(project, "app/" + BLUEPRINT + "shop").toPath(),
                new File(project, "core/" + BLUEPRINT + "shop").toPath());
        put(project, "app/" + BLUEPRINT + "crm/model/model.yml", TICKET);

        String log = run(project, 0, "app");

        assertFalse(exists(project, "app", "RoomDTO.java"), log);
        assertTrue(exists(project, "app", "TicketDTO.java"), log);
        assertTrue(exists(project, "app", "MemberDTO.java"), log);
        assertTrue(exists(project, "app", "ShopMapper.java"), log);
    }

    @Test
    public void aChangeOfTheDslInTheSameBuildIsMergedIntoWhatWent() throws Exception {
        File project = project("jpa", "");
        run(project, 0, "core", "app");
        write(project);
        move(project);
        // The module it was in has no domain left, and is no longer told.
        File crm = new File(project, "app/" + BLUEPRINT + "crm");
        Files.move(crm.toPath(), new File(project, "core/" + BLUEPRINT + "crm").toPath());
        put(
                project,
                "web/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace("@expose(20)", "@expose(20) @access(delete=admin)")
                        .replace("      grade: Grade\n", "      grade: Grade\n      phone: string(20)\n"));

        String log = run(project, 0, "core", "web");

        String merged = read(find(project, "web", "MemberCoreService.java"));
        assertTrue(merged.contains("written by hand") && merged.contains("admin"), merged);
        assertEquals(java.util.Collections.singletonList("Uses.java"), sources(project, "app"), log);
        assertTrue(exists(project, "core", "TicketController.java"), log);
        assertEquals(2, migrations(project).size(), log);
        assertTrue(migrations(project).get(1).contains("ALTER TABLE member ADD COLUMN phone"), log);
        assertFalse(migrations(project).get(1).contains("CREATE TABLE"), log);
    }

    @Test
    public void aRunOfTheDomainAloneTakesItsFilesAlongToo() throws Exception {
        File project = project("jpa", "");
        run(project, 0, "core", "app");
        write(project);
        Map<String, String> before = snapshot(project);
        move(project);
        // Another domain's run knows nothing of it.
        System.setProperty("elasticore.domain", "base");
        String log = run(project, 0, "core", "app", "web");
        assertEquals(0, count(log, "[elcore3] moved:"), log);

        System.setProperty("elasticore.domain", "shop");
        log = run(project, 0, "core", "app", "web");
        assertUnchanged(moved(before), project, log);
        assertEquals(1, count(log, "[elcore3] moved:"), log);

        System.clearProperty("elasticore.domain");
        log = run(project, 0, "core", "app", "web");
        assertUnchanged(moved(before), project, log);
    }

    @Test
    public void theHistoryOfADatabaseOfItsOwnGoesOnInTheNewModule() throws Exception {
        File project = project("jpa", "    ddl:\n      separate: true\n");
        run(project, 0, "core", "app");
        Map<String, String> before = snapshot(project);
        assertTrue(before.containsKey("app/src/main/resources/db/shop/migration/schema-state.json"));
        move(project);

        // A check before the build reads the history where it is, and writes nothing.
        Map<String, String> put = snapshot(project);
        System.setProperty("elasticore.validate", "true");
        String log = run(project, 1, "core", "app", "web");
        assertFalse(log.contains("migration(s) not written yet"), log);
        assertUnchanged(put, project, log);
        System.clearProperty("elasticore.validate");
        // Nor is its schema called stale by the check that does not run the DDL.
        System.setProperty("elasticore.migration.check", "true");
        log = run(project, 0, "core", "app", "web");
        assertTrue(log.contains("  removed: 0,"), log);
        System.clearProperty("elasticore.migration.check");

        log = run(project, 0, "core", "app", "web");
        assertUnchanged(moved(before), project, log);
        assertTrue(log.contains("generated file(s) and db/shop/migration of shop from app/ to web/"), log);

        put(
                project,
                "web/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace("      grade: Grade\n", "      grade: Grade\n      phone: string(20)\n"));
        log = run(project, 0, "core", "app", "web");
        File[] history = new File(project, "web/src/main/resources/db/shop/migration/h2").listFiles();
        // The order of a listing is the file system's: by name on Windows, any on Linux.
        if (history != null) Arrays.sort(history);
        assertEquals(2, history == null ? 0 : history.length, log);
        assertTrue(read(history[1]).contains("ALTER TABLE member ADD COLUMN phone"), log);
    }

    @Test
    public void theMappingInXmlGoesWithTheClassesItMaps() throws Exception {
        File project = project("jpa", "    mapping: xml\n");
        run(project, 0, "core", "app");
        String path = "/src/main/resources/META-INF/orm.xml";
        move(project);
        String log = run(project, 0, "core", "app", "web");
        // crm stays, with its part of the file.
        assertEquals("[io.acme.crm.domain.model.Ticket]", mapped(project, "app" + path), log);
        assertEquals("[io.acme.shop.domain.model.Member]", mapped(project, "web" + path), log);
        assertEquals(1, migrations(project).size(), log);

        // Nothing mapped is left where the file was: it goes as it is, edits and base too.
        project = project("jpa", "    mapping: xml\n");
        Files.move(
                new File(project, "app/" + BLUEPRINT + "crm").toPath(),
                new File(project, "core/" + BLUEPRINT + "crm").toPath());
        put(new File(project, "core/" + BLUEPRINT + "crm/env.yml"), env("crm", "jpa", ""));
        run(project, 0, "core", "app");
        File orm = new File(project, "app" + path);
        put(orm, read(orm).replace("</entity-mappings>", "    <!-- mine -->\n</entity-mappings>"));
        Map<String, String> before = snapshot(project);
        move(project);
        log = run(project, 0, "core", "app", "web");
        Map<String, String> after = snapshot(project);
        assertFalse(after.containsKey("app" + path), log);
        assertEquals(before.get("app" + path), after.get("web" + path), log);
        assertEquals(before.get("base:app" + path), after.get("base:web" + path), log);
        assertEquals(1, migrations(project).size(), log);
    }

    @Test
    public void aRunOfTheDomainAloneTakesItsPartOfTheMapping() throws Exception {
        for (String merge : new String[] {"true", "false"}) {
            File project = project("jpa", "    mapping: xml\n");
            System.setProperty("elasticore.merge", merge);
            run(project, 0, "core", "app");
            move(project);
            System.setProperty("elasticore.domain", "shop");
            String log = run(project, 0, "core", "app", "web");
            System.clearProperty("elasticore.domain");
            String path = "/src/main/resources/META-INF/orm.xml";
            assertEquals("[io.acme.crm.domain.model.Ticket]", mapped(project, "app" + path), log);
            assertEquals("[io.acme.shop.domain.model.Member]", mapped(project, "web" + path), log);
            // As the next build of every domain writes it.
            String alone = read(new File(project, "app" + path));
            log = run(project, 0, "core", "app", "web");
            assertEquals(alone, read(new File(project, "app" + path)), log);
            assertEquals("[io.acme.shop.domain.model.Member]", mapped(project, "web" + path), log);
        }
    }

    @Test
    public void inTheFirstThreeZeroBuildTheStampedFilesOfAModuleThatIsEmptyNowGoToo() throws Exception {
        File project = project("jpa", "", "");
        System.setProperty("elasticore.rules.v2", "true");
        System.clearProperty("elasticore.rules.v3");
        extract(project, "core", "app");
        System.clearProperty("elasticore.rules.v2");
        System.setProperty("elasticore.rules.v3", "true");
        try (java.util.stream.Stream<java.nio.file.Path> all = Files.walk(project.toPath())) {
            for (java.nio.file.Path p :
                    all.filter(f -> f.toString().endsWith(".java")).collect(java.util.stream.Collectors.toList())) {
                put(p.toFile(), read(p.toFile()).replaceFirst("(?<=_V)\\S+", "2.2"));
            }
        }
        edit(find(project, "app", "MemberDTO.java"));
        move(project);
        // No base yet names the module, and without a domain it is not told.
        String log = run(project, 0, "core", "web");
        String merged = read(find(project, "web", "MemberDTO.java"));
        assertTrue(merged.startsWith("package ") && merged.contains("written by hand"), merged + log);
        assertTrue(sources(project, "app").isEmpty(), log);
    }

    private static String mapped(File project, String orm) throws IOException {
        return OrmMapping.classesOf(read(new File(project, orm))).toString();
    }

    @Test
    public void inKotlinAndForAClientAsWell() throws Exception {
        String[][] kinds = {{"elasticore.rules.kt", ".kt"}, {"elasticore.rules.ts", ".ts"}};
        for (String[] kind : kinds) {
            File project = project("jpa", "");
            System.setProperty(kind[0], "true");
            try {
                run(project, 0, "core", "app");
                edit(find(project, "app", "MemberDTO" + kind[1]));
                Map<String, String> before = snapshot(project);
                move(project);
                String log = run(project, 0, "core", "app", "web");
                Map<String, String> after = snapshot(project);
                for (Map.Entry<String, String> en : moved(before).entrySet()) {
                    assertEquals(en.getValue(), after.get(en.getKey()), en.getKey() + log);
                }
                assertFalse(exists(project, "app", "MemberDTO" + kind[1]), log);
                assertTrue(read(find(project, "web", "MemberDTO" + kind[1])).contains("written by hand"), log);
            } finally {
                System.clearProperty(kind[0]);
            }
        }
    }

    @Test
    public void whereThePackagesAreSharedOnlyTheDomainsOwnClassesGo() throws Exception {
        File project = project("jpa", "");
        for (String domain : new String[] {"shop", "crm"}) {
            File env = new File(project, "app/" + BLUEPRINT + domain + "/env.yml");
            put(env, read(env).replace("io.acme." + domain, "io.acme.all"));
        }
        run(MovedDomainTest::withOneQ, project, 0, "core", "app");
        edit(find(project, "app", "MemberDTO.java"));
        edit(find(project, "app", "PageableObject.java"));
        String ticket = read(find(project, "app", "TicketDTO.java"));
        move(project);
        String log = run(project, 0, "core", "app", "web");
        assertTrue(read(find(project, "web", "MemberDTO.java")).contains("written by hand"), log);
        assertFalse(exists(project, "app", "MemberDTO.java"), log);
        // crm's too: what was written in it stays, and the domain that is in web now has one as generated.
        assertTrue(read(find(project, "app", "PageableObject.java")).contains("written by hand"), log);
        assertFalse(read(find(project, "web", "PageableObject.java")).contains("written by hand"), log);
        assertEquals(ticket, read(find(project, "app", "TicketDTO.java")), log);
    }

    @Test
    public void aNamespaceOfAnotherModuleTakesItsFilesAlong() throws Exception {
        File project = project("jpa", "");
        run(project, 0, "core", "app", "web");
        edit(find(project, "app", "MemberController.java"));
        Map<String, String> before = snapshot(project);
        File env = new File(project, "app/" + BLUEPRINT + "shop/env.yml");
        String own = read(env);
        put(env, own.replace("control: ", "control: web://"));
        String log = run(project, 0, "core", "app", "web");
        assertTrue(read(find(project, "web", "MemberController.java")).contains("written by hand"), log);
        assertFalse(exists(project, "app", "MemberController.java"), log);
        assertTrue(exists(project, "app", "MemberCoreService.java"), log);
        // And back.
        put(env, own);
        log = run(project, 0, "core", "app", "web");
        assertUnchanged(before, project, log);
    }

    @Test
    public void whatTheDeveloperMovedByHandHasItsBaseAgain() throws Exception {
        File project = project("jpa", "");
        run(project, 0, "core", "app");
        write(project);
        move(project);
        Files.createDirectories(new File(project, "web/src/main/java/io/acme").toPath());
        Files.move(
                new File(project, "app/src/main/java/io/acme/shop").toPath(),
                new File(project, "web/src/main/java/io/acme/shop").toPath());
        // One of them deleted on the way, and a class of the developer's own where another would be.
        assertTrue(find(project, "web", "MemberRepository.java").delete());
        put(find(project, "app", "MemberController.java"), read(find(project, "app", "MemberController.java")));
        put(
                project,
                "web/src/main/java/io/acme/web/MemberController.java",
                "package io.acme.web;\n\nclass MemberController {}\n");
        put(
                project,
                "web/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace("@expose(20)", "@expose(20) @access(delete=admin)"));

        String log = run(project, 0, "core", "app", "web");

        String merged = read(find(project, "web", "MemberCoreService.java"));
        assertTrue(merged.contains("written by hand") && merged.contains("admin"), merged + log);
        assertTrue(exists(project, "web", "MemberRepository.java"), log);
        assertTrue(read(find(project, "web", "MemberController.java")).contains("class MemberController {}"), log);
    }

    @Test
    public void copiesAnEarlierVersionLeftGoAndEditedOnesAreNamed() throws Exception {
        File project = project("jpa", "");
        run(project, 0, "core", "app");
        Map<String, String> before = snapshot(project);
        move(project);
        run(project, 0, "core", "app", "web");
        // As 3.1.0-rc5 left it: the classes in the old module too, known to the base.
        GeneratedCache base = GeneratedCache.load(project);
        for (String path : new String[] {"service", "repository"}) {
            for (Map.Entry<String, String> en : before.entrySet()) {
                if (!en.getKey().startsWith("app/")
                        || !en.getKey().matches(".*/(Member|Shop)\\w*(Service|Repository)\\w*.java")) continue;
                put(project, en.getKey(), en.getValue());
                base.put(en.getKey(), en.getValue());
            }
        }
        base.save();
        edit(find(project, "app", "MemberService.java"));

        String log = run(project, 0, "core", "app", "web");

        assertEquals(
                java.util.Collections.singletonList("MemberService.java"),
                without(sources(project, "app"), "Ticket", "Crm"),
                log);
        assertTrue(
                log.contains("MemberService.java was generated, the DSL no longer produces it, and it has been edited"),
                log);
        assertTrue(log.contains(" declares the same class now, so the build has it twice until this one goes."), log);
    }

    @Test
    public void theChecksReadWhatWouldGoWhereItIs() throws Exception {
        File project = project("jpa", "");
        run(project, 0, "core", "app");
        write(project);
        move(project);
        put(
                project,
                "web/" + BLUEPRINT + "shop/model/model.yml",
                MEMBER.replace("@expose(20)", "@expose(20) @access(delete=admin)"));
        Map<String, String> before = snapshot(project);

        System.setProperty("elasticore.validate", "true");
        String log = run(project, 1, "core", "app", "web");
        assertTrue(log.contains("stale: web/src/main/java/io/acme/shop/application/MemberCoreService.java"), log);
        assertFalse(log.contains("no longer produced:"), log);
        assertFalse(log.contains("migration(s) not written yet"), log);
        assertTrue(read(new File(project, "build/elasticore/validate.md")).contains("[elcore3] moved: "), log);
        System.clearProperty("elasticore.validate");

        System.setProperty("elasticore.migration.check", "true");
        log = run(project, 0, "core", "app", "web");
        assertTrue(log.contains("MemberCoreService.java  MERGED(your edits kept)"), log);
        assertTrue(log.contains("  removed: 0,"), log);
        assertTrue(
                read(new File(project, "build/elasticore/migration-check.md")).contains("[elcore3] moved: "), log);
        System.clearProperty("elasticore.migration.check");

        assertUnchanged(before, project, log);
        run(project, 0, "core", "app", "web");
        System.setProperty("elasticore.validate", "true");
        run(project, 0, "core", "app", "web");
    }

    @Test
    public void withoutMergingTheStampedFilesGoAsTheyAre() throws Exception {
        File project = project("jpa", "");
        System.setProperty("elasticore.merge", "false");
        run(project, 0, "core", "app");
        write(project);
        String edited = read(find(project, "app", "MemberCoreService.java"));
        move(project);
        String log = run(project, 0, "core", "app", "web");
        assertEquals(edited, read(find(project, "web", "MemberCoreService.java")), log);
        assertEquals(
                java.util.Collections.singletonList("Uses.java"),
                without(sources(project, "app"), "Ticket", "Crm"),
                log);
        assertFalse(exists(project, "app", "shop-messages.properties"), log);
    }

    @Test
    public void aFileThatCannotBeMovedStopsTheRunAndIsStillThere() throws Exception {
        File project = project("jpa", "");
        System.setProperty(DdlConfig.MIGRATION, "none");
        run(project, 0, "core", "app");
        write(project);
        String edited = read(find(project, "app", "MemberCoreService.java"));
        move(project);
        // A file where the folder would be.
        put(project, "web/src/main/java/io/acme/shop/application", "in the way");
        String log = run(project, 1, "core", "app", "web");
        assertTrue(log.contains("the file the module it was in before has cannot be moved here"), log);
        assertEquals(edited, read(find(project, "app", "MemberCoreService.java")), log);
        // Out of the way, the next run takes it along.
        assertTrue(new File(project, "web/src/main/java/io/acme/shop/application").delete());
        log = run(project, 0, "core", "app", "web");
        assertEquals(edited, read(find(project, "web", "MemberCoreService.java")), log);
        assertFalse(exists(project, "app", "MemberCoreService.java"), log);
    }

    private static List<String> sources(File project, String module) throws IOException {
        try (java.util.stream.Stream<java.nio.file.Path> all = Files.walk(new File(project, module).toPath())) {
            return all.map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".java"))
                    .sorted()
                    .collect(java.util.stream.Collectors.toList());
        }
    }

    private static List<String> without(List<String> names, String... parts) {
        List<String> out = new java.util.ArrayList<String>(names);
        for (String part : parts) out.removeIf(n -> n.contains(part));
        // crm's own support types.
        out.removeIf(n -> n.equals("PageableObject.java") || n.equals("SortableObject.java") || n.equals("Q.java"));
        return out;
    }
}
