package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A DTO declared by hand under the name of the one its entity makes, without saying of what it is (issue 624). It wins
 * over the entity's and has the fields it declares; it was then tied to no entity, so the mapper had nothing for it, no
 * key DTO was written, and a search DTO could not be searched by.
 */
public class DeclaredDtoTest {

    private static final String[][] MODES = {
        {"layered", "java", "jpa"},
        {"ddd", "java", "jpa"},
        {"hexagonal", "java", "mybatis"},
        {"layered", "kotlin", "jpa"},
        {"layered", "kotlin", "mybatis"}
    };

    private static final String FIELDS = "      zipCode: string(6)\n      addr: string(200)\n";

    private static final String VALUE =
            "entity:\n  Delivery:\n    meta: entity @embeddable @dto\n    fields:\n" + FIELDS
                    + "      kept: string(20)\n  Purchase:\n    meta: entity @expose\n    fields:\n"
                    + "      purchaseId: long @id @sequence\n"
                    + "      delivery: Delivery @dtype(DeliveryDTO) @Embedded(prefix=dlv)\n";

    private static String root(String meta) {
        return "entity:\n  Delivery:\n    meta: entity " + meta
                + "\n    fields:\n      deliveryId: long @id @sequence\n" + FIELDS + "      kept: string(20)\n";
    }

    private static String dto(String name, String meta, String fields) {
        return "dto:\n  " + name + ":\n    meta: dto" + meta + "\n    fields:\n" + fields;
    }

    private static boolean maps(GeneratedProject p, String language, String from, String to) throws Exception {
        String mapper = p.file("CrmMapper");
        return mapper.contains("kotlin".equals(language) ? "from: " + from : "(" + from + " from")
                && mapper.contains(to);
    }

    @Test
    @DisplayName("a value object is mapped to and from the DTO declared for it")
    public void aValueObject() throws Exception {
        for (String[] m : MODES) {
            try (GeneratedProject p =
                    GeneratedProject.ok(m[0], m[1], m[2], "", VALUE + dto("DeliveryDTO", "", FIELDS))) {
                assertTrue(maps(p, m[1], "Delivery", "DeliveryDTO"), String.join(" ", m));
                assertTrue(maps(p, m[1], "DeliveryDTO", "Delivery"), String.join(" ", m));
                assertFalse(p.file("DeliveryDTO").contains("kept"), "the DTO has the fields it declares");
            }
        }
    }

    @Test
    @DisplayName("an entity's service has the mapper methods and the key DTO it uses")
    public void anEntity() throws Exception {
        for (String[] m : MODES) {
            for (String meta : new String[] {"@expose", "@dto"}) {
                String model = root(meta) + dto("DeliveryDTO", "", "      deliveryId: long @id\n" + FIELDS);
                try (GeneratedProject p = GeneratedProject.ok(m[0], m[1], m[2], "", model)) {
                    String at = meta + " " + String.join(" ", m);
                    assertTrue(maps(p, m[1], "Delivery", "DeliveryDTO"), at);
                    assertNotNull(p.file("DeliveryKeyDTO"), at);
                    assertFalse(p.file("DeliveryDTO").contains("kept"), at);
                }
            }
        }
    }

    @Test
    @DisplayName("a search DTO declared without @searchable is what the service searches by")
    public void aSearch() throws Exception {
        String fields = FIELDS.replace("string(6)", "string(6) @search(eq)");
        for (String[] m : MODES) {
            try (GeneratedProject p =
                    GeneratedProject.ok(m[0], m[1], m[2], "", root("@expose") + dto("DeliverySrchDTO", "", fields))) {
                assertFalse(
                        p.log.contains("@search is read on") || p.log.contains("@search (zipCode) is read on"), p.log);
                String at = String.join(" ", m);
                String search = p.file("DeliverySrchDTO");
                assertTrue(search.contains("pageNumber"), at);
                // Its list of sorts has the name of the entity's field.
                assertFalse(search.contains(" kept") || search.contains("kept:"), at);
                if ("jpa".equals(m[2])) assertTrue(p.file("CrmMapper").contains("toSpec"), at);
            }
        }
    }

    @Test
    @DisplayName("it is the DTO that says @template and lists its fields")
    public void asWithATemplate() throws Exception {
        String entity = root("@expose").replace("addr: string(200)", "addr: string(200) @mask(name) @access(admin)");
        String fields = "      deliveryId: long @id\n" + FIELDS;
        for (String[] m : MODES) {
            try (GeneratedProject plain =
                            GeneratedProject.ok(m[0], m[1], m[2], "", entity + dto("DeliveryDTO", "", fields));
                    GeneratedProject said = GeneratedProject.ok(
                            m[0],
                            m[1],
                            m[2],
                            "",
                            entity + dto("DeliveryDTO", " @template(Delivery[zipCode])", fields))) {
                for (String file : new String[] {"DeliveryDTO", "DeliveryKeyDTO", "CrmMapper", "DeliveryCoreService"}) {
                    assertEquals(said.file(file), plain.file(file), file + " " + String.join(" ", m));
                }
            }
        }
    }

    @Test
    @DisplayName("a DTO that says what it is of keeps its word")
    public void anotherTie() throws Exception {
        String model = root("@expose") + "  Office:\n    meta: entity @expose\n    fields:\n"
                + "      officeId: long @id @sequence\n      city: string(30)\n"
                + dto("DeliveryDTO", " @template(Office)", "      zipCode: string(6)\n");
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
            assertTrue(p.file("DeliveryDTO").contains("city"), p.log);
        }
    }

    @Test
    @DisplayName("the 2.x-compatible output maps it as 2.x does, and has no key DTO, as 2.x")
    public void twoX() throws Exception {
        try (GeneratedProject p = GeneratedProject.compatible(
                root("@expose") + dto("DeliveryDTO", "", "      deliveryId: long @id\n" + FIELDS))) {
            assertTrue(p.file("CrmMapper").contains("mapping(Delivery from, DeliveryDTO to, boolean isSkipNull)"));
            assertNull(p.file("DeliveryKeyDTO"));
        }
    }

    @Test
    @DisplayName("a DTO without a field of its own has one constructor")
    public void noField() throws Exception {
        String model = root("@expose") + "dto:\n  EmptyDTO:\n    meta: dto\n  ParentDTO:\n    meta: dto\n    fields:\n"
                + "      note: string(20)\n  ChildDTO:\n    meta: dto @extend(ParentDTO)\n";
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", model)) {
                for (String name : new String[] {"EmptyDTO", "ChildDTO"}) {
                    String text = p.file(name);
                    assertTrue(text.contains("@NoArgsConstructor"), text);
                    assertFalse(text.contains("AllArgsConstructor"), text);
                }
                assertTrue(p.file("ParentDTO").contains("@AllArgsConstructor"));
            }
        }
    }
}
