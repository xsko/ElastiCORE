package io.elasticore.base.model.pub.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.extract.FileBasedSourceFileAccessFactory;
import io.elasticore.base.extract.ModelExtractor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The 2.x generator with mode: mongo. It shares the publishers of the DTOs, the search DTOs and the mapper with mode: jpa,
 * and no reference project holds its output.
 */
public class TwoXMongoTest {

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  NoteState:",
            "    fields:",
            "      code: string(10)",
            "    enum:",
            "      OPEN: open",
            "      DONE: done",
            "entity:",
            "  NoteAudit:",
            "    meta: entity @abstract",
            "    fields:",
            "      createdBy: string(50)",
            "      createDate: datetime",
            "  Place:",
            "    meta: entity @embeddable",
            "    fields:",
            "      city: string(40)",
            "      zip: string(10)",
            "  Writer:",
            "    meta: entity @expose",
            "    fields:",
            "      writerId: string @id",
            "      name: string(40)! @search(like)",
            "  Note:",
            "    meta: entity @expose @extend(NoteAudit)",
            "    fields:",
            "      noteId: string @id",
            "      title: string(100)! @search(like)",
            "      state: NoteState @search",
            "      due: date @search(between)",
            "      price: decimal(10.2)",
            "      place: Place @Embedded",
            "      writer: Writer @ManyToOne",
            "");

    @Test
    public void theDocumentsAndWhatServesThemAreWritten(@TempDir Path project) throws Exception {
        TreeMap<String, String> files = generate(project);
        assertEquals(
                String.join(
                        "\n",
                        "controller/NoteController.java",
                        "controller/WriterController.java",
                        "dto/MemoMapper.java",
                        "dto/NoteDTO.java",
                        "dto/NoteKeyDTO.java",
                        "dto/NoteSrchDTO.java",
                        "dto/PageableObject.java",
                        "dto/SortableObject.java",
                        "dto/WriterDTO.java",
                        "dto/WriterKeyDTO.java",
                        "dto/WriterSrchDTO.java",
                        "entity/Note.java",
                        "entity/NoteAudit.java",
                        "entity/Place.java",
                        "entity/Writer.java",
                        "enums/NoteState.java",
                        "repository/MemoRepositoryHelper.java",
                        "repository/NoteRepository.java",
                        "repository/WriterRepository.java",
                        "service/NoteCoreService.java",
                        "service/WriterCoreService.java"),
                String.join("\n", files.keySet()));
        for (String name : files.keySet()) assertFalse(files.get(name).contains("${"), name + "\n" + files.get(name));

        holds(
                files.get("entity/Note.java"),
                "@org.springframework.data.mongodb.core.mapping.Document(collection =\"Note\")",
                "class Note extends NoteAudit",
                "@Id\n\tprivate String noteId;",
                "private NoteState state;",
                "@Embedded\n\tprivate Place place;",
                "private Writer writer;");
        assertFalse(files.get("entity/Note.java").contains("@Entity"), files.get("entity/Note.java"));
        holds(
                files.get("repository/NoteRepository.java"),
                "interface NoteRepository extends MongoRepository<Note,String>");

        // The search DTO searches every field of an @expose entity, those of the @extend parent among them.
        holds(
                files.get("dto/NoteSrchDTO.java"),
                "private NoteState state;",
                "private String writerWriterId;",
                "private java.time.LocalDate dueFrom;",
                "private java.time.LocalDate dueTo;",
                "private String createdBy;",
                "private java.time.LocalDateTime createDateFrom;");
        holds(
                files.get("dto/MemoMapper.java"),
                "NoteState state = searchDTO.getState();",
                "sp = sp.and((r,q,c) -> c.equal(r.get(\"state\"),state));",
                "c.equal(r.get(\"writer\").get(\"writerId\"),writerWriterId)",
                "c.like(r.get(\"title\"),\"%\" +trim(title)+ \"%\")",
                "sp=setSpec(sp, \"createdBy\", searchDTO.getCreatedBy());");
        holds(
                files.get("service/NoteCoreService.java"),
                "helper.getNote().findById(id).map(MemoMapper::toDTO)",
                "helper.getWriter().findById(dto.getWriterWriterId())",
                "MemoMapper.mapping(dto, entity, true);",
                "helper.getNote().deleteById(id);");
    }

    private static void holds(String text, String... parts) {
        for (String part : parts) assertTrue(text.contains(part), part + "\n" + text);
    }

    /** The generated files, each under its path below the domain's package, without the first line's stamp. */
    private static TreeMap<String, String> generate(Path project) throws Exception {
        Path dir = project.resolve("src/main/resources/blueprint/memo");
        Files.createDirectories(dir.resolve("model"));
        String env = String.join(
                "\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: memo",
                "    framework: springboot",
                "    mode: mongo",
                "    j2ee: jakarta",
                "  namespace:",
                "    entity: com.acme.memo.entity",
                "    enumeration: com.acme.memo.enums",
                "    dto: com.acme.memo.dto",
                "    repository: com.acme.memo.repository",
                "    service: com.acme.memo.service",
                "    control: com.acme.memo.controller",
                "");
        Files.write(dir.resolve("env.yml"), env.getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("model/model.yml"), MODEL.getBytes(StandardCharsets.UTF_8));
        Path src = project.resolve("src/main/java");
        Files.createDirectories(src);

        // The generator writes under the working directory unless told the project: told both ways here.
        String basePath = System.getProperty("elasticore.base.path");
        System.setProperty("elasticore.base.path", project.toAbsolutePath().toString());
        Object[] context = AutoSearchTest.ModelContexts.save();
        try {
            new ModelExtractor(project.resolve("src/main/resources/blueprint")
                            .toAbsolutePath()
                            .toString())
                    .extract(new FileBasedSourceFileAccessFactory(
                            src.toAbsolutePath().toString()));
        } finally {
            AutoSearchTest.ModelContexts.restore(context);
            if (basePath == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", basePath);
        }

        TreeMap<String, String> files = new TreeMap<>();
        try (Stream<Path> all = Files.walk(src)) {
            for (Path file : all.filter(Files::isRegularFile).collect(Collectors.toList())) {
                String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
                files.put(
                        src.resolve("com/acme/memo").relativize(file).toString().replace('\\', '/'),
                        text.startsWith("//ecd:") ? text.substring(text.indexOf('\n') + 1) : text);
            }
        }
        return files;
    }
}
