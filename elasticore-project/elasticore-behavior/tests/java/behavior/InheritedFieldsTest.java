package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A field an entity takes over from an {@code @abstract} class is answered, checked and stored as one it declares: a bond
 * has the fields of a deed, a lease those of a grant, and the same requests end the same.
 */
class InheritedFieldsTest extends Behavior {

    /** One of the two that have the same fields: deed, deedId. */
    private record Kind(String name) {
        String path() {
            return "/shop/" + name;
        }

        String key() {
            return name + "Id";
        }
    }

    private static final Kind DEED = new Kind("deed");
    private static final Kind BOND = new Kind("bond");
    private static final Kind GRANT = new Kind("grant");
    private static final Kind LEASE = new Kind("lease");

    /** The property a request names an issuer by: ddd and hexagonal hold the id itself, in the DTO too. */
    private static String ref(String relation) {
        return LAYERED ? relation + "IssuerId" : relation.equals("issuer") ? "issuerId" : relation + "IssuerId";
    }

    private long issuer(String title, Integer fee) {
        return post(VISITOR, "/shop/issuer", of("title", title, "fee", fee)).is(200).id("issuerId");
    }

    /** The key a row keeps for its issuer. The reader calls the column by the field, or by the relation and its key. */
    private long storedIssuer(Kind kind, long id) {
        Map<String, Object> row = stored.row(kind.name(), kind.key(), id);
        for (String name : List.of("issuerIssuerId", "issuerId", "issuer")) {
            if (row.get(name) != null) return ((Number) row.get(name)).longValue();
        }
        throw new AssertionError("no issuer in " + row);
    }

    /** What requests said and left, without what tells the two kinds apart: their names and their keys. */
    private static final class Transcript {
        private final Kind kind;
        final List<String> lines = new ArrayList<>();

        Transcript(Kind kind) {
            this.kind = kind;
        }

        void add(Answer answer) {
            lines.add(answer.status() + " " + tree(answer.body()));
        }

        void add(Map<String, Object> row) {
            Map<String, Object> sorted = new TreeMap<>();
            row.forEach((name, value) -> sorted.put(name.equals("issuerIssuerId") ? "issuerId" : name, value));
            sorted.remove(kind.key());
            lines.add("stored " + sorted);
        }

        private String plain(String text) {
            String capital = Character.toUpperCase(kind.name().charAt(0)) + kind.name().substring(1);
            return text.replace(kind.name(), "row").replace(capital, "Row");
        }

        private Object tree(JsonNode node) {
            if (node.isArray()) {
                List<Object> out = new ArrayList<>();
                node.forEach(each -> out.add(tree(each)));
                return out;
            }
            if (!node.isObject()) return plain(node.asText());
            Map<String, Object> out = new TreeMap<>();
            node.properties().forEach(each -> {
                String name = plain(each.getKey());
                out.put(name, name.matches("rowId|rowRowId|itemId") ? "*" : tree(each.getValue()));
            });
            return out;
        }
    }

    private Transcript papers(Kind kind, long first, long second, long third) {
        Transcript said = new Transcript(kind);
        Map<String, Object> sent = of("name", "A", ref("issuer"), first, ref("guide"), second, ref("clerk"), second);
        sent.putAll(of("grade", "G", "origin", "O1", "series", "S1", "hidden", "H1", "size", 3));
        Answer made = post(VISITOR, kind.path(), sent).is(200);
        said.add(made);
        long id = made.id(kind.key());
        said.add(stored.row(kind.name(), kind.key(), id));
        said.add(get(VISITOR, kind.path() + "/" + id));

        // Every field again: some are the server's, some only a create's.
        sent.putAll(of(kind.key(), id, ref("issuer"), second, ref("guide"), third, "origin", "O2", "series", "S2", "size", 4));
        said.add(put(VISITOR, kind.path(), sent));
        said.add(stored.row(kind.name(), kind.key(), id));
        // What an update leaves out stays, and a bound holds.
        said.add(put(VISITOR, kind.path(), of(kind.key(), id, "name", "B")));
        said.add(put(VISITOR, kind.path(), of(kind.key(), id, "name", "B", "size", 10)).is(400));
        said.add(put(VISITOR, kind.path() + "/batch", list(of(kind.key(), id, "name", "C", ref("issuer"), first))));
        said.add(get(VISITOR, kind.path() + "/" + id));
        said.add(stored.row(kind.name(), kind.key(), id));

        // A row that is not there.
        said.lines.add(String.valueOf(post(VISITOR, kind.path(), of("name", "D", ref("issuer"), 987654)).refused().status()));
        // Found by what it refers to, and sorted by a field of the class above.
        said.add(post(VISITOR, kind.path() + "/search", of(ref("issuer"), first, "name", "C", "sortCode", "size-")).is(200));
        return said;
    }

    @Test
    @DisplayName("a create, an update, a batch and a search end as they do for declared fields")
    void answeredAndStored() {
        long[] of = {issuer("I1", 1), issuer("I2", 2), issuer("I3", 3), issuer("I4", 4)};
        List<String> deed = papers(DEED, of[0], of[1], of[2]).lines;
        List<String> bond = papers(BOND, of[0], of[1], of[2]).lines;
        assertThat(bond).containsExactlyElementsOf(deed);
    }

