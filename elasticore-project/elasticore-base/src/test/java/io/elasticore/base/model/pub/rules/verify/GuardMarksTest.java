package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.base.ControllerBaseRules;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What a guard says is what the generated service does: {@code @access} without an operation is the administrator's
 * alone, and a guard written where nothing would read it stops the build rather than being believed.
 */
public class GuardMarksTest {

    private static String entity(String meta, String field, String more) {
        return "entity:\n  Order:\n    meta: entity @root @expose(20) @table(orders)" + meta
                + "\n    fields:\n      orderId: long @id @sequence\n      text: string(20)" + field + "\n" + more;
    }

    private static String value(String meta, String field) {
        return "  Cred:\n    meta: entity @embeddable" + meta + "\n    fields:\n      hint: string(20)" + field + "\n";
    }

    private static String dto(String meta, String field) {
        return "dto:\n  OrderDTO:\n    meta: dto @template(Order)" + meta + "\n    fields:\n      " + field + "\n";
    }

    private static final String COMMANDS = "    commands:\n      ship:\n      export:\n";

    private static GuardedModel of(String mode, String model) throws Exception {
        return new GuardedModel().domain("shop", mode, "", model);
    }

    private static String refused(String model) throws Exception {
        try (GuardedModel m = of("jpa", model)) {
            return m.refused("layered", "java");
        }
    }

    private static String said(String model) throws Exception {
        try (GuardedModel m = of("jpa", model)) {
            return m.generated("layered", "java");
        }
    }

