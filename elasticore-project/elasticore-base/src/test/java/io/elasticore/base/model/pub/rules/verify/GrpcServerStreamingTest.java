package io.elasticore.base.model.pub.rules.verify;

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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A return type written as a .proto writes it - {@code stream X} - sends that
 * message many times (issue 462). One unary message carries up to gRPC's
 * default 4 MB, so a file goes back in chunks; the DSL had no way to say so and
 * the project that needed it wrote the .proto by hand.
 *
 * Generated here from the model, through the whole generator, so the .proto
 * line, the client and what is said about a misuse are all seen as a project
 * sees them.
 */
public class GrpcServerStreamingTest {

    private static final String ENV = String.join(
            "\n",
            "elasticore:",
            "  enable: true",
            "  config:",
            "    domainName: file",
            "    framework: springboot",
            "    mode: jpa",
            "    j2ee: jakarta",
            "  namespace:",
            "    dto: com.example.file.dto",
            "    proto: com.example.file",
            "    port: com.example.file.port",
            "");

    /** FileChunk is a plain dto: type: the client converts each message to it as it is read. */
    private static final String MODEL = String.join(
            "\n",
            "port:",
            "  FileServePortService:",
            "    meta: proto @server @client(storage.fileServePortService)",
            "    methods:",
            "      fetch:",
            "        meta: method -- sends the file in chunks",
            "        params:",
            "          input: FileFetchReq",
            "        return: stream FileChunk",
            "",
            "dto:",
            "  FileFetchReq:",
            "    fields:",
            "      storedFileName: string",
            "  FileChunk:",
            "    fields:",
            "      data: byte[]",
            "");

    /** The same model with FileChunk marked proto: the client hands back the message itself. */
    private static final String PROTO_MODEL = MODEL.replace("  FileChunk:\n", "  FileChunk:\n    meta: dto @proto\n");

    /** stream is a gRPC word: an HTTP port has no way to send a type many times. */
    private static final String HTTP_MODEL = String.join(
            "\n",
            "port:",
            "  FileHttpPortService:",
            "    meta: port @type(http) @url(http://localhost)",
            "    methods:",
            "      download:",
            "        meta: method",
            "        params:",
            "          input: FileFetchReq",
            "        return: stream FileChunk",
            "");

    private final List<File> projects = new ArrayList<File>();

    @Test
    public void theProtoAndTheClientSendTheMessageManyTimes() throws Exception {
        File project = project(MODEL);
        Generated generated = run(project);
        assertEquals(0, generated.exitCode);
        // What a proto port writes is no misuse to say: only a port of another protocol cannot send it.
        assertFalse(generated.said.contains("stream is only read on a proto port"), generated.said);

        assertTrue(
                found(project, "FileServePortService.proto")
                        .contains("  rpc fetch (FileFetchReq) returns (stream FileChunk);\n"),
                found(project, "FileServePortService.proto"));

        // The input side is untouched - a plain dto: goes in as it always did. Only the
        // return is a stream, and the messages come back as the stub reads them.
        // A plain dto: is converted one message at a time, as the caller reads it.
        String client = found(project, "FileServePortServiceClient.java");
        assertTrue(
                client.contains(String.join(
                        "\n",
                        "    public Iterator<com.example.file.dto.FileChunk> fetch(com.example.file.dto.FileFetchReq input) {",
                        "        FileFetchReq.Builder builder = FileFetchReq.newBuilder();",
                        "        Mapper.of(input, builder).execute();",
                        "        FileFetchReq request = builder.build();",
                        "        Iterator<FileChunk> response = stub().fetch(request);",
                        "        return new Iterator<com.example.file.dto.FileChunk>() {",
                        "            public boolean hasNext() {",
                        "                return response.hasNext();",
                        "            }",
                        "            public com.example.file.dto.FileChunk next() {",
                        "                com.example.file.dto.FileChunk output = new com.example.file.dto.FileChunk();",
                        "                Mapper.of(response.next(), output).execute();",
                        "                return output;",
                        "            }",
                        "        };",
                        "    }")),
                client);
        assertTrue(client.contains("import java.util.Iterator;"), client);

        // The server stub's signature is unchanged - the observer takes many messages.
        String provider = found(project, "FileServePortServiceProvider.java");
        assertTrue(
                provider.contains(
                        "public void fetch(FileFetchReq request, StreamObserver<FileChunk> responseObserver) {"),
                provider);
    }

    /** A type marked proto is the message: the client hands back the stub's own Iterator. */
    @Test
    public void aProtoTypeReturnedAsAStreamIsTheMessage() throws Exception {
        File project = project(PROTO_MODEL);
        Generated generated = run(project);
        assertEquals(0, generated.exitCode);

        String client = found(project, "FileServePortServiceClient.java");
        assertTrue(
                client.contains(String.join(
                        "\n",
                        "        Iterator<FileChunk> response = stub().fetch(request);",
                        "        return response;",
                        "    }")),
                client);
        assertFalse(client.contains("Mapper.of(response"), client);
    }

    /** On a port of another protocol the word is said, and the method still generates. */
    @Test
    public void streamOnAPortThatIsNoProtoPortIsSaidAndNotRefused() throws Exception {
        // Both ports under one "port:": YAML drops the first of two.
        File project = project(MODEL.replace("port:\n", HTTP_MODEL));
        Generated generated = run(project);

        assertEquals(0, generated.exitCode);
        assertTrue(generated.said.contains("FileHttpPortService.download"), generated.said);
        assertTrue(generated.said.contains("is no proto port"), generated.said);
        // The interface compiles: the word is dropped, the type is returned as it is.
        String port = found(project, "FileHttpPortService.java");
        assertFalse(port.contains("stream "), port);
        assertTrue(port.contains("FileChunk download("), port);
    }

    // ------------------------------------------------------------------

    /** What a run wrote on standard output, and what it ended with. */
    private static final class Generated {
        private final int exitCode;
        private final String said;

        Generated(int exitCode, String said) {
            this.exitCode = exitCode;
            this.said = said;
        }
    }

    private File project(String model) throws IOException {
        File project = Files.createTempDirectory("elcore-grpc-stream").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/file");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(new File(dir, "env.yml").toPath(), ENV.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/file-grpc.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    /** The v3 generator in this JVM, with what it said kept rather than printed. */
    private static Generated run(File project) {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3"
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
            System.setProperty("elasticore.language", "java");
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty("elasticore.rules.v3", "true");
            int code = RulesGenRunner.run(new String[0]);
            return new Generated(code, new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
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
        projects.clear();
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
