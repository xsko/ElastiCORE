package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The migration check's report, from what a run printed and what it would have merged. */
public class MigrationPreviewTest {

    @Test
    public void statusesAreReadOffTheLinesTheRunPrints() throws Exception {
        MigrationPreview p = new MigrationPreview();
        ByteArrayOutputStream console = new ByteArrayOutputStream();
        PrintStream out = p.tee(new PrintStream(console, true, "UTF-8"));
        out.println("    service      src/main/java/a/OrderCoreService.java  MERGED(your edits kept)");
        out.println("    control      src/main/java/a/OrderController.java  CONFLICT");
        out.println("    entity       src/main/java/a/Order.java  WROTE");
        out.println("=== elcore3: 1 written / 0 unchanged ===");
        assertTrue(
                new String(console.toByteArray(), StandardCharsets.UTF_8).contains("CONFLICT"),
                "the console still shows it");
        assertEquals(Integer.valueOf(1), p.counts().get("MERGED"));
        assertEquals(Integer.valueOf(1), p.counts().get("CONFLICT"));
        assertEquals(Collections.singletonList("src/main/java/a/OrderController.java"), p.withStatus("CONFLICT"));
    }

    @Test
    public void aMergeThatTakesAnImportOutIsListedWithIt() {
        MigrationPreview p = new MigrationPreview();
        // The generated code had the wildcard; a line the developer wrote names a class only it imported.
        String base = "package a;\nimport a.dto.*;\nimport java.util.List;\nclass FolderController {\n}\n";
        p.merged(
                "src/main/java/a/FolderController.java",
                base,
                "package a;\nimport a.dto.*;\nimport java.util.List;\nclass FolderController {\n"
                        + "    // by hand\n    FolderSearchDTO search;\n}\n",
                "package a;\nimport a.dto.FolderDTO;\nimport java.util.List;\nclass FolderController {\n"
                        + "    FolderSearchDTO search;\n}\n");
        p.merged("src/main/java/a/Kept.java", "import a.B;\n", "import a.B;\n", "import a.B;\n");
        assertEquals(
                Collections.singletonList("import a.dto.*"),
                p.droppedImports().get("src/main/java/a/FolderController.java"));
        assertEquals(1, p.droppedImports().size());
        String report = p.report("/p");
        assertTrue(report.contains("- `src/main/java/a/FolderController.java`: `import a.dto.*`"), report);
        assertTrue(report.contains("- files that would lose an import your code may need: 1"), report);
    }

    @Test
    public void anImportOnlyTheGeneratedCodeUsedIsNoLoss() {
        MigrationPreview p = new MigrationPreview();
        String base = "package a;\nimport java.util.*;\nimport lombok.Data;\nclass Dto {\n}\n";
        String yours = "package a;\nimport java.util.*;\nimport lombok.Data;\nclass Dto {\n"
                + "    /** Written by hand. */\n    public String ping() { return \"OK\"; }\n}\n";
        String merged =
                "package a;\nimport java.util.List;\nclass Dto {\n    public String ping() { return \"OK\"; }\n}\n";
        p.merged("Dto.java", base, yours, merged);
        assertTrue(p.droppedImports().isEmpty(), p.droppedImports().toString());
    }

    @Test
    public void anImportYouAddedOrAClassYouNameIsKeptInView() {
        MigrationPreview p = new MigrationPreview();
        String base = "package a;\nimport lombok.Data;\nimport java.time.LocalDate;\nclass Dto {\n}\n";
        String yours = "package a;\nimport lombok.Data;\nimport java.time.LocalDate;\nimport x.Mine;\nclass Dto {\n"
                + "    LocalDate day() { return null; }\n}\n";
        p.merged("Dto.java", base, yours, "package a;\nclass Dto {\n    LocalDate day() { return null; }\n}\n");
        assertEquals(
                Arrays.asList("import java.time.LocalDate", "import x.Mine"),
                p.droppedImports().get("Dto.java"));
    }

    @Test
    public void aWildcardIsNeededOnlyForAClassNoKeptImportNames() {
        java.util.Set<String> kept = new java.util.HashSet<String>(Arrays.asList("import a.dto.FolderDTO"));
        assertTrue(MigrationPreview.wildcardNeeded("import a.dto.*", "FolderSearchDTO s;\n", kept));
        assertTrue(!MigrationPreview.wildcardNeeded("import a.dto.*", "FolderDTO s; String t; MAX;\n", kept));
        assertTrue(!MigrationPreview.wildcardNeeded("import a.dto.FolderDTO", "Other o;\n", kept));
        assertTrue(!MigrationPreview.namedIn("import a.*", "a"));
        assertTrue(MigrationPreview.namedIn("import a.B", "new B()"));
        assertTrue(!MigrationPreview.namedIn("import a.B", "new BB()"));
        assertEquals("x();\n", MigrationPreview.addedLines("a\n", "a\nimport q;\n// c\n/* d */\n * e\nx();\n"));
    }

    /** A run that stopped says why at the top, and what it did not reach is not checked (issue 481). */
    @Test
    public void aRunThatStoppedSaysWhyAtTheTop() {
        MigrationPreview p = new MigrationPreview();
        assertEquals(null, p.firstReason());
        p.stopped(Collections.<String>emptyList(), 2, Arrays.asList("[elcore3] a.java: cannot be read", "b.java: x"));
        String report = p.report("/p");
        int top = report.indexOf("## The check did not finish\n\n2 artifact(s) could not be generated - the 3.0 build"
                + " fails on them too. The notes of the run:\n\n- [elcore3] a.java: cannot be read\n- b.java: x\n\n");
        assertTrue(top > 0 && top < report.indexOf("## Summary"), report);
        assertTrue(
                report.contains("## Removed - the 3.0 code does not produce them\n\nNot checked - the run stopped.\n"));
        assertEquals("2 artifact(s) could not be generated", p.firstReason());
        // The model check's failures come first, in one line each; the notes are not the reason then.
        MigrationPreview q = new MigrationPreview();
        q.stopped(Arrays.asList("[shop] one\nline", "[shop] two"), 0, Arrays.asList("a note"));
        assertEquals("[shop] one line (and 1 more)", q.firstReason());
        assertTrue(q.report("/p").contains("The model check failed (2)"), q.report("/p"));
        assertTrue(!q.report("/p").contains("a note"), q.report("/p"));
    }