    @Test
    @DisplayName("a relation of the class above is stored, changed and answered")
    void theRelationIsStored() {
        long first = issuer("T1", null);
        long second = issuer("T2", null);
        long bond = post(VISITOR, "/shop/bond", of("name", "A", ref("issuer"), first)).is(200).id("bondId");
        assertThat(storedIssuer(BOND, bond)).isEqualTo(first);
        put(VISITOR, "/shop/bond", of("bondId", bond, "name", "A", ref("issuer"), second)).is(200);
        assertThat(storedIssuer(BOND, bond)).isEqualTo(second);
        Answer read = get(VISITOR, "/shop/bond/" + bond).is(200);
        assertThat(read.at(ref("issuer")).asLong()).isEqualTo(second);
        assertThat(read.at("issuer").path("title").asText()).isEqualTo("T2");
        assertThat(read.at("hidden").isMissingNode()).as(read.text()).isTrue();
    }

    @Test
    @DisplayName("the other row of a one-to-one of the class above is one row's alone")
    void oneToOne() {
        oneToOneIsUnique();
        long issuer = issuer("T", null);
        for (Kind kind : List.of(DEED, BOND)) {
            post(VISITOR, kind.path(), of("name", "A", ref("guide"), issuer)).is(200);
            post(VISITOR, kind.path(), of("name", "B", ref("guide"), issuer)).is(409);
        }
    }

    @Test
    @DisplayName("the members a class above declares are written with the row")
    void members() {
        membersAreWritten();
        List<List<String>> said = new ArrayList<>();
        for (Kind kind : List.of(DEED, BOND)) {
            Transcript t = new Transcript(kind);
            Answer made = post(VISITOR, kind.path(), of("name", "A", "items", list(of("text", "one"), of("text", "two")))).is(200);
            t.add(made);
            long id = made.id(kind.key());
            long kept = made.at("items").get(0).path("itemId").asLong();
            t.add(put(VISITOR, kind.path(), of(kind.key(), id, "name", "A", "items",
                    list(of("itemId", kept, "text", "changed"), of("text", "three")))).is(200));
            Answer read = get(VISITOR, kind.path() + "/" + id).is(200);
            assertThat(read.at("items").findValuesAsText("text")).containsExactlyInAnyOrder("changed", "three");
            t.add(put(VISITOR, kind.path(), of(kind.key(), id, "name", "B")).is(200));
            t.add(put(VISITOR, kind.path(), of(kind.key(), id, "name", "B", "items", list())).is(200));
            said.add(t.lines);
        }
        assertThat(said.get(1)).containsExactlyElementsOf(said.get(0));
    }

    private Transcript terms(Kind kind, long first, long second) {
        Transcript said = new Transcript(kind);
        // The price, the total and the status are the row's own to say.
        Map<String, Object> sent = of(ref("issuer"), first, "quantity", 3, "price", 99, "total", 98, "code", "c1");
        sent.put("closedAt", "2020-01-01 00:00:00");
        Answer made = post(VISITOR, kind.path(), sent).is(200);
        said.add(made);
        long id = made.id(kind.key());
        said.add(stored.row(kind.name(), kind.key(), id));
        said.add(put(VISITOR, kind.path(), of(kind.key(), id, "quantity", 4)));
        said.add(put(VISITOR, kind.path(), of(kind.key(), id, ref("issuer"), second)));
        // Changed by the root's own methods alone, where it has them.
        said.lines.add(String.valueOf(put(VISITOR, kind.path(), of(kind.key(), id, "code", "c2")).status()));
        said.add(stored.row(kind.name(), kind.key(), id));
        said.lines.add(String.valueOf(post(VISITOR, kind.path() + "/" + id + "/close", of()).is(200).at("status").asText()));
        Map<String, Object> closed = stored.row(kind.name(), kind.key(), id);
        assertThat(closed.get("closedAt")).as(closed.toString()).isNotNull();
        assertThat(String.valueOf(closed.get("closedAt"))).doesNotStartWith("2020");
        said.lines.add(String.valueOf(post(VISITOR, kind.path() + "/" + id + "/close", of()).refused().status()));
        return said;
    }

    @Test
    @DisplayName("a lifecycle, a snapshot, a computed value and a field the class changes are the row's own")
    void termsOfTheClassAbove() {
        long first = issuer("T1", 7);
        long second = issuer("T2", 8);
        assertThat(terms(LEASE, first, second).lines)
                .containsExactlyElementsOf(terms(GRANT, first, second).lines);
    }

    @Test
    @DisplayName("what a class above snapshots and computes is stored")
    void derived() {
        domainRulesHold();
        long issuer = issuer("T1", 7);
        long lease = post(VISITOR, "/shop/lease", of(ref("issuer"), issuer, "quantity", 3)).is(200).id("leaseId");
        Map<String, Object> row = stored.row("lease", "leaseId", lease);
        assertThat(row.get("price")).as(row.toString()).isEqualTo(7);
        assertThat(row.get("total")).as(row.toString()).isEqualTo(21);
    }
}
