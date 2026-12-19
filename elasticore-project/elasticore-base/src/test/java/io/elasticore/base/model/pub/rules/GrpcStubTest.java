package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.pub.rules.base.GrpcStubRules;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gRPC stubs of a proto service, in both languages.
 *
 * These name classes protoc generates from the .proto, so neither template
 * project compiles them - elasticore-template excludes its proto output and
 * elasticore-template-kt excludes the same package. What they should say is
 * therefore stated here rather than left to a compiler that never sees them.
 */
public class GrpcStubTest {

    /** Plain dto: types in and out, as the DSL usually declares them. */
    private ProtoServiceSpec sync() {
        return new ProtoServiceSpec("SyncGrpcService", "kr.co.acme.grpc")
                .rpc(
                        "getSyncStatus",
                        "SyncStatusRequest",
                        "SyncStatusReply",
                        "reads the status",
                        true,
                        "kr.co.acme.dto.SyncStatusRequest",
                        "kr.co.acme.dto.SyncStatusReply")
                .server(true)
                .client(true, null);
    }

    /** DTOs marked proto: the messages themselves, in and out. */
    private ProtoServiceSpec messages() {
        return new ProtoServiceSpec("SyncGrpcService", "kr.co.acme.grpc")
                .rpc("getSyncStatus", "SyncStatusRequest", "SyncStatusReply", "reads the status")
                .client(true, null);
    }

    /** An rpc the DSL declares with no parameter, returning a plain DTO. */
    private ProtoServiceSpec noParameter() {
        return new ProtoServiceSpec("SyncGrpcService", "kr.co.acme.grpc")
                .rpc("ping", "_Empty", "SyncStatusReply", null, false, null, "kr.co.acme.dto.SyncStatusReply")
                .client(true, null);
    }

    private String render(ProtoServiceSpec p, String artifact, SourceCode.TemplateSet set) {
        return new RuleEngine().register(new GrpcStubRules())
                .templateSet(set)
                .run(p, artifact)
                .render();
    }

    // ---- the implementation stub ---------------------------------------

    @Test
    public void javaProvider_extendsTheGeneratedBaseAndTakesAnObserver() {
        String out = render(sync(), "grpc_svc_provider", SourceCode.TemplateSet.COMPATIBLE);

        assertTrue(out.contains("extends SyncGrpcServiceGrpc.SyncGrpcServiceImplBase"), out);
        assertTrue(out.contains(
                "public void getSyncStatus(SyncStatusRequest request,"
                        + " StreamObserver<SyncStatusReply> responseObserver) {"), out);
        assertTrue(out.contains("responseObserver.onCompleted();"), out);
    }

    /** Kotlin requires the modifier Java leaves to an optional annotation. */
    @Test
    public void kotlinProvider_marksItsMethodsOverride() {
        String out = render(sync(), "grpc_svc_provider", SourceCode.TemplateSet.KOTLIN);

        assertTrue(out.contains(
                "override fun getSyncStatus(request: SyncStatusRequest,"
                        + " responseObserver: StreamObserver<SyncStatusReply>) {"), out);
        assertTrue(out.contains("responseObserver.onCompleted()"), out);
        assertFalse(out.contains("responseObserver.onCompleted();"), out);
    }

    // ---- the calling stub ----------------------------------------------

    /**
     * A plain dto: type is the DTO class in and out, converted to and from the
     * message with Mapper - 2.x's client, line for line (issue 485). The 3.0
     * code took and returned the messages.
     */
    @Test
    public void javaClient_takesAndReturnsTheDtos() {
        for (SourceCode.TemplateSet set :
                new SourceCode.TemplateSet[] {SourceCode.TemplateSet.COMPATIBLE, SourceCode.TemplateSet.V3}) {
            String out = render(sync(), "grpc_svc_client", set);
            // The 3.0 code calls through the stub that sets the deadline (issue 508).
            String stub = set == SourceCode.TemplateSet.V3 ? "stub()" : "blockingStub";

            assertTrue(
                    out.contains(String.join(
                            "\n",
                            "    /*",
                            "     * reads the status",
                            "    */",
                            "    public kr.co.acme.dto.SyncStatusReply getSyncStatus(kr.co.acme.dto.SyncStatusRequest input) {",
                            "        SyncStatusRequest.Builder builder = SyncStatusRequest.newBuilder();",
                            "        Mapper.of(input, builder).execute();",
                            "        SyncStatusRequest request = builder.build();",
                            "        SyncStatusReply response = " + stub + ".getSyncStatus(request);",
                            "        kr.co.acme.dto.SyncStatusReply output = new kr.co.acme.dto.SyncStatusReply();",
                            "        Mapper.of(response, output).execute();",
                            "        return output;",
                            "    }",
                            "}")),
                    set + "\n" + out);
            assertTrue(out.contains("import io.elasticore.springboot3.mapper.Mapper;"), out);
            // 2.x's template line for the client's own package, which it left empty.
            assertFalse(out.contains("import kr.co.acme.grpc.*;"), out);
        }
    }

