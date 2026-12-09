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
                            "        SyncStatusReply response = blockingStub.getSyncStatus(request);",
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
                        "        val response = blockingStub.getSyncStatus(request)",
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
                        "        val response = blockingStub.getSyncStatus(request)",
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
                        "        val response = blockingStub.ping(request)")),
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
