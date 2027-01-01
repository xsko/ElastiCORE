package behavior;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What a mark says holds on every way to the value: a DTO made from others, a path of a {@code @ref}, a relation's key. */
class GuardedPathsTest extends Behavior {

    @Test
    @DisplayName("a search DTO that takes another entity's DTO over shows no password of its own entity")
    void aPasswordUnderANameOfAnother() {
        SoftAssertions said = new SoftAssertions();
        for (String type : new String[] {"teller", "cashier"}) {
            long id = post(VISITOR, "/shop/" + type, of("title", "t", "pin", "PIN-SENT-1")).is(200).id(type + "Id");
            String kept = String.valueOf(stored.row(type, type + "Id", id).get("pin"));
            assertThat(kept).isNotEqualTo("PIN-SENT-1").hasSizeGreaterThan(20);

            for (String way : new String[] {"/search", "/export"}) {
                String shown = post(VISITOR, "/shop/" + type + way, of(type + "Id", id)).is(200).text();
                said.assertThat(shown).as(type + way).contains(String.valueOf(id)).doesNotContain(kept);
            }
        }
        said.assertAll();
    }

    @Test
    @DisplayName("what is read through a @writeonly relation or value is not answered either")
    void aPathThroughAHiddenStep() {
        long payee = post(VISITOR, "/shop/recipient", of("name", "RECIPIENT-SENT")).is(200).id("recipientId");
        long id = post(
                        VISITOR,
                        "/shop/remittance",
                        of(
                                "title",
                                "t1",
                                LAYERED ? "payeeRecipientId" : "payeeId",
                                payee,
                                "keycard",
                                of("kind", "KIND-SENT", "code", "CODE-SENT")))
                .is(200)
                .id("remittanceId");
        assertThat(get(VISITOR, "/shop/remittance/" + id).is(200).text())
                .doesNotContain("RECIPIENT-SENT", "KIND-SENT", "payeeRecipientId", "payeeId");

        SoftAssertions said = new SoftAssertions();
        for (String way : new String[] {"/search", "/export"}) {
            String shown = post(VISITOR, "/shop/remittance" + way, of("remittanceId", id)).is(200).text();
            said.assertThat(shown).as(way).contains("t1").doesNotContain("RECIPIENT-SENT", "KIND-SENT");
        }
        Answer found = post(VISITOR, "/shop/remittance/search", of("remittanceId", id)).is(200);
        said.assertThat(found.at("content").path(0).path("payeeRecipientId").isNumber()).as(found.text()).isFalse();
        said.assertAll();
    }

    @Test
    @DisplayName("@updatable(false) keeps what a row was made with, whichever way it is updated")
    void whatIsWrittenOnce() {
        long id = post(VISITOR, "/shop/tablet", of("title", "p1", "serial", "S-FIRST")).is(200).id("tabletId");
        put(VISITOR, "/shop/tablet", of("tabletId", id, "title", "p2", "serial", "S-PUT")).is(200);
        assertThat(stored.row("tablet", "tabletId", id)).containsEntry("title", "p2").containsEntry("serial", "S-FIRST");
        put(VISITOR, "/shop/tablet/batch", list(of("tabletId", id, "title", "p3", "serial", "S-BATCH"))).is(200);
        assertThat(stored.row("tablet", "tabletId", id)).containsEntry("title", "p3").containsEntry("serial", "S-FIRST");
    }

