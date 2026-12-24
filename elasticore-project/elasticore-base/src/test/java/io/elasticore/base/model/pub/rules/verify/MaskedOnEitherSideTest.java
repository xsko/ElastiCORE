package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The runtime's {@code @Mask} of an entity's field holds for the DTO field that stands for it,
 * as {@code @password} and {@code @writeonly} do ({@link WriteOnlyOnEitherSideTest}): one a DTO of the entity declares
 * again for a check of the request. The update's comparison and the derived search see it too. A field that reads the
 * value through a relation shows it as it is, or as its own mask says. {@code @jsonignore} is not carried over, as it would
 * also keep what a request sends from the DTO: the build says that the DTO shows the value.
 */
public class MaskedOnEitherSideTest {

    /** A row of another domain that a save goes on to: its mapper keeps the masked text, as one of the same domain does. */
    @Test
    public void aRowAnotherDomainsSaveGoesOnToKeepsItsText() throws Exception {
        String mask = "    annotations:\n      maskphone: \"@dto:io.elasticore.springboot3.mask.Mask("
                + "io.elasticore.springboot3.mask.MaskType.PHONE)\"\n";
        String holder = "entity:\n  MxHolder:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      holderId: long @id @sequence\n      person: MxPerson @OneToOne%s @dtype(MxPersonDTO)\n";
        String person = "entity:\n  MxPerson:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      personId: long @id @sequence\n      tel: string(20) @env:maskphone\n";
        for (boolean cascades : new boolean[] {true, false}) {
            try (GuardedModel m = new GuardedModel()
                    .domain("mxshop", "jpa", mask, String.format(holder, cascades ? " @cascade(ALL)" : ""))
                    .domain("mxpeople", "jpa", mask, person)) {
                m.generated("layered", "java");
                String mapping = m.mapping("MxpeopleMapper", "MxPersonDTO", "MxPerson");
                assertEquals(cascades, mapping.contains("MaskType.PHONE.apply(to.getTel())"), mapping);
            }
        }
    }

    private static final String MASK = "io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.";

    private static final String CONFIG = "    annotations:\n      maskphone: \"@dto:" + MASK + "PHONE)\"\n";

    private static final String PERSON = String.join(
            "\n",
            "entity:",
            "  MePerson:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      personId: long @id @sequence",
            "      name:     string(50)",
            "      phone:    string(20) @env:maskphone",
            "      note:     string(50) @jsonignore",
            "      told:     string(50) @jsonignore",
            "      copied:   string(50) @jsonignore",
            "      hash:     string(255) @writeonly @jsonignore",
            "      other:    string(20) @env:maskphone",
            "      plain:    string(20) @env:maskphone",
            "      count:    string(20) @env:maskphone",
            "");

    private static final String VISIT = String.join(
            "\n",
            "  MeVisit:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      visitId: long @id @sequence",
            "      person:  MePerson @ManyToOne",
            "");

    private static final String DTOS = String.join(
            "\n",
            "dto:",
            "  MePersonDTO:",
            "    meta: dto @template(MePerson)",
            "    fields:",
            "      phone: string(20)! @length(min=9)",
            "      note:  string(50)! @length(min=2)",
            "      told:  string(50) @writeonly",
            "      hash:  string(100) @length(min=8)",
            "      other: string(20) @dto:" + MASK + "NAME)",
            // A number is no text to mask.
            "      count: int",
            // A search DTO is no answer.
            "  MePersonSrchDTO:",
            "    meta: dto @searchable(entity=MePerson,pageSize=20) @expose",
            "    fields:",
            "      phone: string(20)",
            "      note:  string(50)",
            "");

    private static final String VISIT_DTO = String.join(
            "\n",
            "  MeVisitDTO:",
            "    meta: dto @template(MeVisit)",
            "    fields:",
            "      tel:    string(20) @ref(person.phone)",
            "      hidden: string(50) @ref(person.note)",
            "      masked: string(20) @ref(person.phone) @dto:" + MASK + "PHONE)",
            "      who:    string(50) @ref(person.name)",
            "");

