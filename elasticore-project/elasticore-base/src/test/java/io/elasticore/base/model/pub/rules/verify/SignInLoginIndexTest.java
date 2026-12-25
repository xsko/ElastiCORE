package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The unique index of the login of a {@code @signin} entity, its own or one of an {@code @abstract} class. */
class SignInLoginIndexTest {

    private static final String MEMBER = String.join(
            "\n",
            "entity:",
            "  Login:",
            "    meta: entity @abstract",
            "    fields:",
            "      %s: string(80)! @login%s",
            "      secret: string(200)! @password",
            "      code: string(9) @unique",
            "  Member:",
            "    meta: entity @root @editable @expose(20) @extend(Login) @signin @owner(memberId) @index(name=ix_name, columnList=\"name\")"
                    + " @access(read=owner, create=public, update=owner, delete=admin)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      name: string(9)",
            "");

    @ParameterizedTest
    @ValueSource(strings = {"layered", "hexagonal"})
    void theLoginIsUniqueOverMyBatis(String architecture) throws Exception {
        for (String unique : new String[] {"", " @unique"}) {
            try (GeneratedProject p = GeneratedProject.ok(
                    architecture, "java", "mybatis", "", String.format(MEMBER, "loginName", unique))) {
                List<String> indexes = p.lines("crm-schema.sql", "CREATE UNIQUE INDEX");
                assertEquals(2, indexes.size(), indexes.toString());
                assertTrue(
                        indexes.toString().contains("uk_member_login_name ON member (login_name)"), indexes.toString());
            }
        }
        // Not that of an entity nobody signs in with.
        try (GeneratedProject p = GeneratedProject.ok(
                architecture,
                "java",
                "mybatis",
                "",
                String.format(MEMBER, "mail", "").replace("@signin ", ""))) {
            assertEquals(1, p.lines("crm-schema.sql", "CREATE UNIQUE INDEX").size());
        }
    }

    /**
     * An index nobody asked for would keep the application from starting while two documents share a login. The build says
     * what to write, and the model's own @unique is the index.
     */
    @Test
    void overMongoDbTheModelAsksForTheIndex() throws Exception {
        String said = "Member: MongoDB has no unique index for the login mail";
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "mongo", "", String.format(MEMBER, "mail", ""))) {
            assertFalse(p.file("Member").contains("uk_member_mail"), p.file("Member"));
            assertFalse(p.file("Login").contains("@Indexed"), p.file("Login"));
            assertTrue(p.log.contains(said), p.log);
            assertTrue(
                    p.log.contains("db.member.aggregate([{$group:{_id:\"$mail\",n:{$sum:1}}},{$match:{n:{$gt:1}}}])"),
                    p.log);
        }
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "mongo", "", String.format(MEMBER, "mail", " @unique"))) {
            assertTrue(
                    p.file("Member")
                            .contains("name = \"uk_member_mail\", def = \"{'mail': 1}\", unique = true, sparse = true"),
                    p.file("Member"));
            assertFalse(p.log.contains(said), p.log);
        }
        // The other stores have it in their schema, and nothing to say.
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "mybatis", "", String.format(MEMBER, "mail", ""))) {
            assertFalse(p.log.contains("MongoDB"), p.log);
        }
    }

    /** Looked for before the row is written, on a create and where an update changes it: the index is for two at once. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "hexagonal,java,mybatis",
        "layered,java,mongo",
        "layered,kotlin,jpa",
        "hexagonal,kotlin,mybatis"
    })
    void aTakenLoginIsRefusedBeforeTheInsert(String architecture, String language, String mode) throws Exception {
        try (GeneratedProject p =
                GeneratedProject.ok(architecture, language, mode, "", String.format(MEMBER, "mail", ""))) {
            String service = p.file("MemberCoreService");
            boolean java = "java".equals(language);
            assertTrue(
                    service.contains(java ? "    loginIsFree(dto.getMail());" : "    loginIsFree(dto.mail)"), service);
            assertTrue(
                    service.contains(
                            java
                                    ? "if (dto.getMail() != null && !dto.getMail().equals(entity.getMail())) loginIsFree(dto.getMail());"
                                    : "if (dto.mail != entity.mail) loginIsFree(dto.mail)"),
                    service);
            assertTrue(service.contains("DuplicateKeyException(\"A Member with this mail exists already\")"), service);
            assertTrue(service.contains("jpa".equals(mode) ? ".findAll(" : ".findAllByLogin(mail)"), service);
        }
        // Without a sign-in a login is as unique as the model says.
        try (GeneratedProject p = GeneratedProject.ok(
                architecture,
                language,
                mode,
                "",
                String.format(MEMBER, "mail", "").replace("@signin ", ""))) {
            assertFalse(p.file("MemberCoreService").contains("loginIsFree"), p.file("MemberCoreService"));
        }
    }
}