    @Test
    @DisplayName("whose a row is cannot be said by the key of a relation joined on the owner")
    void theOwnerUnderAnotherName() {
        joinedRelations();
        long me = post(VISITOR, "/shop/patron", of("name", "me")).is(200).id("patronId");
        long other = post(VISITOR, "/shop/patron", of("name", "other")).is(200).id("patronId");

        SoftAssertions said = new SoftAssertions();
        for (String type : new String[] {"journal", "diary", "logbook"}) {
            String path = "/shop/" + type;
            String key = type + "Id";
            for (String way : List.of("patronId", "patronPatronId", "whose", "patron")) {
                Object sent = "patron".equals(way) ? of("patronId", other) : other;
                long id = post(user(me), path, of("title", "a", way, sent)).is(200).id(key);
                said.assertThat(owner(type, id)).as(type + " created with " + way).isEqualTo(me);

                long mine = post(user(me), path, of("title", "a")).is(200).id(key);
                put(user(me), path, of(key, mine, "title", "b", way, sent));
                said.assertThat(owner(type, mine)).as(type + " updated with " + way).isEqualTo(me);

                mine = post(user(me), path, of("title", "a")).is(200).id(key);
                put(user(me), path + "/batch", list(of(key, mine, "title", "c", way, sent)));
                said.assertThat(owner(type, mine)).as(type + " updated in a batch with " + way).isEqualTo(me);
            }
        }
        said.assertAll();

        // The administrator says whose it is, by either name.
        long id = post(user(me), "/shop/journal", of("title", "a")).is(200).id("journalId");
        put(ADMIN, "/shop/journal", of("journalId", id, "patronId", other)).is(200);
        assertThat(owner("journal", id)).isEqualTo(other);
    }

    @Test
    @DisplayName("nor can the key of a row that is keyed by its owner")
    void theOwnerThatIsTheKey() {
        joinedRelations();
        long me = post(VISITOR, "/shop/patron", of("name", "me")).is(200).id("patronId");
        long other = post(VISITOR, "/shop/patron", of("name", "other")).is(200).id("patronId");
        long third = post(VISITOR, "/shop/patron", of("name", "third")).is(200).id("patronId");

        post(user(other), "/shop/fealty", of("title", "theirs")).is(200);
        post(user(me), "/shop/fealty", of("title", "mine", "patronPatronId", third));
        assertThat(stored.row("fealty", "patronId", third)).isNull();

        if (stored.row("fealty", "patronId", me) == null) post(user(me), "/shop/fealty", of("title", "mine")).is(200);
        put(user(me), "/shop/fealty", of("patronId", me, "title", "taken", "patronPatronId", other));
        assertThat(stored.row("fealty", "patronId", other)).containsEntry("title", "theirs");
        assertThat(stored.row("fealty", "patronId", me)).isNotNull();
    }

    @Test
    @DisplayName("an update says which row it is of once: the key of a relation joined on it names no other")
    void aKeyThatIsARelations() {
        joinedRelations();
        long first = post(VISITOR, "/shop/patron", of("name", "first")).is(200).id("patronId");
        long other = post(VISITOR, "/shop/patron", of("name", "other")).is(200).id("patronId");
        post(user(8), "/shop/crest", of("patronPatronId", other, "title", "theirs")).is(200);
        post(user(7), "/shop/crest", of("patronId", first, "title", "mine")).is(200);

        put(user(7), "/shop/crest", of("patronId", first, "title", "taken", "patronPatronId", other)).is(200);
        put(user(7), "/shop/crest/batch", list(of("patronId", first, "title", "taken", "patronPatronId", other))).is(200);
        assertThat(stored.row("crest", "patronId", other)).containsEntry("title", "theirs");
        assertThat(number(stored.row("crest", "patronId", other).get("makerId"))).isEqualTo(8L);
        assertThat(stored.row("crest", "patronId", first)).containsEntry("title", "taken");
    }

