package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.ProtoServiceSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.UpgradeNotes;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The gRPC stubs a proto port earns: the service implementation the DSL's
 * @server asks for, and the calling stub its @client asks for.
 *
 * Ported from ProtoSrcPublisher, which the rule pipeline had no counterpart of
 * - so until now neither language generated these, and a project that declared
 * a proto port got its .proto file and nothing to implement it with.
 *
 * The bodies go through the language seam like every other rule's, so the two
 * skeletons differ only in what a class and a method look like.
 */
public class GrpcStubRules implements CodeRules {

    /** The implementation stub, one method per rpc, left to the developer. */
    @Rule(value = "grpc-provider", target = "grpc_svc_provider", order = 10)
    void provider(ProtoServiceSpec p) {
        SourceCode c = ctx(p);
        if (!p.server()) {
            c.dontMake();
            return;
        }
        Syntax syntax = c.syntax();

        c.var("packageName", p.javaPackage())
                .var("beanName", beanName(c, p, "server", "Provider"))
                .var("gRpcServiceName", p.getName())
                .var("importList", String.format("%s.*", p.javaPackage()));

        for (ProtoServiceSpec.Rpc rpc : p.rpcs()) {
            describe(c, rpc);
            // The provider's methods override the generated ImplBase.
            c.varLine(
                            "gRpcMethodList",
                            "%s {",
                            syntax.methodSignature(
                                    syntax.overriding(),
                                    null,
                                    rpc.name(),
                                    String.format(
                                            "%s, %s",
                                            syntax.parameter(rpc.inputType(), "request"),
                                            syntax.parameter(
                                                    String.format("StreamObserver<%s>", rpc.outputType()),
                                                    "responseObserver"))))
                    .varLine(
                            "gRpcMethodList",
                            rpc.serverStreaming()
                                    ? "    // TODO: implement for gRPC service - onNext for each message, then onCompleted"
                                    : "    // TODO: implement for gRPC service")
                    .varLine(
                            "gRpcMethodList",
                            "    %s",
                            syntax.localVar(
                                    String.format("%s.Builder", rpc.outputType()),
                                    "builder",
                                    String.format("%s.newBuilder()", rpc.outputType())))
                    .varLine(
                            "gRpcMethodList",
                            "    %s",
                            syntax.localVar(rpc.outputType(), "response", "builder.build()"))
                    .varLine("gRpcMethodList", "    %s", syntax.statement("responseObserver.onNext(response)"))
                    .varLine("gRpcMethodList", "    %s", syntax.statement("responseObserver.onCompleted()"))
                    .varLine("gRpcMethodList", "}")
                    .varLine("gRpcMethodList", "");
        }
    }

    /** The full name where two domains have a service of this name; the 2.x-compatible output has none, as 2.x. */
    private static String beanName(SourceCode c, ProtoServiceSpec p, String side, String suffix) {
        boolean shared = !c.compatible() && SharedPortNames.ofGrpc(p.getName(), side);
        return SharedPortNames.annotationValue(p.javaPackage(), p.getName(), suffix, shared);
    }

