package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.extract.ModelExtractor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gRPC client of a proto port takes and returns what 2.x's did (issue
 * 485): the dto: class of a plain DTO, converted with Mapper; the message of a
 * DTO marked proto; nothing for an rpc with no parameter. The 3.0 code took and
 * returned the messages, so the callers a project wrote against 2.x stopped
 * compiling. Generated here by the 2.x generator and by the rule engine, from
 * the model of the issue and the two other forms.
 */
public class GrpcClientTwoXTest {

    private static final String ENV = String.join(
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
            "");

    private static final String MODEL = String.join(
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
            "        meta: method -- where an order is",
            "        params:",
            "          request: TrackReq",
            "        return: TrackResp",
            "      ping:",
            "        meta: method",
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
            "      message: string",
            "  TrackReq:",
            "    meta: dto @proto",
            "    fields:",
            "      orderNo: string",
            "  TrackResp:",
            "    meta: dto @grpc",
            "    fields:",
            "      location: string",
            "");

    private static final String CLIENT = "OrderPortServiceClient";

    private final List<File> projects = new ArrayList<File>();

    /** 2.x's client: what the other two are compared with. */
    @Test
    public void the2xClientTakesTheDtosOfPlainTypes() throws Exception {
        String client = twoXClient();

        assertTrue(
                client.contains(String.join(
                        "\n",
                        "    public com.example.rpc.dto.PlaceOrderResp placeOrder(com.example.rpc.dto.PlaceOrderReq input) {",
                        "        PlaceOrderReq.Builder builder = PlaceOrderReq.newBuilder();",
                        "        Mapper.of(input, builder).execute();",
                        "        PlaceOrderReq request = builder.build();",
                        "        PlaceOrderResp response = blockingStub.placeOrder(request);",
                        "        com.example.rpc.dto.PlaceOrderResp output = new com.example.rpc.dto.PlaceOrderResp();",
                        "        Mapper.of(response, output).execute();",
                        "        return output;",
                        "    }")),
                client);
        assertTrue(client.contains("    public TrackResp trackOrder(TrackReq request) {\n"), client);
        assertTrue(client.contains("    public com.example.rpc.dto.PlaceOrderResp ping() {\n"), client);
    }

    /**
     * The 2.x-compatible output (output = 'v2' through elcore3) writes 2.x's
     * client - the stamp line aside, as elcoreTreeCheck compares.
     */
    @Test
    public void theCompatibleClientIs2xs() throws Exception {
        String twoX = twoXClient();

        File compatible = project();
        assertEquals(0, run(compatible, "java", "elasticore.rules.v2"));
        String written = found(compatible, CLIENT + ".java");
        assertTrue(written.startsWith("//ecd:"), written);
        assertEquals(withoutStamp(twoX), withoutStamp(written));
    }

    /**
     * The 3.0 code writes it too, without a stamp line as every file of it,
     * and with the deadline of each call (issue 508): the property, read
     * where 2.x leaves a blank line, and every call through stub().
     */
    @Test
    public void theV3ClientIs2xsWithTheDeadline() throws Exception {
        String twoX = withoutStamp(twoXClient());

        File v3 = project();
        assertEquals(0, run(v3, "java", "elasticore.rules.v3"));
        String deadline = String.join(
                "\n",
                "    @Value(\"${grpc.partner.orderPortService.deadline-ms:0}\")",
                "    private long deadlineMs;",
                "",
                "    /** The stub of each call, with a deadline deadlineMs from now - none when it is 0. */",
                "    private OrderPortServiceGrpc.OrderPortServiceBlockingStub stub() {",
                "        if (deadlineMs > 0) return blockingStub.withDeadlineAfter(deadlineMs,"
                        + " java.util.concurrent.TimeUnit.MILLISECONDS);",
                "        return blockingStub;",
                "    }",
                "");
        String afterTheConstructor = "    }\n\n    /*\n     * placeOrder\n";
        assertTrue(twoX.contains(afterTheConstructor), twoX);
        String expected = twoX.replace(" = blockingStub.", " = stub().")
                .replace(afterTheConstructor, "    }\n\n" + deadline + "\n    /*\n     * placeOrder\n");
        assertEquals(expected, found(v3, CLIENT + ".java"));
    }

    private static String withoutStamp(String source) {
        assertTrue(source.startsWith("//ecd:"), source);
        return source.substring(source.indexOf('\n') + 1);
    }

    /** Kotlin, which 2.x did not write, in the same three forms. */
    @Test
    public void theKotlinClientTakesTheSameTypes() throws Exception {
        File kotlin = project();
        assertEquals(0, run(kotlin, "kotlin", null));
        String client = found(kotlin, CLIENT + ".kt");

        assertTrue(
                client.contains(String.join(
                        "\n",
                        "    fun placeOrder(input: com.example.rpc.dto.PlaceOrderReq): com.example.rpc.dto.PlaceOrderResp {",
                        "        val builder = PlaceOrderReq.newBuilder()",
                        "        Mapper.of(input, builder).execute<Any>()",
                        "        val request = builder.build()",
                        "        val response = stub().placeOrder(request)",
                        "        val output = com.example.rpc.dto.PlaceOrderResp()",
                        "        Mapper.of(response, output).execute<Any>()",
                        "        return output",
                        "    }")),
                client);
        assertTrue(client.contains("    fun trackOrder(request: TrackReq): TrackResp {\n"), client);
        assertTrue(client.contains("    fun ping(): com.example.rpc.dto.PlaceOrderResp {\n"), client);
        assertTrue(client.contains("import io.elasticore.springboot3.mapper.Mapper\n"), client);
    }

    private String twoXClient() throws Exception {
        File legacy = project();
        extract(legacy);
        return found(legacy, CLIENT + ".java");
    }

    private File project() throws IOException {
        File project = Files.createTempDirectory("elcore-grpc-client").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/rpc");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(new File(dir, "env.yml").toPath(), ENV.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/order-grpc.yml").toPath(), MODEL.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    private static int run(File project, String language, String output) {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try {
            for (String k : keys) System.clearProperty(k);
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            if (output != null) System.setProperty(output, "true");
            return CheckedRun.run();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        } finally {
            System.setOut(out);
            out.print(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
    }

    /** The 2.x generator, in this JVM. */
    private static void extract(File project) throws Exception {
        String basePath = System.getProperty("elasticore.base.path");
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        Object[] context = saveContext();
        try {
            new ModelExtractor(new File(project, "src/main/resources/blueprint").getAbsolutePath())
                    .extract(new io.elasticore.base.extract.FileBasedSourceFileAccessFactory(
                            new File(project, "src/main/java").getAbsolutePath()));
        } finally {
            restoreContext(context);
            if (basePath == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", basePath);
        }
    }

    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    private static Object[] saveContext() throws Exception {
        Object[] saved = new Object[CONTEXT.length];
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            Object value = f.get(null);
            saved[i] = value instanceof java.util.Map
                    ? new java.util.HashMap<Object, Object>((java.util.Map<?, ?>) value)
                    : value;
        }
        return saved;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restoreContext(Object[] saved) throws Exception {
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            if (saved[i] instanceof java.util.Map) {
                java.util.Map map = (java.util.Map) f.get(null);
                map.clear();
                map.putAll((java.util.Map) saved[i]);
            } else {
                f.set(null, saved[i]);
            }
        }
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, fileName, hits);
            else if (f.getName().equals(fileName)) hits.add(f);
        }
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        for (File project : projects) delete(project);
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
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