    private static Set<String> set(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }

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
    public void aFieldTheDtoDeclaresAgainIsStillMasked(String architecture, String language, String mode)
            throws Exception {
        boolean kt = "kotlin".equals(language);
        // A single value of another document is not read by MongoDB's search: the visit has no @ref there.
        boolean refs = !"mongo".equals(mode);
        String model = PERSON + (refs ? VISIT : "") + DTOS + (refs ? VISIT_DTO : "");
        try (GuardedModel m = new GuardedModel().domain("meshop", mode, CONFIG, model)) {
            String log = m.generated(architecture, language);
            assertEquals(set("phone", "plain"), m.annotated("MePersonDTO", "MaskType.PHONE"), m.file("MePersonDTO"));
            assertEquals(set("other"), m.annotated("MePersonDTO", "MaskType.NAME"), m.file("MePersonDTO"));

            // A required field the DTO asks for again has to arrive: shown, and said.
            assertEquals(set("copied"), m.annotated("MePersonDTO", "@JsonIgnore"), m.file("MePersonDTO"));
            assertTrue(m.annotated("MePersonDTO", "@NotNull").contains("note"), m.file("MePersonDTO"));
            assertTrue(
                    log.contains("MePersonDTO.note shows a value MePerson.note leaves out of the JSON (@jsonignore)"),
                    log);
            assertFalse(log.contains("MePersonDTO.told shows a value"), log);
            // Hidden by a mark that is carried over.
            assertFalse(log.contains("MePersonDTO.hash shows a value"), log);
            assertFalse(log.contains("MePersonDTO.phone shows a value"), log);

            // The update keeps what comes back as shown.
            String service = m.file("MePersonCoreService");
            for (String kept : new String[] {
                kt ? "entity.phone?.let" : "MaskType.PHONE.apply(entity.getPhone()).equals(dto.getPhone())",
                kt ? "entity.other?.let" : "MaskType.NAME.apply(entity.getOther()).equals(dto.getOther())"
            }) {
                assertTrue(service.contains(kept), service);
            }

            // And the search takes the whole value, on a request nothing is masked in.
            String search = m.file("MePersonSrchDTO");
            assertTrue(search.contains("Use 'like' if value has %, else 'equal' field:note"), search);
            for (String whole : new String[] {"phone", "copied", "plain"}) {
                assertTrue(search.contains("Field equals value. field:" + whole), search);
            }
            assertFalse(search.contains("MaskType"), search);
            assertFalse(search.contains("JsonIgnore"), search);

            if (!refs) return;
            // Another entity's DTO that names the value says itself how it shows it.
            assertEquals(set("masked"), m.annotated("MeVisitDTO", "MaskType.PHONE"), m.file("MeVisitDTO"));
            assertEquals(set(), m.annotated("MeVisitDTO", "@JsonIgnore"), m.file("MeVisitDTO"));
            // One it masks is written back through the relation, where the mapper does, unless it is the text shown.
            String back = m.mapping("MeshopMapper", "MeVisitDTO", "MeVisit");
            for (String line : back.split("\n")) {
                if (line.contains("if(hasValue(from." + (kt ? "masked)" : "getMasked())"))) {
                    assertTrue(line.contains("MaskType.PHONE.apply("), line);
                }
                if (line.contains("if(hasValue(from." + (kt ? "tel)" : "getTel())"))) {
                    assertFalse(line.contains("apply("), line);
                }
            }
            assertEquals("layered".equals(architecture), back.contains("MaskType.PHONE.apply("), back);
        }
    }

    /** The mask is taken over with its options and scope, and the update asks it what it showed. */
    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "hexagonal,kotlin,jpa", "layered,java,mybatis", "hexagonal,java,mongo"})
    public void aMaskIsTakenOverWithItsOptions(String architecture, String language, String mode) throws Exception {
        String options = "head = 3, tail = 2, scope = io.elasticore.springboot3.mask.MaskScope.LIST";
        String config =
                "    annotations:\n      maskphone: \"@dto:io.elasticore.springboot3.mask.Mask(" + options + ")\"\n";
        try (GuardedModel m = new GuardedModel().domain("meshop", mode, config, PERSON + DTOS)) {
            m.generated(architecture, language);
            assertEquals(set("phone", "plain"), m.annotated("MePersonDTO", "Mask(" + options), m.file("MePersonDTO"));
            assertEquals(set("other"), m.annotated("MePersonDTO", "MaskType.NAME"), m.file("MePersonDTO"));
            assertTrue(
                    m.file("MePersonCoreService").contains("Masks.of(dto.")
                            && m.file("MePersonCoreService").contains("\"phone\")"),
                    m.file("MePersonCoreService"));
        }
    }

    /** The 2.x-compatible output reads each side by itself, as 2.x. */
    @Test
    public void theCompatibleOutputIsAsItWas() throws Exception {
        try (GuardedModel m = new GuardedModel().domain("meshop", "jpa", CONFIG, PERSON + VISIT + DTOS + VISIT_DTO)) {
            m.compatible();
            assertEquals(set("plain"), m.annotated("MePersonDTO", "MaskType.PHONE"), m.file("MePersonDTO"));
            assertFalse(m.file("MeshopMapper").contains("MaskType"), m.file("MeshopMapper"));
        }
    }
}