    /**
     * The calling stub, which ElastiCORE keeps managed. Its methods take and
     * return what 2.x's did (issue 485): the dto: class of a plain DTO,
     * converted to and from the protobuf message with Mapper; the message
     * itself for a DTO marked proto; nothing for an rpc with no parameter.
     * The 2.x-compatible Java client is 2.x's, line for line, for DTOs and
     * messages; the 3.0 code's has the deadline of each call besides (issue
     * 508). For a type that is no DTO both keep the message, where 2.x wrote
     * null.
     */
    @Rule(value = "grpc-client", target = "grpc_svc_client", order = 10)
    void client(ProtoServiceSpec p) {
        SourceCode c = ctx(p);
        if (!p.client()) {
            c.dontMake();
            return;
        }
        Syntax syntax = c.syntax();
        String prefix = String.format("grpc.%s", p.clientName());

        c.var("packageName", p.javaPackage())
                .var("beanName", beanName(c, p, "client", "Client"))
                .var("gRpcServiceName", p.getName())
                // Written as the Spring placeholder the generated @Value reads, not
                // as a template variable of this generator.
                .var("gRpcServiceIp", placeholder(syntax, String.format("%s.ip:localhost", prefix)))
                .var("gRpcServicePort", placeholder(syntax, String.format("%s.port:9090", prefix)));
        // The client's own package, which the messages are in: 2.x left the Java
        // template's import line empty, as an unset slot renders it. A Java client
        // that reads a stream needs Iterator; Kotlin's is in kotlin.collections.
        if (syntax != Syntax.JAVA) c.var("importList", String.format("%s.*", p.javaPackage()));
        else if (streams(p)) c.var("importList", "java.util.Iterator");
        // The 2.x-compatible output leaves the deadline's slot unset, so it is the
        // blank line 2.x writes there, and calls the stored stub as 2.x does.
        String stub = "blockingStub";
        if (!c.compatible()) {
            deadline(c, syntax, p, prefix);
            stub = "stub()";
        }

        for (ProtoServiceSpec.Rpc rpc : p.rpcs()) {
            describe(c, rpc);
            String input = rpc.inputDto();
            String output = rpc.outputDto();
            if (input != null || output != null || !rpc.parameter()) {
                // 3.0 took and returned the messages: elcoreMigrationCheck names the method.
                String taken = rpc.parameter() ? (input == null ? "" : input) : "-";
                UpgradeNotes.record(
                        UpgradeNotes.Kind.GRPC_CLIENT,
                        String.format("%sClient.%s", p.getName(), rpc.name()),
                        String.format("%s\t%s", taken, output == null ? "" : output));
            }
            String params = !rpc.parameter()
                    ? ""
                    : input != null ? syntax.parameter(input, "input") : syntax.parameter(rpc.inputType(), "request");
            // A server-streaming rpc hands back the messages as they arrive, read one at a
            // time: the stub's own Iterator, or one that converts each message to the dto:
            // class as it is read (issue 462).
            String stubReturns =
                    rpc.serverStreaming() ? String.format("Iterator<%s>", rpc.outputType()) : rpc.outputType();
            String returned = output == null
                    ? stubReturns
                    : rpc.serverStreaming() ? String.format("Iterator<%s>", output) : output;
            c.varLine("gRpcMethodList", "%s {", syntax.methodSignature("public", returned, rpc.name(), params));
            // The request is built unless the caller passed the message itself.
            if (!rpc.parameter() || input != null) {
                c.varLine(
                        "gRpcMethodList",
                        "    %s",
                        syntax.localVar(
                                String.format("%s.Builder", rpc.inputType()),
                                "builder",
                                String.format("%s.newBuilder()", rpc.inputType())));
                if (input != null) {
                    c.varLine(
                            "gRpcMethodList",
                            "    %s",
                            syntax.statement(syntax.genericCall("Mapper.of(input, builder)", "execute", "Object", "")));
                }
                c.varLine("gRpcMethodList", "    %s", syntax.localVar(rpc.inputType(), "request", "builder.build()"));
            }
            c.varLine(
                    "gRpcMethodList",
                    "    %s",
                    syntax.localVar(stubReturns, "response", String.format("%s.%s(request)", stub, rpc.name())));
            if (output == null) {
                c.varLine("gRpcMethodList", "    %s", syntax.statement("return response"));
            } else if (rpc.serverStreaming()) {
                converting(c, syntax, output);
            } else {
                c.varLine("gRpcMethodList", "    %s", syntax.localVar(output, "output", syntax.newInstance(output, "")))
                        .varLine(
                                "gRpcMethodList",
                                "    %s",
                                syntax.statement(
                                        syntax.genericCall("Mapper.of(response, output)", "execute", "Object", "")))
                        .varLine("gRpcMethodList", "    %s", syntax.statement("return output"));
            }
            c.varLine("gRpcMethodList", "}");
            // 2.x writes the Java methods one after the other; Kotlin's are apart.
            if (syntax != Syntax.JAVA) c.varLine("gRpcMethodList", "");
        }
    }

