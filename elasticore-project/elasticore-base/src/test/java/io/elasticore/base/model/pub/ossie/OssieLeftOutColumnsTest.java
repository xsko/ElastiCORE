package io.elasticore.base.model.pub.ossie;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.exportIn;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.exportOf;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.extension;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.list;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.named;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.names;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.parse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A column the export leaves out (omitted_columns) - @password, @writeonly, @nooutput, @encrypt and
 * its index, @sensitive - is named by no field, key or relationship: Ossie refuses a document that
 * names a field its dataset does not have, and a join would offer the value again. The layered code
 * keeps a reference as it is written; the hexagonal code (and ddd) gives it a field for its identity,
 * ownerId, which nobody marks.
 */
public class OssieLeftOutColumnsTest {

    private static final String OWNER = String.join(
            "\n",
            "entity:",
            "  Owner:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      ownerId: string(100) @id",
            "      name: string(50)",
            "");

    private static String entity(String name, String meta, String... fields) {
        return "\n  " + name + ":\n    meta: entity @root @expose(20)" + meta + "\n    fields:\n"
                + "      id: long @id @sequence\n      " + String.join("\n      ", fields) + "\n";
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"layered", "hexagonal"})
    @DisplayName("a reference that joins on a field left out is not exported, whichever mark leaves it out, and said")
    public void aJoinOnALeftOutFieldIsNotExported(String architecture) throws Exception {
        String[][] marks = {
            {"Password", "@password"},
            {"Writeonly", "@writeonly"},
            {"Nooutput", "@nooutput"},
            {"Encrypt", "@encrypt"},
            {"Sensitive", "@sensitive"},
        };
        StringBuilder model = new StringBuilder(OWNER);
        for (String[] m : marks) {
            model.append(entity(m[0], "", "ownerId: string(100) " + m[1] + " @s(eq)", "owner: Owner @OneToOne"));
        }
        model.append(entity("Plain", "", "ownerId: string(100)", "owner: Owner"));
        String[] out = exportOf(architecture, "shop", model.toString());
        Map<String, Object> doc = parse(out[0]);

        for (String[] m : marks) {
            Map<String, Object> dataset = named(list(doc, "datasets"), m[0]);
            assertEquals(Arrays.asList("id"), names(list(dataset, "fields")), out[0]);
            assertTrue(omitted(dataset).contains("owner_id"), out[0]);
            assertNull(dataset.get("unique_keys"), out[0]);
            assertTrue(
                    out[1].contains("[ossie] " + m[0] + ".owner joins on owner_id, which is " + m[1]
                            + " - the relationship is not exported."),
                    out[1]);
        }
        // The index of an @encrypt field is left out with it.
        assertEquals(columns("owner_id", "owner_id_bidx"), omitted(named(list(doc, "datasets"), "Encrypt")));
        // The one whose field is exported stays, and is the only one.
        assertEquals(Arrays.asList("Plain_owner"), names(list(doc, "relationships")), out[0]);
        assertNamesOnlyItsFields(doc);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"layered", "hexagonal"})
    @DisplayName(
            "the column is not written back as the join's field: @joinBy, another case, a value's part, two references")
    public void aLeftOutColumnDoesNotComeBackAsAField(String architecture) throws Exception {
        // Two fields that write one column are refused over JPA, and said over MyBatis.
        String[] out = exportIn(
                architecture,
                "mybatis",
                "shop",
                OWNER
                        + String.join(
                                "\n",
                                "",
                                "  Address:",
                                "    meta: entity @embeddable",
                                "    fields:",
                                "      city: string(50)",
                                "      keeper: string(100) @writeonly",
                                "")
                        + entity("JoinBy", "", "buyer: string(100) @password", "owner: Owner @joinBy(buyer)")
                        + entity(
                                "OtherCase",
                                "",
                                "buyer: string(100) @writeonly @column(BUYER_ID)",
                                "owner: Owner @column(buyer_id)")
                        // The mark comes after the reference on its column.
                        + entity("PartJoin", "", "owner: Owner @column(keeper)", "home: Address @Embedded")
                        + entity(
                                "TwoRefs",
                                "",
                                "shown: Owner @column(owner_ref)",
                                "hidden: Owner @column(owner_ref) @writeonly"));
        Map<String, Object> doc = parse(out[0]);
        String[][] expected = {
            {"JoinBy", "buyer"}, {"OtherCase", "BUYER_ID"}, {"PartJoin", "keeper"}, {"TwoRefs", "owner_ref"}
        };
        for (String[] e : expected) {
            assertEquals(columns(e[1]), omitted(named(list(doc, "datasets"), e[0])), out[0]);
        }
        assertNull(doc.get("relationships"), out[0]);
        assertTrue(out[1].contains("[ossie] PartJoin.owner joins on keeper, which is @writeonly - "), out[1]);
        assertTrue(out[1].contains("[ossie] TwoRefs.shown joins on owner_ref, which is @writeonly - "), out[1]);
        assertNamesOnlyItsFields(doc);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"layered", "hexagonal"})
    @DisplayName("a marked reference or value is omitted by its columns, and no unique key names one")
    public void aMarkedReferenceIsOmittedByItsColumn(String architecture) throws Exception {
        String[] out = exportOf(
                architecture,
                "shop",
                OWNER
                        + String.join(
                                "\n",
                                "",
                                "  Address:",
                                "    meta: entity @embeddable",
                                "    fields:",
                                "      city: string(50)",
                                "      street: string(50)",
                                "")
                        + entity(
                                "Contract",
                                " @Index(name=\"uk_owner\", columnList=\"owner_owner_id\", unique=true)"
                                        + " @Index(name=\"uk_city\", columnList=\"home_city,code\", unique=true)"
                                        + " @Index(name=\"uk_code\", columnList=\"code\", unique=true)",
                                "code: string(10)",
                                "owner: Owner @writeonly",
                                "home: Address @embedded(home) @nooutput")
                        + entity("Ticket", "", "owner: Owner @sensitive"));
        Map<String, Object> doc = parse(out[0]);
        Map<String, Object> contract = named(list(doc, "datasets"), "Contract");
        assertEquals(columns("owner_owner_id", "home_city", "home_street"), omitted(contract));
        assertEquals(columns("owner_owner_id"), omitted(named(list(doc, "datasets"), "Ticket")));
        assertEquals(Arrays.asList(Arrays.asList("code")), contract.get("unique_keys"));
        assertNull(doc.get("relationships"), out[0]);
        // The author marked the reference: nothing to say about it, only about the keys.
        assertFalse(out[1].contains("Contract.owner joins on"), out[1]);
        assertTrue(out[1].contains("[ossie] Contract: the unique key [owner_owner_id] is not exported"), out[1]);
        assertNamesOnlyItsFields(doc);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"layered", "hexagonal"})
    @DisplayName("a key that is left out is no primary key, and its value is not offered by a reference to it")
    public void aLeftOutKeyIsNamedByNothing(String architecture) throws Exception {
        String[] out = exportOf(
                architecture,
                "shop",
                String.join(
                                "\n",
                                "entity:",
                                "  Token:",
                                "    meta: entity @root @expose(20)",
                                "    fields:",
                                "      tokenId: string(40) @id @writeonly",
                                "      name: string(50)",
                                "")
                        + entity("Session", "", "token: Token")
                        + entity("Audit", "", "tokenId: string(40)", "token: Token"));
        Map<String, Object> doc = parse(out[0]);
        Map<String, Object> token = named(list(doc, "datasets"), "Token");
        assertNull(token.get("primary_key"), out[0]);
        assertTrue(
                out[1].contains("[ossie] Token: the primary key [token_id] is not exported - it holds token_id,"),
                out[1]);

        assertEquals(columns("token_token_id"), omitted(named(list(doc, "datasets"), "Session")));
        // A field of its own keeps its own marks; the relationship would still name the key at the other end.
        assertEquals(Arrays.asList("id", "token_id"), names(list(named(list(doc, "datasets"), "Audit"), "fields")));
        assertNull(doc.get("relationships"), out[0]);
        String key = ", which is the @writeonly key of Token - the relationship is not exported.";
        assertTrue(out[1].contains("[ossie] Session.token joins on token_token_id" + key), out[1]);
        assertTrue(out[1].contains("[ossie] Audit.token joins on token_id" + key), out[1]);
        assertNamesOnlyItsFields(doc);
    }

    @Test
    @DisplayName("a metric over the identity of a marked reference is refused, as one over any column left out")
    public void aMetricOverALeftOutIdentityIsRefused() throws Exception {
        String[] out = exportOf(
                "hexagonal",
                "shop",
                OWNER + entity("Ticket", "", "owner: Owner @sensitive") + entity("Visit", "", "owner: Owner")
                        + "\nmetrics:\n  holders: count(distinct Ticket.ownerId)\n"
                        + "  visitors: count(distinct Visit.ownerId)\n");
        Map<String, Object> doc = parse(out[0]);
        assertTrue(out[1].contains("metric holders: Ticket has no column for ownerId; it is left out."), out[1]);
        assertNull(named(list(doc, "datasets"), "Ticket").get("metrics"), out[0]);
        assertEquals(Arrays.asList("visitors"), names(list(named(list(doc, "datasets"), "Visit"), "metrics")));
    }

    private static Set<String> columns(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }

    private static Set<?> omitted(Map<String, Object> dataset) throws Exception {
        List<?> columns = (List<?>) extension(dataset).get("omitted_columns");
        return columns == null ? new HashSet<Object>() : new HashSet<Object>(columns);
    }

    /** What Ossie's validator asks: every key and relationship names fields of its dataset - and none left out. */
    private static void assertNamesOnlyItsFields(Map<String, Object> doc) throws Exception {
        for (Map<String, Object> dataset : list(doc, "datasets")) {
            List<String> fields = names(list(dataset, "fields"));
            List<Object> named = new ArrayList<Object>();
            if (dataset.get("primary_key") != null) named.addAll((List<?>) dataset.get("primary_key"));
            if (dataset.get("unique_keys") != null) {
                for (Object key : (List<?>) dataset.get("unique_keys")) named.addAll((List<?>) key);
            }
            for (Map<String, Object> r : list(doc, "relationships")) {
                if (dataset.get("name").equals(r.get("from"))) named.addAll((List<?>) r.get("from_columns"));
                if (dataset.get("name").equals(r.get("to"))) named.addAll((List<?>) r.get("to_columns"));
            }
            assertTrue(fields.containsAll(named), dataset.get("name") + ": " + named + " in " + fields);
            for (Object column : omitted(dataset)) {
                for (String field : fields) assertFalse(field.equalsIgnoreCase((String) column), field);
            }
        }
    }
}
