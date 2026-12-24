package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A field the service guards - {@code @password}, {@code @access(admin)}, the {@code @owner} - that the entity's DTO
 * takes out ({@code password: --}): the service has no property of the DTO to check, and the code compiles. Inherited
 * through {@code @extend} or declared by the entity. An owner is claimed on the row instead.
 */
public class LeftOutOfTheDtoTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  LoLogin:",
            "    meta: entity @abstract",
            "    fields:",
            "      password: string(255)! @password",
            "      role:     string(20) @access(admin)",
            "      boss:     long",
            "  LoClerk:",
            "    meta: entity @root @editable @expose(20) @extend(LoLogin) @owner(boss) @access(read=owner, create=public, update=owner)",
            "    fields:",
            "      clerkId: long @id @sequence",
            "      name:    string(50)!",
            "  LoOwn:",
            "    meta: entity @root @editable @expose(20) @owner(boss) @access(read=user, create=public, update=owner)",
            "    fields:",
            "      ownId:  long @id @sequence",
            "      name:   string(50)!",
            "      secret: string(255) @password",
            "      level:  string(20) @access(admin)",
            "      boss:   long",
            "  LoStaff:",
            "    meta: entity @root @editable @expose(20) @owner(staffId) @access(read=owner, create=public, update=owner) @signin(refresh=password)",
            "    fields:",
            "      staffId: long @id @sequence",
            "      email:   string(100)! @login @unique",
            "      secret:  string(255)! @password @default(\"start-1234\")",
            "      role:    string(20) @access(admin) @default(\"USER\")",
            "dto:",
            "  LoClerkDTO:",
            "    meta: dto @template(LoClerk)",
            "    fields:",
            "      password: --",
            "      role: --",
            "      boss: --",
            "  LoOwnDTO:",
            "    meta: dto @template(LoOwn)",
            "    fields:",
            "      secret: --",
            "      level: --",
            "      boss: --",
            "  LoStaffDTO:",
            "    meta: dto @template(LoStaff)",
            "    fields:",
            "      secret: --",
            "      role: --",
            "");

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "ddd,java,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,java,mybatis",
        "layered,java,mongo",
        "layered,kotlin,mybatis",
        "hexagonal,kotlin,mybatis",
        "ddd,java,mongo",
        "hexagonal,java,mongo",
        "hexagonal,kotlin,mongo",
        "layered,kotlin,mongo"
    })
    public void theServiceAsksNothingOfAPropertyTheDtoDoesNotHave(String architecture, String language, String mode)
            throws Exception {
        boolean kt = "kotlin".equals(language);
        try (GuardedModel m = new GuardedModel().domain("loshop", mode, "", MODEL)) {
            String log = m.generated(architecture, language);
            for (String entity : new String[] {"LoClerk", "LoOwn", "LoStaff"}) {
                String service = m.file(entity + "CoreService");
                Set<String> unknown = GuardedModel.used(service, "dto", kt);
                unknown.removeAll(m.names(entity + "DTO"));
                assertEquals(Collections.emptySet(), unknown, service);
            }
            // The row is still its maker's: claimed on it, as a @readonly owner is.
            for (String entity : new String[] {"LoClerk", "LoOwn"}) {
                assertTrue(
                        m.file(entity + "CoreService").contains("claimOwner(entity)"), m.file(entity + "CoreService"));
            }
            // A password the row starts with is no more kept as written than one a request sends.
            String staff = m.file("LoStaffCoreService");
            assertTrue(
                    staff.contains(
                            kt
                                    ? "entity.secret?.let { entity.secret = passwordHasher.hash(it) }"
                                    : "if (entity.getSecret() != null) entity.setSecret(passwordHasher.hash(entity.getSecret()));"),
                    staff);
            assertTrue(staff.contains("passwordHasher.matches(password, "), staff);
            // What the sign-in answers has no role to put in the session, and the build says so.
            Set<String> read = GuardedModel.used(m.file("LoStaffController"), "signedIn", kt);
            assertFalse(read.contains("role"), m.file("LoStaffController"));
            assertTrue(log.contains("LoStaff: role is left out of LoStaffDTO, which the sign-in answers"), log);
        }
    }

    /** The contract tests sign nobody in with a role the session does not get. */
    @Test
    public void theContractTestsSendNoRoleTheDtoDoesNotHave() throws Exception {
        String model = MODEL.replace("      secret: --\n      role: --\n", "      role: --\n");
        try (GuardedModel m = new GuardedModel().domain("loshop", "jpa", "    testCode: contract\n", model)) {
            m.generated("layered", "java");
            String support = m.file("LoshopContractSupport");
            assertTrue(support.contains("\"secret\""), support);
            assertFalse(support.contains("principal.put(\"role\""), support);
        }
    }

    /** A DTO that has the fields is asked as before. */
    @Test
    public void whatTheDtoHasIsGuarded() throws Exception {
        try (GuardedModel m =
                new GuardedModel().domain("loshop", "jpa", "", MODEL.substring(0, MODEL.indexOf("dto:\n")))) {
            String log = m.generated("layered", "java");
            assertTrue(GuardedModel.used(m.file("LoClerkCoreService"), "dto", false)
                    .containsAll(java.util.Arrays.asList("password", "role", "boss")));
            assertTrue(GuardedModel.used(m.file("LoOwnCoreService"), "dto", false)
                    .containsAll(java.util.Arrays.asList("secret", "level", "boss")));
            assertFalse(m.file("LoClerkCoreService").contains("claimOwner"), m.file("LoClerkCoreService"));
            assertTrue(GuardedModel.used(m.file("LoStaffController"), "signedIn", false)
                    .contains("role"));
            assertFalse(log.contains("is left out of"), log);
        }
    }
}