    /**
     * The deadline of each call (issue 508): grpc.&lt;client&gt;.deadline-ms, 0
     * for none, and the stub() every call goes through. withDeadlineAfter
     * counts from when it is called, so it is called for each call: on the
     * stored stub it would count from start-up.
     */
    private static void deadline(SourceCode c, Syntax syntax, ProtoServiceSpec p, String prefix) {
        boolean kotlin = syntax == Syntax.KOTLIN;
        String stubType = String.format("%sGrpc.%sBlockingStub", p.getName(), p.getName());
        c.varLine("gRpcDeadline", "")
                .varLine(
                        "gRpcDeadline",
                        "    @Value(\"%s\")",
                        placeholder(syntax, String.format("%s.deadline-ms:0", prefix)))
                .varLine(
                        "gRpcDeadline",
                        "    %s",
                        syntax.declaration(
                                kotlin ? "private var" : "private", "long", "deadlineMs", kotlin ? " = 0" : "", true))
                .varLine("gRpcDeadline", "")
                .varLine(
                        "gRpcDeadline",
                        "    /** The stub of each call, with a deadline deadlineMs from now - none when it is 0. */")
                .varLine("gRpcDeadline", "    %s {", syntax.methodSignature("private", stubType, "stub", ""))
                .varLine(
                        "gRpcDeadline",
                        "        if (deadlineMs > 0) %s",
                        syntax.statement("return blockingStub.withDeadlineAfter(deadlineMs,"
                                + " java.util.concurrent.TimeUnit.MILLISECONDS)"))
                .varLine("gRpcDeadline", "        %s", syntax.statement("return blockingStub"))
                .varLine("gRpcDeadline", "    }")
                .varLine("gRpcDeadline", "");
    }

    /** Whether any rpc of the service sends its output message many times. */
    private static boolean streams(ProtoServiceSpec p) {
        for (ProtoServiceSpec.Rpc rpc : p.rpcs()) {
            if (rpc.serverStreaming()) return true;
        }
        return false;
    }

    /**
     * The Iterator a streaming rpc returns for a dto: class: each next() reads
     * one message off the stub's Iterator and converts it as a unary call does.
     */
    private static void converting(SourceCode c, Syntax syntax, String output) {
        boolean kotlin = syntax == Syntax.KOTLIN;
        String iterator = String.format("Iterator<%s>", output);
        c.varLine(
                        "gRpcMethodList",
                        "    %s {",
                        kotlin
                                ? String.format("return object : %s", iterator)
                                : String.format("return new %s()", iterator))
                .varLine(
                        "gRpcMethodList",
                        "        %s {",
                        syntax.methodSignature(syntax.overriding(), "boolean", "hasNext", ""))
                .varLine("gRpcMethodList", "            %s", syntax.statement("return response.hasNext()"))
                .varLine("gRpcMethodList", "        }")
                .varLine(
                        "gRpcMethodList",
                        "        %s {",
                        syntax.methodSignature(syntax.overriding(), output, "next", ""))
                .varLine(
                        "gRpcMethodList",
                        "            %s",
                        syntax.localVar(output, "output", syntax.newInstance(output, "")))
                .varLine(
                        "gRpcMethodList",
                        "            %s",
                        syntax.statement(
                                syntax.genericCall("Mapper.of(response.next(), output)", "execute", "Object", "")))
                .varLine("gRpcMethodList", "            %s", syntax.statement("return output"))
                .varLine("gRpcMethodList", "        }")
                .varLine("gRpcMethodList", kotlin ? "    }" : "    };");
    }

    /**
     * A Spring property placeholder as this language's string literal must
     * spell it: Kotlin reads "${...}" as its own string template, so there it
     * is escaped to reach Spring as written. Java's is as it always was.
     */
    private static String placeholder(Syntax syntax, String property) {
        return (syntax == Syntax.KOTLIN ? "\\" : "") + "${" + property + "}";
    }

    /** The rpc's own description, above the method it becomes. */
    private void describe(SourceCode c, ProtoServiceSpec.Rpc rpc) {
        String desc = rpc.description();
        if (desc == null || desc.isEmpty()) desc = rpc.name();
        c.varLine("gRpcMethodList", "/*")
         .varLine("gRpcMethodList", " * %s", desc)
         .varLine("gRpcMethodList", "*/");
    }
}