    // ---- @access without an operation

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
    public void aBareAccessIsTheAdministratorsAlone(String architecture, String language, String mode)
            throws Exception {
        String holder = "  Box:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      boxId: long @id @sequence\n      name: string(20)\n      order: Order @ManyToOne\n";
        String bare;
        try (GuardedModel m = of(mode, entity(" @access", "", holder))) {
            String log = m.generated(architecture, language);
            assertTrue(
                    log.contains("Order @access names no operation, so every operation is the administrator's"), log);
            bare = m.file("OrderCoreService");
            assertTrue(bare.contains("AccessPolicy.parse(\"Order\", \"*=admin\", \"ADMIN\")"), bare);
            // Its rows are read by the administrator alone: no other entity's answer carries one.
            assertFalse(m.names("BoxDTO").contains("order"), m.file("BoxDTO"));
        }
        // The same service as the one that says it.
        try (GuardedModel m = of(mode, entity(" @access(*=admin)", "", holder))) {
            String log = m.generated(architecture, language);
            assertFalse(log.contains("names no operation"), log);
            assertEquals(m.file("OrderCoreService").replaceAll("//ecd:.*", ""), bare.replaceAll("//ecd:.*", ""));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {" @access()", " @access( )", " @access(\"\")"})
    public void emptyBracketsNameNoOperationEither(String access) throws Exception {
        try (GuardedModel m = of("jpa", entity(access, "", ""))) {
            m.generated("layered", "java");
            assertTrue(m.file("OrderCoreService").contains("\"*=admin\""), m.file("OrderCoreService"));
        }
    }

    /** The semantic model says who may read, as the service does. */
    @Test
    public void theExportedModelSaysTheSame() throws Exception {
        try (GuardedModel m = of("jpa", entity(" @access", "", ""))) {
            String before = System.getProperty("elasticore.publisher.rules.add");
            try {
                System.setProperty("elasticore.publisher.rules.add", "ossie-export");
                m.generated("layered", "java");
            } finally {
                if (before == null) System.clearProperty("elasticore.publisher.rules.add");
                else System.setProperty("elasticore.publisher.rules.add", before);
            }
            String exported = m.named("semantic_model.yml");
            assertTrue(exported.contains("\"access\": {\"*\": \"admin\"}"), exported);
        }
    }

    // ---- an operation @access does not know

    /** Every name of @expose(methods=...) is an operation of @access, or stops the build and names the one it is. */
    @Test
    public void anEndpointsNameThatIsNoOperationStopsTheBuild() throws Exception {
        List<String> operations = Arrays.asList("read", "create", "update", "delete");
        for (String name : ControllerBaseRules.exposeMethodNames()) {
            String model = entity(" @access(*=user, " + name + "=admin)", "", "");
            if (operations.contains(name)) {
                String log = said(model);
                assertFalse(log.contains("@access(" + name), log);
                continue;
            }
            String governing = name.startsWith("update") ? "update" : name.startsWith("delete") ? "delete" : "read";
            String log = refused(model);
            assertTrue(
                    log.contains("Order @access(" + name + "=admin): " + name + " has no level of its own - the "
                            + governing + " entry governs it"),
                    log);
        }
    }

    /** A move of states: is a command of the CoreService in the layered code too. */
    @ParameterizedTest
    @CsvSource({"layered,jpa", "layered,mybatis", "layered,mongo", "hexagonal,jpa"})
    public void aMoveOfTheLifecycleIsAnOperation(String architecture, String mode) throws Exception {
        String text = entity(" @access(*=user, ship=admin, shipp=admin)", "", "")
                + "      status: string(20)\n    states:\n      status:\n        initial: PLACED\n        ship: PLACED -> SHIPPED\n";
        try (GuardedModel m = of(mode, text)) {
            String log = m.generated(architecture, "java");
            assertFalse(log.contains("ship is no operation"), log);
            assertTrue(log.contains("@access(shipp=admin): shipp is no operation"), log);
            assertTrue(log.contains("Did you mean ship?"), log);
        }
    }

    @Test
    public void aCommandIsAnOperationWhateverItsName() throws Exception {
        try (GuardedModel m = of("jpa", entity(" @access(read=user, ship=user, export=user)", "", COMMANDS))) {
            String log = m.generated("hexagonal", "java");
            assertFalse(log.contains("no operation"), log);
            assertFalse(log.contains("no level of its own"), log);
            assertTrue(m.file("OrderCoreService").contains("accessWrite(entity, \"export\")"));
        }
    }

    @Test
    public void aMisspeltOperationIsSaidWithTheOneMeant() throws Exception {
        String log = said(entity(" @access(*=user, delte=admin)", "", ""));
        assertTrue(log.contains("Order @access(delte=admin): delte is no operation its service asks for"), log);
        assertTrue(log.contains("Did you mean delete?"), log);

        log = said(entity(" @access(*=user, shipp=admin)", "", COMMANDS));
        assertTrue(log.contains("Did you mean ship?"), log);

        // An operation the application asks for itself: said, and nothing guessed.
        log = said(entity(" @access(*=user, approve=admin)", "", ""));
        assertTrue(log.contains("approve is no operation its service asks for"), log);
        assertFalse(log.contains("Did you mean"), log);
        assertTrue(log.contains("holds only where your own code asks for it"), log);

        log = said(entity(" @access(read=user, admin)", "", ""));
        assertTrue(log.contains("Order @access: 'admin' is not operation=level, so nothing reads it"), log);
    }

    @Test
    public void aSecondAccessOnTheLineStopsTheBuild() throws Exception {
        String log = refused(entity(" @access(read=user) @access(delete=admin)", "", ""));
        assertTrue(log.contains("Order: @access is written 2 times, and only the first is read"), log);
    }

    // ---- a guard where no service reads it

    @ParameterizedTest
    @ValueSource(strings = {" @access(none)", " @access(MANAGER)", " @access(update=admin)", " @access"})
    public void aFieldsLevelOtherThanAdminStopsTheBuild(String access) throws Exception {
        String log = refused(entity("", access, ""));
        assertTrue(log.contains("[shop] Order.text: @access("), log);
        assertTrue(log.contains("on a field is read by nothing - a field takes @access(admin)"), log);
        // On the DTO's field as on the entity's.
        log = refused(entity("", "", dto("", "text: string(20)" + access)));
        assertTrue(log.contains("[shop] OrderDTO.text: @access("), log);
    }

    @Test
    public void aGuardInAValueObjectStopsTheBuild() throws Exception {
        String log = refused(entity("", "", value("", " @password")));
        assertTrue(log.contains("[shop] Cred.hint: @password in a value object is stored as sent"), log);
        assertTrue(log.contains("Put the field on the entity that holds it."), log);

        log = refused(entity("", "", value("", " @access(admin)")));
        assertTrue(log.contains("[shop] Cred.hint: @access(admin) in a value object is anyone's to write"), log);

        log = refused(entity("", "", value(" @access(read=user)", "")));
        assertTrue(log.contains("[shop] Cred: @access on a value object is checked by nothing"), log);

        // Write-only is the value object's own to say.
        log = said(entity("", "", value("", " @writeonly")));
        assertFalse(log.contains("value object"), log);
    }

    /** A DTO that carries a value object carries what it refers to, as the entity: not one that keeps something back. */
    @Test
    public void aGuardedRowInAValueObjectStopsTheBuildWhereADtoCarriesIt() throws Exception {
        for (String guarded : new String[] {" @access(read=user)", " @owner(memberId)", ""}) {
            String member = "  Member:\n    meta: entity @root @editable @expose(20)" + guarded
                    + "\n    fields:\n      memberId: long @id @sequence\n      cardNo: string(20)"
                    + (guarded.isEmpty() ? " @writeonly" : "") + "\n";
            String model = entity("", "", value("", "\n      person: Member @ManyToOne") + member);
            try (GuardedModel m = of("jpa", model)) {
                String log = m.refused("hexagonal", "java");
                assertTrue(
                        log.contains("[shop] Cred.person: a DTO carries a value object whole, and with it the Member"),
                        log);
            }
            // The layered JPA code leaves the value object out of the DTO, and a row that keeps nothing back is a row.
            assertFalse(said(model).contains("value object"));
            String open = model.replace(guarded, "").replace(" @writeonly", "");
            try (GuardedModel m = of("jpa", open)) {
                assertFalse(m.generated("hexagonal", "java").contains("value object"));
            }
        }
    }

    /** Also where the value object has the field from a parent. */
    @Test
    public void aGuardAValueObjectInheritsStopsTheBuild() throws Exception {
        String base = "  Base:\n    meta: entity @abstract\n    fields:\n      secret: string(255) @password\n";
        String log = refused(entity("", "", base + value(" @extend(Base)", "")));
        assertTrue(log.contains("[shop] Cred.secret: @password in a value object"), log);
    }

    @Test
    public void aGuardOnTheDtoAloneStopsTheBuild() throws Exception {
        String log = refused(entity("", "", dto("", "text: string(20) @password")));
        assertTrue(
                log.contains("[shop] OrderDTO.text: @password on the DTO alone hides the value and hashes nothing"),
                log);
        assertTrue(log.contains("Write @password on Order.text"), log);

        // Read through a relation: the related row's field is the one to mark.
        String member = "      member: Member @ManyToOne\n"
                + "  Member:\n    meta: entity @root @expose(20)\n    fields:\n"
                + "      memberId: long @id @sequence\n      secret: string(255)\n";
        log = refused(entity("", "", member + dto("", "code: string(255) @password @ref(member.secret)")));
        assertTrue(log.contains("Write @password on member.secret"), log);

        log = refused(entity("", "", dto("", "text: string(20) @access(admin)")));
        assertTrue(log.contains("[shop] OrderDTO.text: @access(admin) on the DTO alone is checked by nothing"), log);

        log = refused(entity("", "", dto(" @access(read=user)", "text: string(20)")));
        assertTrue(log.contains("[shop] OrderDTO: @access on a DTO is checked by nothing"), log);
        assertTrue(log.contains("Write it on Order."), log);
    }

    /** On both sides, or on a value the entity does not store, the DTO's word holds. */
    @Test
    public void aGuardThatHoldsIsNoStop() throws Exception {
        for (String model : new String[] {
            entity("", " @password", dto("", "text: string(20) @password")),
            entity("", " @access(admin)", dto("", "text: string(20) @access(admin)")),
            entity("", " @access(ADMIN)", ""),
            entity("", "", dto("", "again: string(20) @password")),
        }) {
            String log = said(model);
            assertFalse(log.contains("DTO alone"), log);
            assertFalse(log.contains("is read by nothing"), log);
        }
    }

    /** The 2.x-compatible output processes none of these words, and says so once: nothing stops there. */
    @Test
    public void theCompatibleOutputIsAsItWas() throws Exception {
        String model = entity(" @access(read=public, search=user)", " @access(MANAGER)", value("", " @password"));
        try (GuardedModel m = of("jpa", model)) {
            String log = m.compatible();
            assertTrue(log.contains("which the selected rules do not enforce"), log);
            assertFalse(log.contains("has no level of its own"), log);
        }
    }
}
