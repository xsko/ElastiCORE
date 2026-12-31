package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.util.BuildDir;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** elcoreValidate: the DSL and the generated files checked for a CI step, nothing written. */
public class ValidateTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  VdItem:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      itemId: long @id @sequence",
            "      name: string(40) @search(like)",
            "");

    private static final List<File> projects = new ArrayList<File>();

    @AfterAll
    static void cleanUp() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        for (File project : projects) delete(project);
    }

    @Test
    public void anUpToDateProjectPassesAndAChangedDslFails() throws Exception {
        File project = project("elcore-validate", MODEL);
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        Map<String, String> before = tree(project);

        assertEquals(0, run(project, true, false, log), log[0]);
        assertTrue(report(project).contains("**Passed.**"), report(project));
        assertEquals(before, tree(project), "the validation wrote nothing");

        // A field added to the DSL and not generated: the entity is stale.
        model(
                project,
                MODEL.replace(
                        "      name: string(40) @search(like)",
                        "      name: string(40) @search(like)\n      note: string(80)"));
        assertEquals(1, run(project, true, false, log), log[0]);
        String report = report(project);
        assertTrue(report.contains("**Failed:**") && report.contains("generated file(s) not up to date"), report);
        assertTrue(report.contains("VdItem.java"), report);
        assertTrue(log[0].contains("[elcore3] validate (nothing was written): FAILED"), log[0]);
        assertTrue(log[0].contains("  stale: src/main/java/io/acme/shop/entity/VdItem.java"), log[0]);
        assertTrue(log[0].contains("=== elcore3:"), "the run's summary: " + log[0]);
        assertTrue(log[0].contains("[elcore3] the report: "), log[0]);
        assertTrue(report.contains("## Not up to date - run ./gradlew elcore3 and commit"), report);
        assertTrue(report.contains("(they fail only with -Pstrict)"), report);
        // The stale files in order, on the console as in the report.
        List<String> stale = new ArrayList<String>();
        for (String line : log[0].replace("\r", "").split("\n", -1)) {
            if (line.startsWith("  stale: ")) stale.add(line);
        }
        List<String> sorted = new ArrayList<String>(stale);
        java.util.Collections.sort(sorted);
        assertTrue(stale.size() > 1 && stale.equals(sorted), stale.toString());
        Map<String, String> after = tree(project);
        after.remove("src/main/resources/blueprint/shop/model/model.yml");
        before.remove("src/main/resources/blueprint/shop/model/model.yml");
        assertEquals(before, after, "a failed validation wrote nothing either");

        // Generated again, it passes; an entity taken out of the DSL leaves files no longer produced.
        assertEquals(0, run(project, false, false, log), log[0]);
        assertEquals(0, run(project, true, false, log), log[0]);
        model(project, MODEL.replace("  VdItem:", "  VdOther:").replace("itemId", "otherId"));
        assertEquals(1, run(project, true, false, log), log[0]);
        assertTrue(report(project).contains("no longer produces"), report(project));
        assertTrue(report(project).contains("## No longer produced by the DSL"), report(project));
        assertTrue(log[0].contains("  no longer produced: "), log[0]);
        assertTrue(log[0].contains("  - "), log[0]);
    }

    /**
     * The Ossie semantic model is a generated file like the others: what its export says of the DSL is a DSL warning,
     * and a file that is not what the DSL exports now, or is not there, is not up to date.
     */
    @Test
    public void theSemanticModelIsCheckedAsTheOtherFilesAre() throws Exception {
        String warning = "[ossie] VdItem: the unique key [pin] is not exported - it holds pin";
        config = "    publisher:\n      rules: [ossie-export]";
        try {
            File project = project("elcore-validate-ossie", MODEL + "      pin: string(10) @writeonly @unique\n");
            String[] log = new String[1];
            assertEquals(0, run(project, false, false, log), log[0]);
            assertTrue(log[0].contains("model.yml:7: " + warning) || log[0].contains(": " + warning), log[0]);
            File exported = new File(project, "src/main/resources/blueprint/semantic_model.yml");
            byte[] written = Files.readAllBytes(exported.toPath());
            Map<String, String> before = tree(project);

            assertEquals(0, run(project, true, false, log), log[0]);
            assertTrue(report(project).contains(warning), report(project));
            // Left out because the model says so: nothing to correct, so -Pstrict passes (issue 616).
            assertEquals(0, run(project, true, true, log), log[0]);
            assertTrue(report(project).contains("## Notes of the run"), report(project));
            JsonNode json = new ObjectMapper().readTree(new File(project, "build/elasticore/validate.json"));
            String said = null;
            for (JsonNode f : json.get("findings")) {
                assertFalse(f.get("kind").asText().equals("dslWarning"), f.toString());
                if (f.get("kind").asText().equals("note")) said = f.toString();
            }
            assertTrue(said != null && said.contains("the unique key [pin]") && said.contains("model.yml"), "" + said);
            assertEquals(before, tree(project), "the validation wrote nothing");

            // Edited, or left behind by a DSL that changed since.
            Files.write(exported.toPath(), "version: old\n".getBytes(StandardCharsets.UTF_8));
            assertEquals(1, run(project, true, false, log), log[0]);
            assertTrue(log[0].contains("  stale: src/main/resources/blueprint/semantic_model.yml"), log[0]);
            assertEquals("version: old\n", new String(Files.readAllBytes(exported.toPath()), StandardCharsets.UTF_8));
            Files.delete(exported.toPath());
            assertEquals(1, run(project, true, false, log), log[0]);
            assertTrue(log[0].contains("  stale: src/main/resources/blueprint/semantic_model.yml"), log[0]);

            // Of a model the run refuses only a part is read: its document says nothing of the file.
            Files.write(exported.toPath(), written);
            Files.write(
                    new File(project, "src/main/resources/blueprint/shop/model/more.yml").toPath(),
                    "entity:\n  - VdMore\n".getBytes(StandardCharsets.UTF_8));
            assertEquals(1, run(project, true, false, log), log[0]);
            assertFalse(log[0].contains("  stale: src/main/resources/blueprint/semantic_model.yml"), log[0]);
        } finally {
            config = "";
        }
    }

    /**
     * The key DTO is the entity's: written once and from it, however many DTOs are made from the entity and whatever
     * they say of their own. Written for each, it was the last one's, and a validation after the build failed on it.
     */
    @Test
    public void aBuildWithSeveralDtosOfOneEntityIsUpToDate() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Badge:",
                "    meta: entity @root @dto @expose(20) @jsonview",
                "    fields:",
                "      badgeId: long @id @sequence @view(read)",
                "      name: string(20)",
                "  Seal:",
                "    meta: entity @root",
                "    fields:",
                "      sealId: long @id @sequence -- the seal's number",
                "dto:",
                "  BadgeBareDTO:",
                "    meta: dto @template(Badge)",
                "    fields:",
                "      badgeId: --",
                "  BadgeRowDTO:",
                "    meta: dto @template(shop:Badge) @searchResult(Badge)",
                "  BadgeOpenDTO:",
                "    meta: dto @template(Badge[badgeId]) @jsonview(false) @implements(java.lang.Cloneable)",
                "    fields:",
                "      badgeId: long -- a number of its own",
                "  SealDTO:",
                "    meta: dto @template(Seal)",
                "  SealOpenDTO:",
                "    meta: dto @template(Seal) @jsonview @implements(java.lang.Cloneable)",
                "");
        for (String[] of : new String[][] {
            {"layered", "java", "jpa"},
            {"ddd", "java", "jpa"},
            {"hexagonal", "kotlin", "jpa"},
            {"layered", "kotlin", "jpa"},
            {"layered", "java", "mybatis"},
            {"hexagonal", "java", "mongo"},
            {"layered", "typescript", "jpa"}
        }) {
            boolean client = "typescript".equals(of[1]);
            config = "    mode: " + of[2];
            extra.put("elasticore.architecture", of[0]);
            extra.put("elasticore.language", client ? "java" : of[1]);
            if (client) extra.put("elasticore.rules.ts", "true");
            try {
                String at = String.join(" ", of) + ": ";
                File project = project("elcore-validate-key", model);
                String[] log = new String[1];
                assertEquals(0, run(project, false, false, log), at + log[0]);
                List<String> written = new ArrayList<String>();
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^ +\\w+ +(src/\\S+) ")
                        .matcher(log[0]);
                while (m.find()) {
                    assertFalse(written.contains(m.group(1)), at + m.group(1) + " is written twice");
                    written.add(m.group(1));
                }
                String end = client ? ".ts" : "kotlin".equals(of[1]) ? ".kt" : ".java";
                for (String name : new String[] {"BadgeKeyDTO", "SealKeyDTO"}) {
                    String key = new String(
                            Files.readAllBytes(find(project, name + end).toPath()), StandardCharsets.UTF_8);
                    assertFalse(key.contains("Cloneable") || key.contains("of its own"), at + key);
                    if (!client) assertEquals(name.startsWith("Badge"), key.contains("JsonView"), at + key);
                }
                Map<String, String> before = tree(project);
                assertEquals(0, run(project, true, false, log), at + log[0]);
                assertEquals(before, tree(project), "the validation wrote nothing");
            } finally {
                config = "";
                extra.clear();
            }
        }
    }

    /** Maven's is target: nothing of a run is left outside the directory a clean build empties. */
    @Test
    public void theReportsAreInTheBuildDirectoryTheBuildNames() throws Exception {
        File project = project("elcore-validate-target", MODEL);
        String[] log = new String[1];
        System.setProperty(BuildDir.PROPERTY, "target");
        try {
            assertEquals(0, run(project, false, false, log), log[0]);
            assertTrue(new File(project, "target/elasticore/server.mode").isFile(), log[0]);
            model(project, MODEL.replace("string(40)", "string(50)"));
            assertEquals(1, run(project, true, false, log), log[0]);
            assertTrue(new File(project, "target/elasticore/validate.md").isFile(), log[0]);
            assertTrue(new File(project, "target/elasticore/validate.json").isFile(), log[0]);
            assertFalse(new File(project, "build").exists(), log[0]);
        } finally {
            System.clearProperty(BuildDir.PROPERTY);
        }
        assertEquals("build/elasticore/validate.md", BuildDir.file("validate.md"));
    }

    @Test
    public void aFileTheBuildTakesForYoursIsListedAsNotChecked() throws Exception {
        File project = project("elcore-validate-cache", MODEL);
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        // The cache not committed: a generated source changed since is the developer's to the build.
        delete(new File(project, ".elasticore"));
        model(
                project,
                MODEL.replace(
                        "      name: string(40) @search(like)",
                        "      name: string(40) @search(like)\n      note: string(80)"));
        assertEquals(0, run(project, true, false, log), log[0]);
        assertTrue(report(project).contains("## Not checked - no ElastiCORE header"), report(project));
        JsonNode json = json(project);
        List<JsonNode> unchecked = findings(json, "notChecked");
        assertTrue(!unchecked.isEmpty(), json.toString());
        assertEquals(json.get("counts").get("notChecked").asInt(), unchecked.size(), json.toString());
        for (JsonNode f : unchecked) {
            assertFalse(f.get("fails").asBoolean() || f.get("strictFails").asBoolean(), json.toString());
        }
        assertTrue(report(project).contains("VdItem.java"), report(project));
    }

    @Test
    public void theDdlIsReadOffTheSourcesTheRunWouldLeave() throws Exception {
        File project = project("elcore-validate-ddl", MODEL);
        String[] log = new String[1];
        ddl = true;
        try {
            // No source on disk yet: the tables are read off what the run would write - laid out and taken away.
            List<String> overlays = overlays();
            assertEquals(0, run(project, true, false, log), log[0]);
            assertNoOverlayLeft(overlays);
            assertTrue(report(project).contains("**Passed.**"), report(project));
            assertTrue(find(project, "schema-postgresql.sql") == null, "nothing written");

            assertEquals(0, run(project, false, false, log), log[0]);
            assertTrue(find(project, "schema-postgresql.sql") != null, log[0]);
            assertEquals(0, run(project, true, false, log), log[0]);
            assertTrue(report(project).contains("**Passed.**"), report(project));

            model(
                    project,
                    MODEL.replace(
                            "      name: string(40) @search(like)",
                            "      name: string(40) @search(like)\n      note: string(80)"));
            assertEquals(1, run(project, true, false, log), log[0]);
            assertTrue(report(project).contains("schema-postgresql.sql"), report(project));
        } finally {
            ddl = false;
        }
    }

    private static boolean ddl;

    /** The temporary directories a validation lays its sources out in, as there now. */
    private static List<String> overlays() {
        List<String> out = new ArrayList<String>();
        String[] names = new File(System.getProperty("java.io.tmpdir")).list();
        if (names != null) {
            for (String n : names) if (n.matches("elcore-validate\\d+")) out.add(n);
        }
        java.util.Collections.sort(out);
        return out;
    }

    /**
     * The run took its overlay away: no directory beyond those there before stays. The temporary directory is
     * shared - on CI another test JVM (maxParallelForks) lays out and takes away overlays of its own meanwhile -
     * so one that appeared is given a few seconds to go; the run's own, left behind, never goes. Only a directory
     * seen at every look counts, as the other JVM's may follow one another.
     */
    private static void assertNoOverlayLeft(List<String> before) throws InterruptedException {
        List<String> left = overlays();
        left.removeAll(before);
        for (int i = 0; i < 100 && !left.isEmpty(); i++) {
            Thread.sleep(100);
            left.retainAll(overlays());
        }
        assertEquals(new ArrayList<String>(), left, "the sources laid out for the DDL are gone");
    }

    @Test
    public void anEditOfTheDevelopersPassesAndIsListed() throws Exception {
        File project = project("elcore-validate-edit", MODEL);
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        File service = find(project, "VdItemService.java");
        String text = new String(Files.readAllBytes(service.toPath()), StandardCharsets.UTF_8);
        int end = text.lastIndexOf('}');
        Files.write(
                service.toPath(),
                (text.substring(0, end) + "    public int answer() { return 42; }\n}\n")
                        .getBytes(StandardCharsets.UTF_8));
        assertEquals(0, run(project, true, false, log), log[0]);
        assertTrue(report(project).contains("Edited by you"), report(project));
        JsonNode json = json(project);
        assertEquals("PASSED", json.get("result").asText(), json.toString());
        List<JsonNode> edited = findings(json, "edited");
        assertEquals(1, edited.size(), json.toString());
        assertTrue(edited.get(0).get("file").asText().endsWith("VdItemService.java"), json.toString());
        assertFalse(edited.get(0).get("fails").asBoolean(), json.toString());
        assertEquals(1, json.get("counts").get("edited").asInt(), json.toString());
        assertTrue(report(project).contains("VdItemService.java"), report(project));
    }

    @Test
    public void aModelThatDoesNotPassFails() throws Exception {
        File project = project("elcore-validate-bad", MODEL.replace("@search(like)", "@count(VdItem.itemId)"));
        String[] log = new String[1];
        File failure = new File(project, "build/elasticore/validate.failure");
        extra.put(RulesGenRunner.PROP_FAILURE_FILE, failure.getAbsolutePath());
        try {
            assertEquals(1, run(project, true, false, log), log[0]);
        } finally {
            extra.remove(RulesGenRunner.PROP_FAILURE_FILE);
        }
        assertTrue(report(project).contains("## Model check failures"), report(project));
        JsonNode json = json(project);
        assertEquals("FAILED", json.get("result").asText(), json.toString());
        List<JsonNode> failures = findings(json, "modelCheckFailure");
        assertTrue(!failures.isEmpty(), json.toString());
        assertEquals(json.get("counts").get("modelCheckFailures").asInt(), failures.size(), json.toString());
        for (JsonNode f : failures) {
            assertTrue(f.get("fails").asBoolean() && f.get("strictFails").asBoolean(), json.toString());
            assertFalse(f.get("message").asText().contains("\n"), json.toString());
        }
        assertFalse(find(project, "VdItem.java") != null, "nothing generated");
        // The build that ran it is told the first failure in its words, and the report (issue 481).
        List<String> said = Files.readAllLines(failure.toPath(), StandardCharsets.UTF_8);
        String first = report(project).split("## Model check failures\n\n- ")[1].split("\n")[0];
        assertEquals(first, said.get(0));
        assertEquals(new File(project, "build/elasticore/validate.md").getPath(), said.get(1));
    }

    @Test
    public void aWarningFailsOnlyWhenStrict() throws Exception {
        File project = project("elcore-validate-warn", MODEL.replace("@search(like)", "@search(ilike)"));
        String[] log = new String[1];
        File failure = new File(project, "build/elasticore/validate.failure");
        extra.put(RulesGenRunner.PROP_FAILURE_FILE, failure.getAbsolutePath());
        try {
            assertEquals(0, run(project, false, false, log), log[0]);
            assertEquals(0, run(project, true, false, log), log[0]);
            assertFalse(failure.exists(), "a validation that passes says no reason");
            assertTrue(report(project).contains("DSL warnings: 1"), report(project));
            assertEquals(1, run(project, true, true, log), log[0]);
            // No model check failure: the reasons, as the report's first line says them (issue 481).
            assertEquals(
                    "1 DSL warning(s) (-Pstrict)",
                    Files.readAllLines(failure.toPath(), StandardCharsets.UTF_8).get(0));
        } finally {
            extra.remove(RulesGenRunner.PROP_FAILURE_FILE);
        }
        assertTrue(report(project).contains("DSL warning(s) (-Pstrict)"), report(project));
        assertTrue(report(project).contains("(fail with -Pstrict)"), report(project));
    }

    @Test
    public void aProjectThatKeepsNoGeneratedFileIsCheckedForItsDsl() throws Exception {
        File project = project("elcore-validate-none", MODEL);
        String[] log = new String[1];
        assertEquals(0, run(project, true, false, log), log[0]);
        assertTrue(report(project).contains("keeps no generated source in its tree"), report(project));
        assertTrue(find(project, "VdItem.java") == null, "nothing written");
        JsonNode json = json(project);
        assertTrue(json.get("counts").get("notCounted").asInt() > 0, json.toString());
        assertEquals(0, json.get("counts").get("stale").asInt(), json.toString());
    }

    @Test
    public void aCleanProjectWritesAPassedJsonReport() throws Exception {
        File project = project("elcore-validate-json", MODEL);
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        Map<String, String> before = tree(project);
        assertEquals(0, run(project, true, false, log), log[0]);
        assertEquals(before, tree(project), "the validation wrote nothing but its reports");

        JsonNode json = json(project);
        assertEquals(1, json.get("version").asInt(), json.toString());
        assertEquals("PASSED", json.get("result").asText(), json.toString());
        assertFalse(json.get("strict").asBoolean(), json.toString());
        assertFalse(json.get("generationFailed").asBoolean(), json.toString());
        assertEquals(0, json.get("reasons").size(), json.toString());
        assertEquals(0, json.get("findings").size(), json.toString());
        JsonNode counts = json.get("counts");
        assertTrue(counts.get("upToDate").asInt() > 0, json.toString());
        for (String k : new String[] {
            "modelCheckFailures",
            "stale",
            "noLongerProduced",
            "migrations",
            "conflicts",
            "dslWarnings",
            "edited",
            "notChecked",
            "removedDsl",
            "deprecatedDsl",
            "notes",
            "notCounted"
        }) {
            assertEquals(0, counts.get(k).asInt(), k + " in " + json);
        }
        // validate.md is as it was: the JSON is written beside it, not instead of it.
        assertEquals(
                "# elcoreValidate\n\n**Passed.** Nothing was written but this report.\n\nUp to date: "
                        + counts.get("upToDate").asInt()
                        + " file(s). DSL warnings: 0 (they fail only with -Pstrict).\n",
                report(project));
    }

    @Test
    public void aDslWarningIsAFindingThatFailsOnlyWhenStrict() throws Exception {
        File project = project(
                "elcore-validate-json-warn",
                MODEL.replace("@search(like)", "@search(ilike)")
                        .replace(
                                "      name: string(40)",
                                "      code: string(10) @length(min=2\n      name: string(40)"));
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        assertEquals(0, run(project, true, false, log), log[0]);
        JsonNode json = json(project);
        assertEquals("PASSED", json.get("result").asText(), json.toString());
        assertEquals(2, json.get("counts").get("dslWarnings").asInt(), json.toString());
        List<JsonNode> warnings = findings(json, "dslWarning");
        assertEquals(2, warnings.size(), json.toString());
        boolean bracket = false;
        for (JsonNode w : warnings) {
            String message = w.get("message").asText();
            // The place of the warning on its own, and in front of it on the console and in validate.md (issue 527).
            assertEquals(
                    "src/main/resources/blueprint/shop/model/model.yml",
                    w.get("file").asText());
            assertEquals(
                    message.contains("@length( is not closed") ? 6 : 7,
                    w.get("line").asInt(),
                    json.toString());
            assertTrue(message.startsWith("["), "the message is the warning alone: " + message);
            String said = w.get("file").asText() + ":" + w.get("line").asInt() + ": " + message;
            assertTrue(log[0].contains("  " + said) || log[0].contains(said + "\n"), "the console's text: " + said);
            assertTrue(report(project).contains("- " + said + "\n"), report(project));
            assertFalse(w.get("fails").asBoolean(), json.toString());
            assertTrue(w.get("strictFails").asBoolean(), json.toString());
            bracket |= message.contains("@length( is not closed");
        }
        assertTrue(bracket, "the unclosed bracket is a finding: " + json);
        String md = report(project);
        assertTrue(md.contains("## DSL warnings\n\n- src/main/resources/blueprint/shop/model/model.yml:6: ["), md);

        assertEquals(1, run(project, true, true, log), log[0]);
        json = json(project);
        assertEquals("FAILED", json.get("result").asText(), json.toString());
        assertTrue(json.get("strict").asBoolean(), json.toString());
        assertEquals("2 DSL warning(s) (-Pstrict)", json.get("reasons").get(0).asText(), json.toString());
        for (JsonNode w : findings(json, "dslWarning"))
            assertTrue(w.get("fails").asBoolean(), json.toString());
        assertEquals(
                md.replace("**Passed.**", "**Failed:** 2 DSL warning(s) (-Pstrict).")
                        .replace("(they fail only with -Pstrict)", "(fail with -Pstrict)"),
                report(project),
                "validate.md as before");
    }

    /** The merge of two branches that each add an entity of one name in a file of their own. */
    @Test
    public void anEntityInTwoFilesFailsOnlyWhenStrict() throws Exception {
        File project = project("elcore-validate-twice", MODEL);
        File second = new File(project, "src/main/resources/blueprint/shop/model/second.yml");
        Files.write(
                second.toPath(),
                MODEL.replace("name: string(40)", "title: string(40)").getBytes(StandardCharsets.UTF_8));
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        String entity =
                new String(Files.readAllBytes(find(project, "VdItem.java").toPath()), StandardCharsets.UTF_8);
        assertTrue(entity.contains("String title;") && !entity.contains("String name;"), entity);
        assertEquals(0, run(project, true, false, log), log[0]);

        assertEquals(1, run(project, true, true, log), log[0]);
        List<JsonNode> warnings = findings(json(project), "dslWarning");
        assertEquals(1, warnings.size(), warnings.toString());
        assertEquals(
                "src/main/resources/blueprint/shop/model/model.yml",
                warnings.get(0).get("file").asText());
        assertEquals(2, warnings.get(0).get("line").asInt());
        String said = "[shop] entity VdItem is declared twice, here and in"
                + " src/main/resources/blueprint/shop/model/second.yml:2 - the entity is the one in second.yml, without the"
                + " fields of this one; rename one, or write them as one";
        assertEquals(said, warnings.get(0).get("message").asText());
        assertTrue(report(project).contains("model/model.yml:2: " + said), report(project));
    }

    @Test
    public void aStaleFileIsAFindingThatFails() throws Exception {
        File project = project("elcore-validate-json-stale", MODEL);
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        model(
                project,
                MODEL.replace(
                        "      name: string(40) @search(like)",
                        "      name: string(40) @search(like)\n      note: string(80)"));
        assertEquals(1, run(project, true, false, log), log[0]);
        JsonNode json = json(project);
        assertEquals("FAILED", json.get("result").asText(), json.toString());
        List<JsonNode> stale = findings(json, "stale");
        assertEquals(json.get("counts").get("stale").asInt(), stale.size(), json.toString());
        List<String> files = new ArrayList<String>();
        for (JsonNode s : stale) {
            files.add(s.get("file").asText());
            assertTrue(s.get("fails").asBoolean() && s.get("strictFails").asBoolean(), json.toString());
            assertTrue(s.get("message") == null, json.toString());
            // The same list as validate.md's.
            assertTrue(report(project).contains("- `" + s.get("file").asText() + "`\n"), s.toString());
        }
        assertTrue(files.contains("src/main/java/io/acme/shop/entity/VdItem.java"), files.toString());
        assertTrue(json.get("reasons").get(0).asText().endsWith("generated file(s) not up to date"), json.toString());

        // Taken out of the DSL: the files no longer produced, each a finding too.
        assertEquals(0, run(project, false, false, log), log[0]);
        model(project, MODEL.replace("  VdItem:", "  VdOther:").replace("itemId", "otherId"));
        assertEquals(1, run(project, true, false, log), log[0]);
        json = json(project);
        List<JsonNode> removed = findings(json, "noLongerProduced");
        assertTrue(!removed.isEmpty(), json.toString());
        assertEquals(json.get("counts").get("noLongerProduced").asInt(), removed.size(), json.toString());
    }

    @Test
    public void aRunThatStopsLeavesNoEarlierJsonReport() throws Exception {
        File project = project("elcore-validate-json-old", MODEL);
        String[] log = new String[1];
        assertEquals(0, run(project, true, false, log), log[0]);
        File json = new File(project, "build/elasticore/validate.json");
        assertTrue(json.isFile(), log[0]);
        // Both generations asked for: the run stops before it reports.
        extra.put("elasticore.rules.v2", "true");
        try {
            assertEquals(1, run(project, true, false, log), log[0]);
        } finally {
            extra.clear();
        }
        assertFalse(json.exists(), "an earlier report does not stand for this run");
    }

    private static JsonNode json(File project) throws IOException {
        File f = new File(project, "build/elasticore/validate.json");
        assertTrue(f.isFile(), "no JSON report");
        String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        assertFalse(text.contains("\r"), "LF line ends on every system");
        return new ObjectMapper().readTree(text);
    }

    private static List<JsonNode> findings(JsonNode json, String kind) {
        List<JsonNode> out = new ArrayList<JsonNode>();
        for (JsonNode f : json.get("findings")) {
            if (kind.equals(f.get("kind").asText())) out.add(f);
        }
        return out;
    }

    /** Properties of the next runs, beside the ones every run sets. */
    private static final Map<String, String> extra = new TreeMap<String, String>();

    /** A line more under env.yml's config, for the next project made. */
    private static String config = "";

    private static final String OWNED = "// Initially generated by ElastiCORE;";

    @Test
    public void aMigrationTheBuildWouldWriteFailsAndIsNotWritten() throws Exception {
        File project = project("elcore-validate-flyway", MODEL);
        String[] log = new String[1];
        ddl = true;
        extra.put("elasticore.ddl.migration", "flyway");
        try {
            assertEquals(0, run(project, false, false, log), log[0]);
            assertTrue(find(project, "schema-state.json") != null, log[0]);
            assertEquals(0, run(project, true, false, log), log[0]);
            assertTrue(report(project).contains("**Passed.**"), report(project));

            model(
                    project,
                    MODEL.replace(
                            "      name: string(40) @search(like)",
                            "      name: string(40) @search(like)\n      note: string(80)"));
            Map<String, String> before = tree(project);
            assertEquals(1, run(project, true, false, log), log[0]);
            String report = report(project);
            assertTrue(report.contains("1 migration(s) not written yet"), report);
            assertTrue(report.contains("## Migrations the build would write"), report);
            assertTrue(report.contains("schema-state.json"), report);
            JsonNode json = json(project);
            List<JsonNode> migrations = findings(json, "migration");
            assertEquals(json.get("counts").get("migrations").asInt(), migrations.size(), json.toString());
            boolean state = false;
            for (JsonNode m : migrations) {
                assertTrue(m.get("fails").asBoolean(), json.toString());
                String file = m.get("file").asText();
                state |= file.startsWith("src/main/resources/db/migration/postgresql/V") && file.endsWith(".sql");
            }
            assertTrue(state, json.toString());
            assertTrue(
                    log[0].contains("    migration    src/main/resources/db/migration/schema-state.json  WROTE"),
                    log[0]);
            assertTrue(log[0].contains("    migration    src/main/resources/db/migration/postgresql/V"), log[0]);
            assertEquals(before, tree(project), "no migration and no state written");
        } finally {
            ddl = false;
            extra.clear();
        }
    }

    @Test
    public void withoutMergingTheOrmXmlAndTheMessagesAreCheckedAndNotWritten() throws Exception {
        config = "    mapping: xml";
        File project = project("elcore-validate-nomerge", MODEL);
        config = "";
        String[] log = new String[1];
        extra.put("elasticore.merge", "false");
        extra.put("elasticore.springBoot", "4");
        try {
            assertEquals(0, run(project, false, false, log), log[0]);
            File orm = new File(project, "src/main/resources/META-INF/orm.xml");
            assertTrue(orm.isFile(), log[0]);
            File messages = find(new File(project, "src/main/resources"), "shop-messages.properties");
            assertTrue(messages != null, log[0]);
            assertEquals(0, run(project, true, false, log), log[0]);

            model(
                    project,
                    MODEL.replace(
                            "      name: string(40) @search(like)",
                            "      name: string(40) @search(like)\n      note: string(80)"));
            assertTrue(messages.delete());
            Map<String, String> before = tree(project);
            assertEquals(1, run(project, true, false, log), log[0]);
            String report = report(project);
            assertTrue(report.contains("META-INF/orm.xml"), report);
            assertTrue(report.contains("shop-messages.properties"), report);
            assertEquals(before, tree(project), "nothing written");
        } finally {
            extra.clear();
        }
    }

    @Test
    public void committedSkeletonsAloneDoNotMakeTheGeneratedSourcesStale() throws Exception {
        File project = project("elcore-validate-skeletons", MODEL);
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        // A clone of a project that commits its skeletons and ignores the rest: no generated source, no cache.
        delete(new File(project, ".elasticore"));
        int kept = 0;
        for (File f : javaFiles(new File(project, "src/main/java"))) {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            if (text.contains(OWNED)) kept++;
            else Files.delete(f.toPath());
        }
        assertTrue(kept > 0, "a skeleton is kept");
        assertEquals(0, run(project, true, false, log), log[0]);
        assertTrue(report(project).contains("keeps no generated source in its tree"), report(project));
    }

    private static List<File> javaFiles(File dir) {
        List<File> out = new ArrayList<File>();
        File[] files = dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (f.isDirectory()) out.addAll(javaFiles(f));
            else if (f.getName().endsWith(".java")) out.add(f);
        }
        return out;
    }

    private static File project(String name, String model) throws IOException {
        File project = Files.createTempDirectory(name).toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/shop");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: shop",
                                "    framework: springboot",
                                "    j2ee: jakarta",
                                config,
                                "  namespace:",
                                "    base: io.acme.shop",
                                "    entity: io.acme.shop.entity",
                                "    dto: io.acme.shop.dto",
                                "    repository: io.acme.shop.repository",
                                "    service: io.acme.shop.service",
                                "    control: io.acme.shop.controller",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        model(project, model);
        return project;
    }

    private static void model(File project, String model) throws IOException {
        Files.write(
                new File(project, "src/main/resources/blueprint/shop/model/model.yml").toPath(),
                model.getBytes(StandardCharsets.UTF_8));
    }

    private static int run(File project, boolean validate, boolean strict, String[] log) throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts",
            "elasticore.validate",
            "elasticore.validate.strict",
            io.elasticore.base.model.pub.rules.schema.DdlConfig.DATABASES,
            "elasticore.ddl.migration",
            "elasticore.merge",
            "elasticore.springBoot",
            RulesGenRunner.PROP_FAILURE_FILE
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int exit;
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", "java");
            System.setProperty("elasticore.rules.v3", "true");
            if (validate) System.setProperty("elasticore.validate", "true");
            if (strict) System.setProperty("elasticore.validate.strict", "true");
            if (ddl) System.setProperty(io.elasticore.base.model.pub.rules.schema.DdlConfig.DATABASES, "postgresql");
            for (Map.Entry<String, String> en : extra.entrySet()) System.setProperty(en.getKey(), en.getValue());
            exit = CheckedRun.run();
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
            io.elasticore.base.model.pub.rules.ModelCheck.reset();
        }
        log[0] = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log[0]);
        return exit;
    }

    private static String report(File project) throws IOException {
        File f = new File(project, "build/elasticore/validate.md");
        assertTrue(f.isFile(), "no report");
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /** Every file of the project with its text. */
    private static Map<String, String> tree(File project) throws IOException {
        final Map<String, String> out = new TreeMap<String, String>();
        final Path root = project.toPath();
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String path = root.relativize(file).toString().replace('\\', '/');
                // The reports are the files a validation writes.
                if (!path.equals("build/elasticore/validate.md") && !path.equals("build/elasticore/validate.json")) {
                    out.put(path, new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }

    private static File find(File dir, String name) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.isDirectory()) {
                File hit = find(f, name);
                if (hit != null) return hit;
            } else if (f.getName().equals(name)) {
                return f;
            }
        }
        return null;
    }

    private static void delete(File root) throws IOException {
        if (!root.exists()) return;
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
