package io.elasticore.base.model.pub.ossie;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.export;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.list;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.named;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.parse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A relationship's cardinality (core spec, "Cardinality"): ManyToOne where nothing is
 * written, so only a @OneToOne reference says one, and its join columns are a key.
 */
public class OssieCardinalityTest {

    /**
     * Passport points at its person one to one and at its country many to one, and the
     * person's side is the inverse. Badge holds the person's key as its own; Locker as a
     * unique field of its own.
     */
    private static final String PEOPLE = String.join(
            "\n",
            "entity:",
            "  Person:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      personId: long @id @sequence",
            "      passport: Passport @OneToOne(mappedBy=\"person\")",
            "",
            "  Country:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      code: string(2) @id",
            "",
            "  Passport:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      passportId: long @id @sequence",
            "      person: Person @OneToOne",
            "      country: Country",
            "",
            "  Badge:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      personId: long @id",
            "      person: Person @OneToOne",
            "",
            "  Locker:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      lockerId: long @id @sequence",
            "      personId: long @unique",
            "      person: Person @OneToOne",
            "");

    @Test
    @DisplayName("a @OneToOne reference says OneToOne and its join column is a unique key; any other is as it was")
    public void aOneToOneSaysSo() throws Exception {
        String[] out = export("people", PEOPLE);
        Map<String, Object> doc = parse(out[0]);
        List<Map<String, Object>> relationships = list(doc, "relationships");

        Map<String, Object> passport = named(relationships, "Passport_person");
        assertEquals("OneToOne", passport.get("cardinality"));
        assertEquals(Arrays.asList("person_person_id"), passport.get("from_columns"));
        assertEquals(
                Arrays.asList(Arrays.asList("person_person_id")),
                dataset(doc, "Passport").get("unique_keys"));

        // Absent is ManyToOne: the text of the relationship is what it was.
        assertFalse(named(relationships, "Passport_country").containsKey("cardinality"), out[0]);
        // The inverse side has no column and no relationship of its own.
        assertFalse(out[0].contains("Person_passport"), out[0]);
        assertNull(dataset(doc, "Person").get("unique_keys"), out[0]);
    }

    @Test
    @DisplayName("a join column that is a key already is not said twice")
    public void aKeyIsSaidOnce() throws Exception {
        Map<String, Object> doc = parse(export("people", PEOPLE)[0]);
        List<Map<String, Object>> relationships = list(doc, "relationships");
        assertEquals("OneToOne", named(relationships, "Badge_person").get("cardinality"));
        assertEquals(Arrays.asList("person_id"), dataset(doc, "Badge").get("primary_key"));
        assertNull(dataset(doc, "Badge").get("unique_keys"));

        assertEquals("OneToOne", named(relationships, "Locker_person").get("cardinality"));
        assertEquals(
                Arrays.asList(Arrays.asList("person_id")),
                dataset(doc, "Locker").get("unique_keys"));
    }

    private static Map<String, Object> dataset(Map<String, Object> doc, String name) {
        return named(list(doc, "datasets"), name);
    }
}