    @Test
    @DisplayName("a field the administrator or the server writes is not written by the key of a relation joined on it")
    void aGuardedFieldUnderAnotherName() {
        joinedRelations();
        long first = post(VISITOR, "/shop/patron", of("name", "first")).is(200).id("patronId");
        long other = post(VISITOR, "/shop/patron", of("name", "other")).is(200).id("patronId");

        SoftAssertions said = new SoftAssertions();
        long id = post(user(7), "/shop/roster", of("title", "a", "keeperPatronId", other)).is(200).id("rosterId");
        said.assertThat(stored.row("roster", "rosterId", id).get("keeperNo")).as("created").isNull();

        long kept = post(ADMIN, "/shop/roster", of("title", "a", "keeperNo", first)).is(200).id("rosterId");
        assertThat(number(stored.row("roster", "rosterId", kept).get("keeperNo"))).isEqualTo(first);
        put(user(7), "/shop/roster", of("rosterId", kept, "title", "b", "keeperPatronId", other)).is(200);
        said.assertThat(number(stored.row("roster", "rosterId", kept).get("keeperNo"))).as("updated").isEqualTo(first);
        put(user(7), "/shop/roster/batch", list(of("rosterId", kept, "title", "c", "keeperPatronId", other))).is(200);
        said.assertThat(number(stored.row("roster", "rosterId", kept).get("keeperNo"))).as("in a batch").isEqualTo(first);

        long chit = post(VISITOR, "/shop/chit", of("title", "a", "drawerPatronId", other)).is(200).id("chitId");
        said.assertThat(stored.row("chit", "chitId", chit).get("drawerNo")).as("@readonly, created").isNull();
        put(VISITOR, "/shop/chit", of("chitId", chit, "title", "b", "drawerPatronId", other)).is(200);
        said.assertThat(stored.row("chit", "chitId", chit).get("drawerNo")).as("@readonly, updated").isNull();
        said.assertAll();
    }

    @Test
    @DisplayName("who may not see or do it gets one answer for a row of another's and for none at all")
    void aRowThatIsThereIsNotTold() {
        long note = post(user(7), "/shop/note", of("text", "mine")).is(200).id("noteId");
        long closed = post(ADMIN, "/shop/closed", of("text", "x")).is(200).id("closedId");
        long waiver = post(user(7), "/shop/waiver", of("title", "a")).is(200).id("waiverId");
        long none = 99_999_999L;

        List<String> told = new ArrayList<>();
        for (Caller caller : List.of(VISITOR, user(8))) {
            same(told, caller, "GET", "/shop/note/%s", null, null, note, none);
            same(told, caller, "DELETE", "/shop/note/%s", null, null, note, none);
            same(told, caller, "PUT", "/shop/note", "noteId", "text", note, none);
            same(told, caller, "POST", "/shop/note/delete", "noteId", null, note, none);
            same(told, caller, "GET", "/shop/closed/%s", null, null, closed, none);
            same(told, caller, "DELETE", "/shop/closed/%s", null, null, closed, none);
            same(told, caller, "PUT", "/shop/closed", "closedId", "text", closed, none);
            same(told, caller, "POST", "/shop/closed/delete", "closedId", null, closed, none);
            same(told, caller, "POST", "/shop/waiver/%s/grant", null, null, waiver, none);
            same(told, caller, "POST", "/shop/waiver/delete", "waiverId", null, waiver, none);
        }
        assertThat(told).isEmpty();

        // Who may delete any row is told that there is none to delete, as before.
        post(ADMIN, "/shop/closed/delete", list(of("closedId", none))).is(200);
        send(user(7), "DELETE", "/shop/note/" + note, null).is(200);
        assertThat(stored.row("note", "noteId", note)).isNull();
    }

    /** One request for a row that is there and for one that is not: a body where the key is a field of it. */
    private void same(
            List<String> told, Caller caller, String method, String path, String key, String field, long there, long none) {
        int[] status = new int[2];
        long[] keys = {there, none};
        for (int i = 0; i < 2; i++) {
            Object body = null;
            if (key != null && field == null) body = list(of(key, keys[i]));
            else if (key != null) body = of(key, keys[i], field, "x");
            else if ("POST".equals(method)) body = of();
            status[i] = send(caller, method, String.format(path, keys[i]), body).status();
        }
        if (status[0] != status[1] || status[0] < 400) {
            told.add(String.format(
                    "%s %s by %s: %d for a row, %d for none", method, path, caller.role(), status[0], status[1]));
        }
    }

    private long owner(String type, long id) {
        Map<String, Object> row = stored.row(type, type + "Id", id);
        return row == null ? -1 : number(row.get("patronId"));
    }

    private static long number(Object value) {
        return value == null ? -1 : ((Number) value).longValue();
    }

    /** blueprint-joined-owner: a relation joined on a field of the row, which is SQL's. */
    private static void joinedRelations() {
        assumeFalse("mongo".equals(STORE), "a relation joined on the owner stops the build under mode: mongo");
    }
}
