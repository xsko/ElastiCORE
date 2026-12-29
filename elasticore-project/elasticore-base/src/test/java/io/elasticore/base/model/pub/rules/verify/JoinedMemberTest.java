package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A row held as one and joined on a field of its holder, a row of another domain nobody writes a repository for, and what
 * a row keeps of an update by condition.
 */
public class JoinedMemberTest {

    private static final String ROOT = "    meta: entity @root @editable @expose(20)%s\n    fields:\n";

    private static String guest(String join) {
        return "entity:\n  Card:\n    meta: entity @dto @editable\n    fields:\n"
                + "      cardId: long @id @sequence\n      text: string(20)\n"
                + "  Guest:\n" + String.format(ROOT, "")
                + "      guestId: long @id @sequence\n      name: string(20)\n      cardId: long\n"
                + "      card: Card @OneToOne @cascade(ALL)" + join + "\n";
    }

    /** The field it is joined on is no request's to write, so a new row would be stored with nothing pointing at it. */
    @ParameterizedTest
    @CsvSource({"ddd,java,jpa", "hexagonal,java,jpa", "hexagonal,kotlin,jpa", "hexagonal,java,mybatis"})
    public void aNewRowIsWrittenOnlyWhereItsHolderPointsAtIt(String architecture, String language, String mode)
            throws Exception {
        boolean kt = "kotlin".equals(language);
        String read = kt ? "from.card" : "from.getCard()";
        String there = " && " + (kt ? "to.card" : "to.getCard()") + " != null){";
        try (GuardedModel m = new GuardedModel().domain("shop", mode, "", guest(" @joinBy(cardId)"))) {
            String said = m.generated(architecture, language);
            String mapping = m.mapping("ShopMapper", "GuestDTO", "Guest");
            assertTrue(mapping.contains("if(hasValue(" + read + ")" + there), mapping);
            assertFalse(mapping.contains("if(hasValue(" + read + ")){"), mapping);
            assertTrue(said.contains("A new row sent as it is now is not stored"), said);
        }
        try (GuardedModel m = new GuardedModel()
                .domain("shop", mode, "", guest("").replace("      cardId: long\n      card:", "      card:"))) {
            m.generated(architecture, language);
            String mapping = m.mapping("ShopMapper", "GuestDTO", "Guest");
            assertTrue(mapping.contains("if(hasValue(" + read + ")){"), mapping);
            assertFalse(mapping.contains(there), mapping);
        }
    }

    private static final String SALE = "entity:\n  Sale:\n" + String.format(ROOT, "")
            + "      saleId: long @id @sequence\n      place: Place @OneToOne @cascade(ALL)\n";

    private static String place(String meta) {
        return "entity:\n  Place:\n    meta: entity" + meta
                + "\n    fields:\n      placeId: long @id @sequence\n      city: string(20)\n";
    }

    /** The helper names the repositories of the other domain that are written, and no other. */
    @ParameterizedTest
    @CsvSource({"layered,java", "ddd,java", "layered,kotlin", "hexagonal,kotlin"})
    public void aRepositoryNobodyWritesIsNotNamed(String architecture, String language) throws Exception {
        for (String meta : new String[] {" @dto", " @dto @repository", " @dto @service", " @dto @expose(20)"}) {
            try (GuardedModel m =
                    new GuardedModel().domain("crm", "jpa", "", place(meta)).domain("shop", "jpa", "", SALE)) {
                m.generated(architecture, language);
                String helper = m.file("ShopRepositoryHelper");
                assertEquals(!" @dto".equals(meta), helper.contains("PlaceRepository"), meta + "\n" + helper);
                assertTrue(helper.contains("SaleRepository"), helper);
            }
        }
    }

    /** 2.x writes one for every entity with a key, so its helper has it as before. */
    @Test
    public void theHelperOfTwoXIsWhatItWas() throws Exception {
        try (GuardedModel m =
                new GuardedModel().domain("crm", "jpa", "", place(" @dto")).domain("shop", "jpa", "", SALE)) {
            m.compatible();
            String helper = m.file("ShopRepositoryHelper");
            assertTrue(helper.contains("PlaceRepository"), helper);
        }
    }

    private static String staff(String mark) {
        return "entity:\n  Staff:\n" + String.format(ROOT, "")
                + "      staffId: long @id @sequence\n      name: string(20) @search(eq)\n"
                + "      grade: string(20) @access(admin)" + mark + "\n";
    }

    /** Each row of an update by condition keeps its own value; a field without @forceupdate needs nothing for it. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "layered,kotlin,mybatis",
        "hexagonal,java,mybatis",
        "hexagonal,kotlin,mybatis",
        "layered,java,mongo",
        "layered,kotlin,mongo",
        "hexagonal,java,mongo",
        "hexagonal,kotlin,mongo"
    })
    public void eachRowOfAnUpdateByConditionKeepsItsOwn(String architecture, String language, String mode)
            throws Exception {
        boolean kt = "kotlin".equals(language);
        String call = "accessUpdateEach(entity, dto)";
        try (GuardedModel m = new GuardedModel().domain("shop", mode, "", staff(" @forceupdate"))) {
            m.generated(architecture, language);
            String service = m.file("StaffCoreService");
            int at = service.indexOf(call);
            assertTrue(at > 0, service);
            // In the loop, before the DTO is read for the row.
            int mapping = service.indexOf("ShopMapper.mapping(", at);
            assertTrue(mapping > at, service);
            assertFalse(service.substring(at, mapping).contains("}\n    }"), service);
            assertTrue(service.lastIndexOf(kt ? "for (entity in " : "for (Staff entity", at) > 0, service);
            String each = service.substring(service.indexOf(kt ? "fun accessUpdateEach(" : "void accessUpdateEach("));
            assertTrue(each.contains(kt ? "dto.grade = entity.grade" : "dto.setGrade(entity.getGrade());"), each);
        }
        try (GuardedModel m = new GuardedModel().domain("shop", mode, "", staff(""))) {
            m.generated(architecture, language);
            assertFalse(m.file("StaffCoreService").contains("accessUpdateEach"));
        }
    }

    /** The key of a relation that says it is kept as well. */
    @Test
    public void theKeyOfARelationIsKeptToo() throws Exception {
        String model = staff("")
                        .replace(
                                "grade: string(20) @access(admin)", "boss: Boss @ManyToOne @access(admin) @forceupdate")
                + "  Boss:\n" + String.format(ROOT, "") + "      bossId: long @id @sequence\n";
        try (GuardedModel m = new GuardedModel().domain("shop", "jpa", "", model)) {
            m.generated("layered", "java");
            String service = m.file("StaffCoreService");
            String each = service.substring(service.indexOf("void accessUpdateEach("));
            assertTrue(
                    each.substring(0, each.indexOf("\n    }"))
                            .contains(
                                    "dto.setBossBossId(entity.getBoss() == null ? null : entity.getBoss().getBossId());"),
                    each);
        }
    }
}