    @Test
    public void kotlinClient_takesAndReturnsTheDtos() {
        String out = render(sync(), "grpc_svc_client", SourceCode.TemplateSet.KOTLIN);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "    fun getSyncStatus(input: kr.co.acme.dto.SyncStatusRequest): kr.co.acme.dto.SyncStatusReply {",
                        "        val builder = SyncStatusRequest.newBuilder()",
                        "        Mapper.of(input, builder).execute<Any>()",
                        "        val request = builder.build()",
                        "        val response = stub().getSyncStatus(request)",
                        "        val output = kr.co.acme.dto.SyncStatusReply()",
                        "        Mapper.of(response, output).execute<Any>()",
                        "        return output",
                        "    }")),
                out);
        assertTrue(out.contains("import io.elasticore.springboot3.mapper.Mapper\n"), out);
        assertTrue(out.contains("import kr.co.acme.grpc.*\n"), out);
    }

    /** A DTO marked proto is the message itself: passed to the stub and returned as it comes. */
    @Test
    public void javaClient_passesAProtoMarkedDtoAsTheMessage() {
        String out = render(messages(), "grpc_svc_client", SourceCode.TemplateSet.COMPATIBLE);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "    public SyncStatusReply getSyncStatus(SyncStatusRequest request) {",
                        "        SyncStatusReply response = blockingStub.getSyncStatus(request);",
                        "        return response;",
                        "    }")),
                out);
        assertFalse(out.contains("Mapper.of("), out);
    }

    @Test
    public void kotlinClient_passesAProtoMarkedDtoAsTheMessage() {
        String out = render(messages(), "grpc_svc_client", SourceCode.TemplateSet.KOTLIN);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "    fun getSyncStatus(request: SyncStatusRequest): SyncStatusReply {",
                        "        val response = stub().getSyncStatus(request)",
                        "        return response",
                        "    }")),
                out);
        assertFalse(out.contains("Mapper.of("), out);
    }

    // ---- server streaming (issue 462) ----------------------------------

    /**
     * An rpc that sends its output message many times: the file a unary call
     * cannot carry, gRPC's default message limit being 4 MB.
     */
    private ProtoServiceSpec streaming() {
        return new ProtoServiceSpec("FileServeGrpcService", "kr.co.acme.grpc")
                .rpc("fetch", "FileFetchReq", "FileChunk", "sends the file in chunks", true, null, null, true)
                .server(true)
                .client(true, null);
    }

    /** The provider's signature is unchanged - the observer already takes many messages. */
    @Test
    public void javaProvider_ofAStreamingRpcSendsEachMessage() {
        String out = render(streaming(), "grpc_svc_provider", SourceCode.TemplateSet.COMPATIBLE);

        assertTrue(
                out.contains(
                        "public void fetch(FileFetchReq request," + " StreamObserver<FileChunk> responseObserver) {"),
                out);
        assertTrue(
                out.contains("// TODO: implement for gRPC service - onNext for each message, then onCompleted"), out);
    }

    /** The client hands back the stub's own Iterator: one message read at a time. */
    @Test
    public void javaClient_ofAStreamingRpcReturnsAnIterator() {
        String out = render(streaming(), "grpc_svc_client", SourceCode.TemplateSet.COMPATIBLE);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "    public Iterator<FileChunk> fetch(FileFetchReq request) {",
                        "        Iterator<FileChunk> response = blockingStub.fetch(request);",
                        "        return response;",
                        "    }")),
                out);
        assertTrue(out.contains("import java.util.Iterator;"), out);
        assertFalse(out.contains("Mapper.of("), out);
    }

    @Test
    public void kotlinClient_ofAStreamingRpcReturnsAnIterator() {
        String out = render(streaming(), "grpc_svc_client", SourceCode.TemplateSet.KOTLIN);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "    fun fetch(request: FileFetchReq): Iterator<FileChunk> {",
                        "        val response = stub().fetch(request)",
                        "        return response",
                        "    }")),
                out);
        assertFalse(out.contains("Mapper.of("), out);
    }

    /** An rpc with no parameter takes none; the client sends the empty message itself. */
    @Test
    public void javaClient_takesNothingForAnRpcWithoutParameter() {
        String out = render(noParameter(), "grpc_svc_client", SourceCode.TemplateSet.COMPATIBLE);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "     * ping",
                        "    */",
                        "    public kr.co.acme.dto.SyncStatusReply ping() {",
                        "        _Empty.Builder builder = _Empty.newBuilder();",
                        "        _Empty request = builder.build();",
                        "        SyncStatusReply response = blockingStub.ping(request);",
                        "        kr.co.acme.dto.SyncStatusReply output = new kr.co.acme.dto.SyncStatusReply();")),
                out);
        assertFalse(out.contains("Mapper.of(input"), out);
    }

    @Test
    public void kotlinClient_takesNothingForAnRpcWithoutParameter() {
        String out = render(noParameter(), "grpc_svc_client", SourceCode.TemplateSet.KOTLIN);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "    fun ping(): kr.co.acme.dto.SyncStatusReply {",
                        "        val builder = _Empty.newBuilder()",
                        "        val request = builder.build()",
                        "        val response = stub().ping(request)")),
                out);
        assertFalse(out.contains("Mapper.of(input"), out);
    }

    /**
     * What 3.0 wrote otherwise is recorded for elcoreMigrationCheck's "Changes 3.1 makes": each method that
     * takes or returns a DTO, or takes nothing. One that passes the messages, as 3.0 did, is not.
     */
    @Test
    public void client_recordsTheMethods3point0WroteOtherwise() {
        UpgradeNotes.reset();
        try {
            render(messages(), "grpc_svc_client", SourceCode.TemplateSet.COMPATIBLE);
            assertTrue(UpgradeNotes.of(UpgradeNotes.Kind.GRPC_CLIENT).isEmpty());

            render(sync(), "grpc_svc_client", SourceCode.TemplateSet.KOTLIN);
            render(noParameter(), "grpc_svc_client", SourceCode.TemplateSet.V3);
            java.util.Map<String, String> notes = UpgradeNotes.of(UpgradeNotes.Kind.GRPC_CLIENT);
            assertEquals(
                    "kr.co.acme.dto.SyncStatusRequest\tkr.co.acme.dto.SyncStatusReply",
                    notes.get("SyncGrpcServiceClient.getSyncStatus"));
            assertEquals("-\tkr.co.acme.dto.SyncStatusReply", notes.get("SyncGrpcServiceClient.ping"));
            assertEquals(2, notes.size(), notes.toString());
        } finally {
            UpgradeNotes.reset();
        }
    }

    /** The provider, which the developer implements, keeps the messages. */
    @Test
    public void provider_keepsTheMessages() {
        String out = render(sync(), "grpc_svc_provider", SourceCode.TemplateSet.COMPATIBLE);

        assertFalse(out.contains("kr.co.acme.dto"), out);
    }

    /**
     * The address is a Spring placeholder in the generated source, not a slot
     * of this generator - the client reads it at startup.
     */
    @Test
    public void client_readsItsAddressFromConfiguration() {
        String out = render(sync(), "grpc_svc_client", SourceCode.TemplateSet.COMPATIBLE);

        assertTrue(out.contains("${grpc.syncGrpcService.ip:localhost}"), out);
        assertTrue(out.contains("${grpc.syncGrpcService.port:9090}"), out);
    }

    /** A name the DSL gave @client is the prefix its address is read under. */
    @Test
    public void client_usesTheNameTheDslGaveIt() {
        String out = render(sync().client(true, "syncEdge"), "grpc_svc_client",
                SourceCode.TemplateSet.COMPATIBLE);

        assertTrue(out.contains("${grpc.syncEdge.ip:localhost}"), out);
    }

    // ---- the deadline of each call (issue 508) -------------------------

    /** Two rpcs, so that every call is more than one. */
    private ProtoServiceSpec twoRpcs() {
        return sync().rpc("ping", "_Empty", "SyncStatusReply", null, false, null, "kr.co.acme.dto.SyncStatusReply");
    }

    /** The calls that skip stub(): each one waits for an answer as long as it takes. */
    private static boolean callsTheStoredStub(String out) {
        return java.util.regex.Pattern.compile("blockingStub\\.\\w+\\(request\\)")
                .matcher(out)
                .find();
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    /**
     * The 3.0 code reads grpc.<client>.deadline-ms, 0 by default, and every
     * call goes through stub(), which sets the deadline from the moment of the
     * call: set once on the stored stub, it would run out that long after
     * start-up.
     */
    @Test
    public void javaClient_callsEveryRpcThroughAStubWithTheDeadline() {
        String out = render(twoRpcs(), "grpc_svc_client", SourceCode.TemplateSet.V3);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "        blockingStub = SyncGrpcServiceGrpc.newBlockingStub(channel);",
                        "    }",
                        "",
                        "    @Value(\"${grpc.syncGrpcService.deadline-ms:0}\")",
                        "    private long deadlineMs;",
                        "",
                        "    /** The stub of each call, with a deadline deadlineMs from now - none when it is 0. */",
                        "    private SyncGrpcServiceGrpc.SyncGrpcServiceBlockingStub stub() {",
                        "        if (deadlineMs > 0) return blockingStub.withDeadlineAfter(deadlineMs,"
                                + " java.util.concurrent.TimeUnit.MILLISECONDS);",
                        "        return blockingStub;",
                        "    }",
                        "",
                        "    /*",
                        "     * reads the status",
                        "    */")),
                out);
        assertTrue(out.contains("        SyncStatusReply response = stub().getSyncStatus(request);\n"), out);
        assertTrue(out.contains("        SyncStatusReply response = stub().ping(request);\n"), out);
        assertEquals(2, count(out, " = stub()."), out);
        assertFalse(callsTheStoredStub(out), out);
    }

    @Test
    public void kotlinClient_callsEveryRpcThroughAStubWithTheDeadline() {
        String out = render(twoRpcs(), "grpc_svc_client", SourceCode.TemplateSet.KOTLIN);

        assertTrue(
                out.contains(String.join(
                        "\n",
                        "                    ManagedChannelBuilder.forAddress(grpcSvcIp, grpcPort).usePlaintext().build())",
                        "",
                        "    @Value(\"\\${grpc.syncGrpcService.deadline-ms:0}\")",
                        "    private var deadlineMs: Long = 0",
                        "",
                        "    /** The stub of each call, with a deadline deadlineMs from now - none when it is 0. */",
                        "    private fun stub(): SyncGrpcServiceGrpc.SyncGrpcServiceBlockingStub {",
                        "        if (deadlineMs > 0) return blockingStub.withDeadlineAfter(deadlineMs,"
                                + " java.util.concurrent.TimeUnit.MILLISECONDS)",
                        "        return blockingStub",
                        "    }",
                        "",
                        "    /*",
                        "     * reads the status",
                        "    */")),
                out);
        assertTrue(out.contains("        val response = stub().getSyncStatus(request)\n"), out);
        assertTrue(out.contains("        val response = stub().ping(request)\n"), out);
        assertEquals(2, count(out, " = stub()."), out);
        assertFalse(callsTheStoredStub(out), out);
    }

    /** As the address, the deadline is read under the name the DSL gave @client. */
    @Test
    public void client_readsTheDeadlineUnderTheNameTheDslGaveIt() {
        ProtoServiceSpec p = sync().client(true, "interface.syncService");

        String java = render(p, "grpc_svc_client", SourceCode.TemplateSet.V3);
        assertTrue(java.contains("    @Value(\"${grpc.interface.syncService.deadline-ms:0}\")\n"), java);
        String kotlin = render(p, "grpc_svc_client", SourceCode.TemplateSet.KOTLIN);
        assertTrue(kotlin.contains("    @Value(\"\\${grpc.interface.syncService.deadline-ms:0}\")\n"), kotlin);
    }

    /**
     * The 2.x-compatible client is 2.x's (GrpcClientTwoXTest): no deadline,
     * every call on the stored stub, and where the 3.0 code has the deadline,
     * the blank line 2.x writes between the constructor and the methods.
     */
    @Test
    public void compatibleClient_hasNoDeadline() {
        String out = render(twoRpcs(), "grpc_svc_client", SourceCode.TemplateSet.COMPATIBLE);

        assertFalse(out.contains("deadline"), out);
        assertFalse(out.contains("stub()"), out);
        assertTrue(out.contains("        SyncStatusReply response = blockingStub.getSyncStatus(request);\n"), out);
        assertTrue(out.contains("        SyncStatusReply response = blockingStub.ping(request);\n"), out);
        assertTrue(
                out.contains(String.join(
                        "\n",
                        "        blockingStub = SyncGrpcServiceGrpc.newBlockingStub(channel);",
                        "    }",
                        "",
                        "    /*",
                        "     * reads the status")),
                out);
    }

    // ---- what the DSL did not ask for ----------------------------------

    /** Without @server there is nothing to implement. */
    @Test
    public void withoutServer_noProviderIsWritten() {
        ProtoServiceSpec p = sync().server(false);
        SourceCode code = new RuleEngine().register(new GrpcStubRules())
                .run(p, "grpc_svc_provider");

        assertFalse(code.isMake());
    }

    /** Without @client there is nothing to call it with. */
    @Test
    public void withoutClient_noClientIsWritten() {
        ProtoServiceSpec p = sync().client(false, null);
        SourceCode code = new RuleEngine().register(new GrpcStubRules())
                .run(p, "grpc_svc_client");

        assertFalse(code.isMake());
    }
}
