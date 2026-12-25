package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.File;
import java.nio.file.Files;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A namespace names another module (control: core://io.acme.web), and a run is told of the domain's module without that
 * one: what goes there is written neither there nor in the domain's own module, where it would be a second copy.
 */
public class NamespaceOfModuleLeftOutTest extends ModulesProject {

    private static final String CONTROLLER = "src/main/java/io/acme/web/MemberController.java";

    /** It names no type of core's, which a build of app alone does not know. */
    private static final String ALONE = MEMBER.replace("club: Club @ManyToOne", "clubId: long");

    /** app's controllers go into core. */
    private File project(String config) throws Exception {
        File project = project("jpa", "", config);
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", ALONE);
        namespace(project, "control: ", "control: core://");
        return project;
    }

    private static void namespace(File project, String was, String is) throws Exception {
        File env = new File(project, "app/" + BLUEPRINT + "shop/env.yml");
        put(env, read(env).replace(was, is));
    }

    private static String labelled(String model) {
        return model.replace("name: string(30)", "name: string(30) @label(ko=\"이름\") -- Name");
    }

    @Test
    public void theFilesAreAsTheyWereWithOrWithoutABase() throws Exception {
        for (String merge : new String[] {"true", "false"}) {
            File project = project("    schemaInfo: model\n    testCode: contract\n");
            System.setProperty("elasticore.merge", merge);
            put(project, "app/" + BLUEPRINT + "shop/model/model.yml", labelled(ALONE));
            run(project, 0, "core", "app");
            Map<String, String> whole = snapshot(project);
            for (String each : new String[] {
                CONTROLLER,
                "src/main/resources/i18n/shop-messages.properties",
                "src/main/resources/i18n/shop-labels_ko.properties",
                "src/main/resources/elasticore/shop-schema.json"
            }) {
                assertTrue(whole.containsKey("core/" + each), each + " of " + whole.keySet());
            }

            String log = run(project, 0, "app");
            assertUnchanged(whole, project, log);
            assertTrue(log.contains("MemberController.java  SKIP(core is not among this run's modules)"), log);
            assertTrue(log.contains(" - core (base) has a blueprint and is not among this run's modules; build"), log);

            // Not one of the checks' either.
            System.setProperty("elasticore.validate", "true");
            log = run(project, 0, "app");
            assertUnchanged(whole, project, log);
            System.clearProperty("elasticore.validate");
        }
    }

    @Test
    public void oneThatIsNewWaitsForTheModule() throws Exception {
        File project = project("");
        // The first build of all is of app alone.
        String log = run(project, 0, "app");
        assertFalse(exists(project, "app", "MemberController.java"), log);
        assertFalse(exists(project, "core", "MemberController.java"), log);
        assertTrue(log.contains("left alone: core (base) has a blueprint"), log);
        assertTrue(log.contains("modules; 3 file(s) that go there are not written; build with it"), log);
        run(project, 0, "app");

        log = run(project, 0, "core", "app");
        assertTrue(new File(project, "core/" + CONTROLLER).isFile(), log);
        assertFalse(log.contains("left alone"), log);

        // An entity more, with core left out again.
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", ALONE + ROOM);
        log = run(project, 0, "app");
        assertTrue(exists(project, "app", "Room.java"), log);
        assertFalse(exists(project, "app", "RoomController.java"), log);
        assertFalse(exists(project, "core", "RoomController.java"), log);
        run(project, 0, "core", "app");
        assertTrue(exists(project, "core", "RoomController.java"));
    }

    @Test
    public void theCopiesAnEarlierBuildLeftGo() throws Exception {
        File project = project("");
        run(project, 0, "core", "app");
        Map<String, String> whole = snapshot(project);
        // As a build of app alone left them until 3.1: in both modules, and in the base.
        GeneratedCache cache = GeneratedCache.load(project);
        for (String each : new String[] {CONTROLLER, CONTROLLER.replace("MemberController", "ShopApiErrors")}) {
            String text = read(new File(project, "core/" + each));
            put(project, "app/" + each, text);
            cache.put("app/" + each, text);
        }
        cache.save();

        String log = run(project, 0, "app");
        assertUnchanged(whole, project, log);

        // One that was edited is the developer's, and named.
        put(project, "app/" + CONTROLLER, read(new File(project, "core/" + CONTROLLER)));
        cache = GeneratedCache.load(project);
        cache.put("app/" + CONTROLLER, read(new File(project, "core/" + CONTROLLER)));
        cache.save();
        edit(new File(project, "app/" + CONTROLLER));
        log = run(project, 0, "core", "app");
        assertTrue(exists(project, "app", "MemberController.java"), log);
        assertTrue(log.contains("app/" + CONTROLLER + " was generated"), log);
        assertTrue(log.contains("core/" + CONTROLLER + " declares the same class now"), log);
    }

    @Test
    public void oneThatNoBuildHadInTheModuleGoesOnWhereItIs() throws Exception {
        File project = project("");
        // Generated before the namespace named core: the controllers are app's.
        namespace(project, "control: core://", "control: ");
        run(project, 0, "app");
        edit(new File(project, "app/" + CONTROLLER));
        namespace(project, "control: ", "control: core://");
        put(
                project,
                "app/" + BLUEPRINT + "shop/model/model.yml",
                ALONE.replace("(20)\n    fields:\n      memberId", "(20) @readonly\n    fields:\n      memberId"));

        String log = run(project, 0, "app");
        String text = read(new File(project, "app/" + CONTROLLER));
        assertTrue(text.contains("written by hand") && !text.contains("@DeleteMapping"), text + log);

        log = run(project, 0, "core", "app");
        assertFalse(new File(project, "app/" + CONTROLLER).exists(), log);
        assertTrue(read(new File(project, "core/" + CONTROLLER)).contains("written by hand"), log);
    }

    @Test
    public void whatWasInAThirdModuleWaitsThere() throws Exception {
        File project = project("");
        put(project, "web/" + BLUEPRINT + "front/env.yml", env("front", "jpa", ""));
        put(project, "web/" + BLUEPRINT + "front/model/model.yml", "entity:\n" + ROOM);
        run(project, 0, "core", "app", "web");
        edit(new File(project, "core/" + CONTROLLER));
        // The controllers go into web from now on, and the next build does not have it.
        namespace(project, "control: core://", "control: web://");
        Map<String, String> before = snapshot(project);

        String log = run(project, 0, "core", "app");
        assertUnchanged(before, project, log);
        assertTrue(log.contains("3 file(s) that go there are not written"), log);

        log = run(project, 0, "core", "app", "web");
        assertFalse(new File(project, "core/" + CONTROLLER).exists(), log);
        assertTrue(read(new File(project, "web/" + CONTROLLER)).contains("written by hand"), log);
        assertTrue(snapshot(project).containsKey("base:web/" + CONTROLLER), log);
    }

    @Test
    public void theTablesOfEntitiesThatGoThereWaitToo() throws Exception {
        File project = project("jpa", "    ddl: false\n", "");
        put(project, "app/" + BLUEPRINT + "shop/model/model.yml", ALONE);
        namespace(project, "    dto:", "    entity: core://io.acme.shop.entity\n    dto:");
        run(project, 0, "core", "app");
        Map<String, String> whole = snapshot(project);
        assertTrue(
                state(project).contains("\"name\" : \"member\""), whole.keySet().toString());

        // Their classes are not read, and core has no table of its own in the project's DDL.
        String log = run(project, 0, "app");
        assertUnchanged(whole, project, log);
        assertTrue(log.contains("the DDL (db/)"), log);

        System.setProperty(DdlConfig.ERD, "true");
        log = run(project, 0, "app");
        assertTrue(log.contains("erd: drawn without the tables of core (base)"), log);
    }

    @Test
    public void aModuleWithoutABlueprintIsKnownByWhatWasWrittenIntoIt() throws Exception {
        File project = project("jpa", "", "");
        namespace(project, "control: ", "control: web://");
        // Never told of web: the code is app's, as before.
        String log = run(project, 0, "core", "app");
        assertTrue(new File(project, "app/" + CONTROLLER).isFile(), log);
        assertFalse(log.contains("left alone"), log);

        run(project, 0, "core", "app", "web");
        assertTrue(new File(project, "web/" + CONTROLLER).isFile());
        Map<String, String> whole = snapshot(project);
        log = run(project, 0, "core", "app");
        assertUnchanged(whole, project, log);
        assertTrue(log.contains("left alone: 3 generated file(s) - web is not among this run's modules; build"), log);
        assertFalse(log.contains("delete its blueprint"), log);
        Files.delete(new File(project, "web/" + CONTROLLER).toPath());
        assertEquals(1, count(run(project, 0, "core", "app"), "1 file(s) that go there are not written"));
    }
}
