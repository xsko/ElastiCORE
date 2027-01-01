package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@code @repository} under {@code mode: mybatis} (issue 359): the mapper, its XML and the helper's getter, and no more. */
public class MyBatisRepositoryOnlyTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Credential:",
            "    meta: entity @repository",
            "    fields:",
            "      userId: string(20) @id",
            "      secret: string(255)!",
            "  Secret:",
            "    meta: entity @repository",
            "    fields:",
            "      secretId: string(20) @id @genid",
            "      phone: string(20) @encrypt(digits) @s(eq)",
            "      madeAt: datetime @jpa:CreatedDate",
            "      changedBy: string(20) @jpa:LastModifiedBy",
            "  Plain:",
            "    meta: entity",
            "    fields:",
            "      plainId: long @id",
            "  Order:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      orderId: long @id @sequence",
            "      lines: List<Line> @OneToMany(mappedBy=\"order\")",
            "  Line:",
            "    meta: entity @aggregate(Order) @dto",
            "    fields:",
            "      lineId: long @id @sequence",
            "      order: Order @ManyToOne",
            "");

    private static final String[][] MODES = {
        {"layered", "java"}, {"ddd", "java"}, {"hexagonal", "java"},
        {"layered", "kotlin"}, {"ddd", "kotlin"}, {"hexagonal", "kotlin"}
    };

    @Test
    @DisplayName("in every architecture and language: a mapper, its XML and the getter, no service, search or API")
    public void aMapperAndNothingElse() throws Exception {
        for (String[] m : MODES) {
            String at = m[0] + " " + m[1];
            try (GeneratedProject p = GeneratedProject.ok(m[0], m[1], "mybatis", "", MODEL)) {
                assertFalse(p.log.contains("is not written under mode: mybatis"), at + "\n" + p.log);
                String mapper = p.file("CredentialRepository");
                assertNotNull(mapper, at);
                assertTrue(mapper.contains("MyBatis mapper of Credential (@repository): your own code reads"), mapper);
                assertFalse(mapper.contains("with the entity that holds them"), mapper);
                assertFalse(mapper.contains("It writes the row as it is"), mapper);
                assertFalse(mapper.contains("findBySearch") || mapper.contains("${"), mapper);
                for (String method :
                        new String[] {"findById", "findAll", "insert", "update", "deleteById", "countById"})
                    assertTrue(mapper.contains(method + "("), at + " " + method + "\n" + mapper);
                String xml = resource(p, "CredentialRepository.xml");
                assertTrue(xml.contains("INSERT INTO"), xml);
                assertFalse(xml.contains("findBySearch"), xml);
                String helper = p.file("CrmRepositoryHelper");
                assertTrue(helper.contains("CredentialRepository"), at + "\n" + helper);
                assertTrue(helper.contains("SecretRepository"), at + "\n" + helper);
                assertFalse(helper.contains("PlainRepository"), at + "\n" + helper);
                for (String none : new String[] {
                    "CredentialCoreService",
                    "CredentialService",
                    "CredentialController",
                    "CredentialSrchDTO",
                    "CredentialKeyDTO",
                    "CredentialDTO",
                    "CredentialQueryPort",
                    "CredentialRepositoryPort",
                    "PlainRepository"
                }) assertNull(p.file(none), at + " " + none);
                // A member keeps what it had: its rows are its root's.
                assertTrue(p.file("LineRepository").contains("Line, which has no service of its own: its\n"), at);
            }
        }
    }

    @Test
    @DisplayName("the mapper says what the code that writes the row sets, which no service does here")
    public void theMapperSaysWhatItDoesNotSet() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", language, "mybatis", "", MODEL)) {
                String mapper = p.file("SecretRepository");
                assertTrue(
                        mapper.contains(
                                " * It writes the row as it is. Your code sets secretId, madeAt, changedBy before an insert or an\n"
                                        + " * update, and calls indexEncrypted().\n"),
                        mapper);
            }
        }
    }

    @Test
    @DisplayName("a member of an aggregate under ddd has none, and the build says so")
    public void aMemberIsItsRoots() throws Exception {
        String member = MODEL.replace("@aggregate(Order) @dto", "@aggregate(Order) @dto @repository")
                .replace("      lines: List<Line> @OneToMany(mappedBy=\"order\")\n", "");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "mybatis", "", member)) {
            assertNull(p.file("LineRepository"));
            assertFalse(p.file("CrmRepositoryHelper").contains("LineRepository"));
            assertTrue(p.log.contains("[Line] @repository gives a member of an aggregate no mapper"), p.log);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", member)) {
            assertNotNull(p.file("LineRepository"));
            assertTrue(p.file("CrmRepositoryHelper").contains("LineRepository"));
        }
    }

    @Test
    @DisplayName("the TypeScript client has nothing of it")
    public void noTypeScript() throws Exception {
        try (GeneratedProject p = GeneratedProject.typescript("layered", "mybatis", MODEL)) {
            assertNotNull(p.file("OrderApi"));
            for (String none : new String[] {"CredentialDTO", "CredentialKeyDTO", "CredentialSrchDTO", "CredentialApi"})
                assertNull(p.file(none), none);
        }
    }

    private static String resource(GeneratedProject p, String name) throws Exception {
        try (Stream<Path> all = Files.walk(p.project.toPath())) {
            List<Path> found =
                    all.filter(f -> f.getFileName().toString().equals(name)).collect(Collectors.toList());
            assertEquals(1, found.size(), name + " " + found);
            return new String(Files.readAllBytes(found.get(0)), StandardCharsets.UTF_8);
        }
    }
}