    /** A check that fails after the generation: the first note since is the reason the build is told (issue 481). */
    @Test
    public void aFailureAfterTheGenerationIsItsFirstNote() {
        assertEquals(
                "[elcore3] a.java: cannot be read",
                RulesGenRunner.afterTheGeneration(
                        1, Arrays.asList("generated", "[elcore3] a.java: cannot be read", "later"), 1));
        assertEquals(
                "2 file(s) could not be checked after the generation",
                RulesGenRunner.afterTheGeneration(2, Arrays.asList("generated"), 1));
    }

    /** 2.x's gRPC client and the 3.0 one (issue 485): the dto: classes against the protobuf messages. */
    @Test
    public void aSignatureChangeIsTheMethodAsItWasAndAsItIs() {
        String twoX = String.join(
                "\n",
                "//ecd:-1520553818H20251207233035_V2.2",
                "package com.acme.rpc;",
                "",
                "public class OrderClient {",
                "",
                "    public OrderClient(@Value(\"${grpc.order.ip:localhost}\") String ip",
                "                          ,@Value(\"${grpc.order.port:9090}\") int port) {",
                "    }",
                "    /*",
                "     * public com.acme.rpc.dto.Gone gone() {",
                "    */",
                "    public com.acme.rpc.dto.PlaceResp place(com.acme.rpc.dto.PlaceReq input) {",
                "        return null;",
                "    }",
                "    public TrackResp track(TrackReq request) {",
                "        return null;",
                "    }",
                "    public com.acme.rpc.dto.PlaceResp ping() {",
                "        return null;",
                "    }",
                "    public java.util.Map<String, Integer> counts(@Deprecated final java.util.List<String> keys, int max) {",
                "        return null;",
                "    }",
                "    public void dropped(String x) {",
                "    }",
                "}",
                "");
        String v3 = String.join(
                "\n",
                "package com.acme.rpc;",
                "",
                "public class OrderClient {",
                "    public PlaceResp place(PlaceReq request) {",
                "        return null;",
                "    }",
                "    public  TrackResp  track( TrackReq other ) {",
                "        return null;",
                "    }",
                "    public PlaceResp ping(_Empty request) {",
                "        return null;",
                "    }",
                "    public java.util.Map<String,Integer> counts(java.util.List<String> names,",
                "                                                int limit) {",
                "        return null;",
                "    }",
                "    public void added() {",
                "    }",
                "}",
                "");
        assertEquals(
                Arrays.asList(
                        "`com.acme.rpc.dto.PlaceResp place(com.acme.rpc.dto.PlaceReq)` -> `PlaceResp place(PlaceReq)`",
                        "`com.acme.rpc.dto.PlaceResp ping()` -> `PlaceResp ping(_Empty)`",
                        "`void dropped(String)` -> none"),
                MigrationPreview.changedSignatures(twoX, v3));
        // The parameters' names and the spacing are no change; nor is a method only the new text has.
        assertEquals(Collections.<String>emptyList(), MigrationPreview.changedSignatures(v3, v3 + "\n"));
        assertEquals(
                "java.util.Map<String,Integer> counts(java.util.List<String>, int)",
                MigrationPreview.publicMethods(twoX).get("counts"));
        // A constructor and a method named in a comment are not methods.
        assertEquals(
                Arrays.asList("place", "track", "ping", "counts", "dropped"),
                new java.util.ArrayList<String>(
                        MigrationPreview.publicMethods(twoX).keySet()));
    }

    /** 2.x's gRPC client is told by its text: the 2.x generator of 3.0 stamps _V3.0 as the 3.0 code does. */
    @Test
    public void a2xGrpcClientIsToldByItsText() {
        assertTrue(RulesGenRunner.isTwoXClient("        Mapper.of(input, builder).execute();\n"));
        assertTrue(RulesGenRunner.isTwoXClient("        _Empty.Builder builder = _Empty.newBuilder();\n"));
        // The 3.0 code's client: the stub, called with the message.
        assertTrue(!RulesGenRunner.isTwoXClient("        blockingStub = OrderGrpc.newBlockingStub(channel);\n"
                + "        Resp response = blockingStub.place(request);\n"));
        assertTrue(!RulesGenRunner.isTwoXClient("    /*\n     * calls Mapper.of(x) first\n    */\n"));
    }

    @Test
    public void aRemovedFileYourCodeUsesComesFirst() {
        MigrationPreview p = new MigrationPreview();
        p.removed(new File("x/CodeRepository.java"), "src/x/CodeRepository.java");
        p.removedUsers("src/x/CodeRepository.java", Arrays.asList("src/x/CodeReader.java"));
        p.leftBehind("src/x/OldThing.java", Collections.<String>emptyList());
        String report = p.report("/p");
        assertEquals(1, p.usedLeftBehind());
        assertTrue(
                report.indexOf("(removed) - used by `src/x/CodeReader.java`") < report.indexOf("## Conflicts"), report);
        assertTrue(report.contains("- `src/x/OldThing.java` - nothing of yours uses it"), report);
    }
}
