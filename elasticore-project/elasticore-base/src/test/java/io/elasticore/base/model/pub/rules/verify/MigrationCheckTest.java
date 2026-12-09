package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.extract.FileBasedSourceFileAccessFactory;
import io.elasticore.base.extract.ModelExtractor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * elcoreMigrationCheck on a project the 2.x generator wrote, with code of the
 * developer's in it: the first 3.0 build is run with nothing written, and the
 * report says what it would do - the repository 2.x wrote for an entity with
 * neither @expose nor @service, which the 3.0 code does not write, and the
 * class of the developer's that calls helper.getCode() for it. Each test runs
 * the whole scenario itself.
 */
public class MigrationCheckTest {

    private static final String PKG = "com/acme/shop";

    private File project;

    /** A project the 2.x generator wrote, the developer's code in it, and the check's output. */
    private String check() throws Exception {
        twoXProject();
        return run(true);
    }

    /** A project the 2.x generator wrote, with the developer's code in it. */
    private void twoXProject() throws Exception {
        twoXProject("");
    }

    /** The same, PurchaseOrder with these field lines more. */
    private void twoXProject(String orderFields) throws Exception {
        project = Files.createTempDirectory("elcore-migration-check").toFile();
        File dir = new File(project, "src/main/resources/blueprint/shop");
        assertTrue(new File(dir, "model").mkdirs());
        write(
                "src/main/resources/blueprint/shop/env.yml",
                String.join(
                        "\n",
                        "elasticore:",
                        "  enable: true",
                        "  config:",
                        "    domainName: shop",
                        "    framework: springboot",
                        "    mode: jpa",
                        "    j2ee: jakarta",
                        "  namespace:",
                        "    entity: com.acme.shop.entity",
                        "    enumeration: com.acme.shop.entity",
                        "    dto: com.acme.shop.dto",
                        "    repository: com.acme.shop.repository",
                        "    service: com.acme.shop.service",
                        "    control: com.acme.shop.control",
                        ""));
        write(
                "src/main/resources/blueprint/shop/model/model.yml",
                String.join(
                        "\n",
                        "entity:",
                        "  PurchaseOrder:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      orderId: long @id @sequence",
                        "      note: string(100)" + orderFields,
                        "  Code:",
                        "    meta: entity",
                        "    fields:",
                        "      codeId: string(10) @id",
                        "      label: string(50)",
                        ""));

        // The 2.x generator writes the project, as it did before 3.0.
        String basePath = System.getProperty("elasticore.base.path");
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        Object[] context = saveContext();
        try {
            new ModelExtractor(new File(project, "src/main/resources/blueprint").getAbsolutePath())
                    .extract(
                            new FileBasedSourceFileAccessFactory(new File(project, "src/main/java").getAbsolutePath()));
        } finally {
            restoreContext(context);
            if (basePath == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", basePath);
        }
        assertTrue(
                new File(project, "src/main/java/" + PKG + "/repository/CodeRepository.java").isFile(),
                "2.x writes a repository for every entity with a key");
        // Stamped as the 2.2 generator stamps (the hash does not read the version): a project 2.x generated.
        restamp(new File(project, "src/main/java"));

        // A class of the developer's that reads codes through the helper,
        write(
                "src/main/java/" + PKG + "/CodeReader.java",
                String.join(
                        "\n",
                        "package com.acme.shop;",
                        "",
                        "import com.acme.shop.repository.ShopRepositoryHelper;",
                        "",
                        "public class CodeReader {",
                        "    private final ShopRepositoryHelper helper;",
                        "    public CodeReader(ShopRepositoryHelper helper) { this.helper = helper; }",
                        "    public long count() { return helper.getCode().count(); }",
                        "}",
                        ""));
        // one that calls a getCode() of something else - no use of the repository,
        write(
                "src/main/java/" + PKG + "/Labels.java",
                String.join(
                        "\n",
                        "package com.acme.shop;",
                        "",
                        "public class Labels {",
                        "    public String of(com.acme.shop.entity.Code c) { return c.getCodeId() + c.getCode(); }",
                        "}",
                        ""));
        // and two generated files the developer wrote more into.
        appendMethod("src/main/java/" + PKG + "/service/PurchaseOrderCoreService.java");
        appendMethod("src/main/java/" + PKG + "/dto/PurchaseOrderDTO.java");
        // A repository whose code of the developer's is in a preserved block: it relies on 2.x's java.util.*.
        File repo = new File(project, "src/main/java/" + PKG + "/repository/PurchaseOrderRepository.java");
        String text = new String(Files.readAllBytes(repo.toPath()), StandardCharsets.UTF_8);
        int end = text.lastIndexOf('}');
        Files.write(
                repo.toPath(),
                (text.substring(0, end)
                                + "    // !---------- by hand\n"
                                + "    default Optional<PurchaseOrder> firstOf(List<PurchaseOrder> all) {\n"
                                + "        return all.stream().findFirst();\n"
                                + "    }\n"
                                + "    // ------------!\n}\n")
                        .getBytes(StandardCharsets.UTF_8));
    }

    private static void restamp(File dir) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                restamp(f);
            } else if (f.getName().endsWith(".java")) {
                String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                int eol = text.indexOf('\n');
                if (text.startsWith("//ecd:") && eol > 0) {
                    String stamp = text.substring(0, eol).replace("_V" + io.elasticore.base.Version.MAJOR, "_V2.2");
                    Files.write(f.toPath(), (stamp + text.substring(eol)).getBytes(StandardCharsets.UTF_8));
                }
            }
        }
    }

    private void appendMethod(String path) throws IOException {
        File f = new File(project, path);
        String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        int end = text.lastIndexOf('}');
        Files.write(
                f.toPath(),
                (text.substring(0, end)
                                + "    /** Written by hand. */\n    public String ping() {\n        return \"pong\";\n    }\n}\n")
                        .getBytes(StandardCharsets.UTF_8));
    }

    private void write(String path, String text) throws IOException {
        File f = new File(project, path);
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    /** The migration check (true) or the 3.0 build itself (false), and what it printed. */
    private String run(boolean checking) throws Exception {
        return run(checking, 0);
    }

    /** The same, ending with the status given; the check writes why it failed where the plugin tells it to. */
    private String run(boolean checking, int expected) throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts",
            RulesGenRunner.PROP_MIGRATION_CHECK,
            RulesGenRunner.PROP_FAILURE_FILE
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        int status;
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            if (checking) {
                // The build still keeps 2.x's code: the check runs the 3.0 build all the same.
                System.setProperty("elasticore.rules.v2", "true");
                System.setProperty(RulesGenRunner.PROP_MIGRATION_CHECK, "true");
                System.setProperty(
                        RulesGenRunner.PROP_FAILURE_FILE, failureFile().getAbsolutePath());
            } else {
                System.setProperty("elasticore.rules.v3", "true");
            }
            System.setOut(new PrintStream(
                    captured, true, java.nio.charset.Charset.defaultCharset().name()));
            status = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
        String printed = new String(captured.toByteArray(), java.nio.charset.Charset.defaultCharset());
        assertEquals(expected, status, printed);
        return printed;
    }

    private File failureFile() {
        return new File(project, "build/elasticore/migration-check.failure");
    }

    private String report() throws IOException {
        return new String(
                Files.readAllBytes(new File(project, "build/elasticore/migration-check.md").toPath()),
                StandardCharsets.UTF_8);
    }

    @AfterEach
    public void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        delete(project);
    }

    @Test
    public void itWritesNothingButTheReport() throws Exception {
        Map<String, byte[]> before = null;
        String output;
        // The snapshot is of the project as the check finds it: taken right before it runs.
        project = null;
        String first = check();
        assertTrue(first.contains("[elcore3] migration check (nothing was written):"), first);
        before = snapshot(project);
        output = run(true);
        Map<String, byte[]> after = snapshot(project);
        after.keySet().removeIf(k -> k.startsWith("build/elasticore/"));
        before.keySet().removeIf(k -> k.startsWith("build/elasticore/"));
        assertEquals(before.keySet(), after.keySet(), "files added or removed: " + output);
        for (Map.Entry<String, byte[]> en : before.entrySet()) {
            assertTrue(java.util.Arrays.equals(en.getValue(), after.get(en.getKey())), en.getKey() + " was changed");
        }
        assertFalse(new File(project, ".elasticore").exists(), "no cache: the project has not moved");
        assertTrue(output.contains("[elcore3] upgrade   : the code 2.x generates"), "read as the bases: " + output);
    }

    @Test
    public void theReportNamesTheRepositoryYourCodeStillCallsAndNothingElse() throws Exception {
        String output = check();
        String report = report();
        // The build rewrites the helper without getCode() and no longer writes CodeRepository, which the 2.2
        // stamp keeps on disk; CodeReader, which calls helper.getCode(), would not compile.
        assertTrue(
                report.contains("`src/main/java/com/acme/shop/repository/CodeRepository.java` (left as it is, no"
                        + " longer written) - used by `src/main/java/com/acme/shop/CodeReader.java`\n"),
                report + "\n---\n" + output);
        assertFalse(report.contains("Labels.java"), "a getCode() not on a helper is no use: " + report);
        assertTrue(report.contains("`@repository`"), report);
        assertTrue(report.contains("- removed or no longer written, and used by your code: 1"), report);
        assertFalse(
                output.contains("ShopRepositoryHelper.java still uses it"),
                "the helper the build rewrites is read as it would be written: " + output);
        assertTrue(output.contains("removed or no longer written and used by your code: 1"), output);
        // The two edited files merge; the imports only the generated code used go with it, not listed.
        assertTrue(report.contains("- MERGED: 2"), report);
        assertFalse(report.contains("- `src/main/java/com/acme/shop/dto/PurchaseOrderDTO.java`: `import"), report);
        // The repository's preserved block keeps its lines, not the java.util.* they relied on.
        assertTrue(report.contains("- files that would lose an import your code may need: 1"), report);
        assertTrue(
                report.contains("- `src/main/java/com/acme/shop/repository/PurchaseOrderRepository.java`: ")
                        && report.contains("`import java.util.*`"),
                report);
    }

    /**
     * A model the 3.0 build refuses (issue 481): the report says so at its top in the console's words, the sections
     * the run did not reach say they were not checked, the console says it again at the end, and the build that ran
     * the check is told the reason and the report.
     */
    @Test
    public void aModelTheCheckRefusesIsSaidAtTheTopOfTheReport() throws Exception {
        twoXProject();
        // The model as the check finds it: an enum code longer than its field, which the 3.0 build refuses.
        write(
                "src/main/resources/blueprint/shop/model/model.yml",
                String.join(
                        "\n",
                        "enumeration:",
                        "  Channel:",
                        "    meta: enum @json(code) @db(code)",
                        "    fields:",
                        "      code: string(3) @length(3)",
                        "      description: string(100)",
                        "    enum:",
                        "      WEB: WEB,web shop",
                        "      STORE: STORE,store",
                        "entity:",
                        "  PurchaseOrder:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      orderId: long @id @sequence",
                        "      note: string(100)",
                        "      channel: Channel",
                        "  Code:",
                        "    meta: entity",
                        "    fields:",
                        "      codeId: string(10) @id",
                        "      label: string(50)",
                        ""));
        String output = run(true, 1);
        String report = report();
        String refused = "[shop] enum Channel.STORE: field 'code' value 'STORE' (length 5) exceeds max length 3."
                + " Make field 'code' at least 5 characters long or shorten the value.";
        int top = report.indexOf("## The check did not finish\n\nThe model check failed (1) - the 3.0 build stops on"
                + " this model too. Fix these and run the check again:\n\n- " + refused + "\n");
        assertTrue(top > 0 && top < report.indexOf("## Summary\n"), report);
        assertFalse(report.contains("The generation failed or the model check did not pass"), report);
        assertTrue(
                report.contains("- removed (the 3.0 code does not produce it): not checked - the run stopped\n"),
                report);
        for (String title : new String[] {
            "## Generated files the 3.0 build removes or no longer writes, that your code uses",
            "## Files an older generator stamped that the 3.0 code does not write",
            "## Removed - the 3.0 code does not produce them"
        }) {
            assertTrue(report.contains(title + "\n\nNot checked - the run stopped.\n"), title + "\n" + report);
        }
        // What the generation reached is still listed.
        assertTrue(report.contains("## Imports the build would take out of your files\n\n"), report);
        // The console says it again at the end, as elcore3 does - after the report's path.
        int end = output.lastIndexOf("[elcore3] the model check failed (1) - fix these and run the check again:");
        assertTrue(end > output.indexOf("[elcore3] the report: "), output);
        assertTrue(output.indexOf(refused, end) > end, output);
        assertTrue(output.contains("removed, and used by your code: not checked - the run stopped"), output);
        // And the build that ran it gets the reason and the report.
        java.util.List<String> said = Files.readAllLines(failureFile().toPath(), StandardCharsets.UTF_8);
        assertEquals(refused, said.get(0));
        assertEquals(new File(project, "build/elasticore/migration-check.md").getPath(), said.get(1));
    }

    /**
     * An advice of the developer's with no @Order, over every controller (issue 486): the ShopApiErrors the first 3.0
     * build writes answers before it for the controllers of its package - said, with the two ways out.
     */
    @Test
    public void anAdviceOfYoursThatTheNewApiErrorsAnswersBeforeIsSaid() throws Exception {
        twoXProject();
        write(
                "src/main/java/com/acme/web/HouseErrors.java",
                String.join(
                        "\n",
                        "package com.acme.web;",
                        "",
                        "import org.springframework.web.bind.annotation.ExceptionHandler;",
                        "import org.springframework.web.bind.annotation.RestControllerAdvice;",
                        "",
                        "@RestControllerAdvice",
                        "public class HouseErrors {",
                        "    @ExceptionHandler(Exception.class)",
                        "    public String other(Exception e) { return \"INTERNAL\"; }",
                        "}",
                        ""));
        String output = run(true);
        String report = report();
        String said = "[elcore3] src/main/java/com/acme/web/HouseErrors.java: an advice of yours with no @Order (or the"
                + " lowest) that covers com.acme.shop.control. This build adds ShopApiErrors there"
                + " (src/main/java/com/acme/shop/control/ShopApiErrors.java) at @Order(Ordered.LOWEST_PRECEDENCE - 1)";
        assertTrue(report.contains("## Also\n") && report.contains("- " + said), report);
        assertTrue(
                report.contains("give HouseErrors @Order(Ordered.LOWEST_PRECEDENCE - 2), or switch the generated"
                        + " file off with suppress: [spring-api-errors]"),
                report);
        assertTrue(output.contains(said), output);
        // Once the build has written it, a check has nothing new to say of it.
        run(false);
        run(true);
        assertFalse(report().contains("HouseErrors.java: an advice of yours"), report());
    }

    /**
     * Code of the developer's that sets a @readonly field on the DTO it saves (issue 487): 2.x stored the value, the
     * 3.0 mapper does not copy it to the entity. Said with the line; the generated files are not.
     */
    @Test
    public void aReadonlyValueYourCodeSetsOnADtoIsSaid() throws Exception {
        twoXProject("\n      channelCd: string(4) @readonly -- numbered by the service");
        write(
                "src/main/java/com/acme/shop/OrderDesk.java",
                String.join(
                        "\n",
                        "package com.acme.shop;",
                        "",
                        "import com.acme.shop.dto.PurchaseOrderDTO;",
                        "",
                        "public class OrderDesk {",
                        "    public PurchaseOrderDTO open(String note) {",
                        "        PurchaseOrderDTO dto = new PurchaseOrderDTO();",
                        "        dto.setNote(note);",
                        "        /* the service numbers it,",
                        "           as a 2.x service did before save() */",
                        "        dto.setChannelCd(\"0001\");",
                        "        return dto;",
                        "    }",
                        "}",
                        ""));
        String output = run(true);
        String report = report();
        String said = "[elcore3] src/main/java/com/acme/shop/OrderDesk.java: sets channelCd (line 11) on a"
                + " PurchaseOrderDTO - @readonly / @noinput, which the 3.0 code does not copy from a DTO to the entity:"
                + " save and update no longer store what is set there. Check each; a value the server decides goes on"
                + " the entity, in the service's beforeSave(entity, request) (elasticore-migration-guide.md).";
        assertTrue(report.contains("- " + said + "\n"), report);
        assertTrue(output.contains(said), output);
        // Only the developer's code: the mapper and the DTO 2.x generated set it too, as generated code.
        assertEquals(1, report.split("sets channelCd", -1).length - 1, report);
    }

    /** Each file's status as the check printed it equals what the build then prints. */
    @Test
    public void theBuildDoesWhatTheCheckSaid() throws Exception {
        String checked = check();
        String built = run(false);
        Map<String, String> fromCheck = statuses(checked);
        Map<String, String> fromBuild = statuses(built);
        assertEquals(fromBuild, fromCheck, "check:\n" + checked + "\nbuild:\n" + built);
        // The build says what the check said of the preserved block's import.
        assertTrue(built.contains("PurchaseOrderRepository.java: the code in its preserved blocks may need"), built);
        String repo = new String(
                Files.readAllBytes(
                        new File(project, "src/main/java/" + PKG + "/repository/PurchaseOrderRepository.java")
                                .toPath()),
                StandardCharsets.UTF_8);
        assertTrue(repo.contains("firstOf(List<PurchaseOrder> all)") && !repo.contains("import java.util.*"), repo);
        // A file whose 2.x base the 3.0 build reproduces is merged with the developer's method,
        assertEquals("MERGED(your", fromCheck.get("src/main/java/com/acme/shop/dto/PurchaseOrderDTO.java"), checked);
        // and so is the service: nothing is left as the 2.x code.
        assertEquals(
                "MERGED(your",
                fromCheck.get("src/main/java/com/acme/shop/service/PurchaseOrderCoreService.java"),
                checked);
        String left = report().substring(report().indexOf("## Left as the 2.x code"));
        assertTrue(
                left.startsWith("## Left as the 2.x code - edited, and their base cannot be confirmed\n\nNone.\n"),
                left);
        assertTrue(
                new File(project, "src/main/java/" + PKG + "/repository/CodeRepository.java").exists(),
                "the build leaves the 2.2 file, as the check said");
        String helper = new String(
                Files.readAllBytes(
                        new File(project, "src/main/java/" + PKG + "/repository/ShopRepositoryHelper.java").toPath()),
                StandardCharsets.UTF_8);
        assertFalse(helper.contains("CodeRepository"), "and the helper no longer holds it: " + helper);
        String merged = new String(
                Files.readAllBytes(new File(project, "src/main/java/" + PKG + "/dto/PurchaseOrderDTO.java").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(merged.contains("public String ping()"), merged);
    }

    /**
     * A gRPC client 2.x wrote takes and returns the dto: classes; the 3.0 one, the protobuf messages (issue 485).
     * The check names each client whose methods change, the methods and the code of the developer's that calls
     * it - not one the developer kept as their own; the build says the same.
     */
    @Test
    public void aGrpcClientWhoseMethodsChangeIsNamedWithItsCallers() throws Exception {
        String client = grpcProject(true);

        String output = run(true);
        String report = report();
        String note = "- [elcore3] `" + client + "`: the 3.0 gRPC client takes and returns the protobuf messages where"
                + " 2.x's took the dto: classes - `com.example.rpc.dto.PlaceOrderResp"
                + " placeOrder(com.example.rpc.dto.PlaceOrderReq)` -> `PlaceOrderResp placeOrder(PlaceOrderReq)`. Used by"
                + " `src/main/java/com/example/app/OrderCaller.java`. Change the calls, or keep the 2.x file as your own"
                + " (elasticore-migration-guide.md, gRPC client).\n";
        assertTrue(report.contains(note), report + "\n---\n" + output);
        assertFalse(report.contains("trackOrder("), "a DTO marked proto is the message in both: " + report);
        assertFalse(report.contains("StockPortServiceClient.java`: the 3.0"), "kept as yours: " + report);
        assertTrue(output.contains("StockPortServiceClient.java  SKIP(user-owned)"), output);
        // Counted where the other counts are, not only under "Also".
        assertTrue(report.contains("- gRPC clients whose methods change (under \"Also\"): 1\n"), report);
        assertTrue(output.contains(", gRPC clients whose methods change: 1"), output);

        // The build says it too, as it writes the client.
        String built = run(false);
        assertTrue(built.contains("[elcore3] `" + client + "`: the 3.0 gRPC client"), built);
        assertTrue(new String(Files.readAllBytes(new File(project, client).toPath()), StandardCharsets.UTF_8)
                .contains("public PlaceOrderResp placeOrder(PlaceOrderReq request) {"));
    }

    /**
     * The 2.x generator of 3.0 (elcore, output = 'v2') stamps _V3.0, as the 3.0 code does: its client is told by
     * its text, and named as 2.2's is.
     */
    @Test
    public void aGrpcClientThe2xGeneratorOf30WroteIsNamedToo() throws Exception {
        String client = grpcProject(false);
        String text = new String(Files.readAllBytes(new File(project, client).toPath()), StandardCharsets.UTF_8)
                .replace("\r\n", "\n");
        assertTrue(
                text.startsWith("//ecd:")
                        && text.substring(0, text.indexOf('\n')).endsWith("_V3.0"),
                text);

        String output = run(true);
        String report = report();
        assertTrue(
                report.contains("- [elcore3] `" + client + "`: the 3.0 gRPC client takes and returns the protobuf"
                        + " messages where 2.x's took the dto: classes - `com.example.rpc.dto.PlaceOrderResp"
                        + " placeOrder(com.example.rpc.dto.PlaceOrderReq)` -> `PlaceOrderResp placeOrder(PlaceOrderReq)`."
                        + " Used by `src/main/java/com/example/app/OrderCaller.java`."),
                report + "\n---\n" + output);
        assertTrue(output.contains(", gRPC clients whose methods change: 1"), output);
    }

    /**
     * A file the build manages that the developer marked as their own (the generate-once marker) and edited is
     * left as it is, though the 2.x code it was written from is confirmed - as the migration guide tells a
     * project to keep 2.x's gRPC client (issue 485). Without the marker the same file is merged.
     */
    @Test
    public void aFileYouMarkedAsYourOwnIsLeftAsItIs() throws Exception {
        check();
        String path = "src/main/java/" + PKG + "/dto/PurchaseOrderDTO.java";
        File dto = new File(project, path);
        String text = new String(Files.readAllBytes(dto.toPath()), StandardCharsets.UTF_8);
        int eol = text.indexOf('\n');
        Files.write(
                dto.toPath(),
                (text.substring(0, eol + 1)
                                + "// Initially generated by ElastiCORE; no longer managed - do not remove this line.\n"
                                + text.substring(eol + 1))
                        .getBytes(StandardCharsets.UTF_8));

        String output = run(true);
        assertEquals("SKIP(user-owned)", statuses(output).get(path), output);
    }

    /**
     * A project with two gRPC clients that the 2.x generator wrote - stamped as 2.2 stamps (as22), or as this
     * version's does - a class that calls the first with the DTO, and the second kept as the developer's (the
     * generate-once marker): the first client's path.
     */
    private String grpcProject(boolean as22) throws Exception {
        project = Files.createTempDirectory("elcore-migration-grpc").toFile();
        assertTrue(new File(project, "src/main/resources/blueprint/rpc/model").mkdirs());
        write(
                "src/main/resources/blueprint/rpc/env.yml",
                String.join(
                        "\n",
                        "elasticore:",
                        "  enable: true",
                        "  config:",
                        "    domainName: rpc",
                        "    framework: springboot",
                        "    mode: jpa",
                        "    j2ee: jakarta",
                        "  namespace:",
                        "    dto: com.example.rpc.dto",
                        "    proto: com.example.rpc",
                        ""));
        write(
                "src/main/resources/blueprint/rpc/model/order-grpc.yml",
                String.join(
                        "\n",
                        "port:",
                        "  OrderPortService:",
                        "    meta: proto @client(partner.orderPortService)",
                        "    methods:",
                        "      placeOrder:",
                        "        meta: method",
                        "        params:",
                        "          input: PlaceOrderReq",
                        "        return: PlaceOrderResp",
                        "      trackOrder:",
                        "        meta: method",
                        "        params:",
                        "          request: TrackReq",
                        "        return: TrackResp",
                        "  StockPortService:",
                        "    meta: proto @client",
                        "    methods:",
                        "      reserve:",
                        "        meta: method",
                        "        params:",
                        "          input: PlaceOrderReq",
                        "        return: PlaceOrderResp",
                        "",
                        "dto:",
                        "  PlaceOrderReq:",
                        "    fields:",
                        "      orderNo: string",
                        "      quantity: long",
                        "  PlaceOrderResp:",
                        "    fields:",
                        "      accepted: boolean",
                        "  TrackReq:",
                        "    meta: dto @proto",
                        "    fields:",
                        "      orderNo: string",
                        "  TrackResp:",
                        "    meta: dto @proto",
                        "    fields:",
                        "      location: string",
                        ""));
        String basePath = System.getProperty("elasticore.base.path");
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        Object[] context = saveContext();
        try {
            new ModelExtractor(new File(project, "src/main/resources/blueprint").getAbsolutePath())
                    .extract(
                            new FileBasedSourceFileAccessFactory(new File(project, "src/main/java").getAbsolutePath()));
        } finally {
            restoreContext(context);
            if (basePath == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", basePath);
        }
        if (as22) restamp(new File(project, "src/main/java"));
        String client = "src/main/java/com/example/rpc/OrderPortServiceClient.java";
        assertTrue(
                new String(Files.readAllBytes(new File(project, client).toPath()), StandardCharsets.UTF_8)
                        .contains("placeOrder(com.example.rpc.dto.PlaceOrderReq input)"),
                "2.x's client takes the DTO");
        // The developer's code calls it with the DTO; and keeps the other client as their own.
        write(
                "src/main/java/com/example/app/OrderCaller.java",
                String.join(
                        "\n",
                        "package com.example.app;",
                        "",
                        "import com.example.rpc.OrderPortServiceClient;",
                        "import com.example.rpc.dto.PlaceOrderReq;",
                        "",
                        "public class OrderCaller {",
                        "    private final OrderPortServiceClient client;",
                        "    public OrderCaller(OrderPortServiceClient client) { this.client = client; }",
                        "    public Boolean place() { return client.placeOrder(new PlaceOrderReq()).getAccepted(); }",
                        "}",
                        ""));
        File stock = new File(project, "src/main/java/com/example/rpc/StockPortServiceClient.java");
        String stockText = new String(Files.readAllBytes(stock.toPath()), StandardCharsets.UTF_8);
        int eol = stockText.indexOf('\n');
        Files.write(
                stock.toPath(),
                (stockText.substring(0, eol + 1)
                                + "// Initially generated by ElastiCORE; no longer managed - do not remove this line.\n"
                                + stockText.substring(eol + 1))
                        .getBytes(StandardCharsets.UTF_8));
        return client;
    }

    private static Map<String, String> statuses(String printed) {
        java.util.regex.Pattern status =
                java.util.regex.Pattern.compile("(?m)^\\s+(?:\\S+\\s+)?(src/\\S+)\\s{2}(\\S+)");
        Map<String, String> out = new TreeMap<String, String>();
        java.util.regex.Matcher m = status.matcher(printed);
        while (m.find()) out.put(m.group(1), m.group(2));
        return out;
    }

    private static Map<String, byte[]> snapshot(File root) throws IOException {
        final Map<String, byte[]> files = new TreeMap<String, byte[]>();
        final Path base = root.toPath();
        Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                files.put(base.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
                return FileVisitResult.CONTINUE;
            }
        });
        return files;
    }

    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    private static Object[] saveContext() throws Exception {
        Object[] saved = new Object[CONTEXT.length];
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            Object value = f.get(null);
            saved[i] = value instanceof Map ? new java.util.HashMap<Object, Object>((Map<?, ?>) value) : value;
        }
        return saved;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restoreContext(Object[] saved) throws Exception {
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            if (saved[i] instanceof Map) {
                Map map = (Map) f.get(null);
                map.clear();
                map.putAll((Map) saved[i]);
            } else {
                f.set(null, saved[i]);
            }
        }
    }

    private static void delete(File f) throws IOException {
        if (f == null || !f.exists()) return;
        Files.walkFileTree(f.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
