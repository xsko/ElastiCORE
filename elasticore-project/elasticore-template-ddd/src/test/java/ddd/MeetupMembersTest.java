package ddd;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.elasticore.sample.ddd.board.application.MeetupService;
import io.elasticore.sample.ddd.board.application.dto.MeetupDTO;
import io.elasticore.sample.ddd.board.application.dto.MeetupSrchDTO;
import io.elasticore.springboot3.validation.InvariantViolationException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The members a request sends with their root, over HTTP and JPA (board: Meetup): each entry changes the root's own
 * member it names and is a new one otherwise, whatever key it sends - another meet-up's guest is not reached.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MeetupMembersTest {

    private static final String BASE = "/api/v1/board/";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MeetupService service;
    @Autowired private TransactionTemplate tx;

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }

    private JsonNode ok(MockHttpServletResponse res) throws Exception {
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(200);
        return json.readTree(res.getContentAsString());
    }

    private void change(String body) throws Exception {
        ok(send(put(BASE + "meetup"), body));
    }

    private int refused(String body) throws Exception {
        return send(put(BASE + "meetup"), body).getStatus();
    }

    private long subscriber(String nickname) throws Exception {
        return ok(send(post(BASE + "subscriber"), "{\"nickname\":\"" + nickname + "\"}")).path("subscriberId").asLong();
    }

    private String guest(long subscriber, int seats) {
        return "{\"subscriberId\":" + subscriber + ",\"seats\":" + seats + ",\"email\":\"guest" + seats + "@example.com\"}";
    }

    private long meetup(String... guests) throws Exception {
        return ok(send(post(BASE + "meetup"), "{\"place\":\"here\",\"guests\":[" + String.join(",", guests) + "]}"))
                .path("meetupId").asLong();
    }

    private List<Map<String, Object>> guests(long meetup) {
        return jdbc.queryForList("select * from brd_meetup_guest where meetup_meetup_id = ? order by guest_id", meetup);
    }

    private List<Map<String, Object>> tables(long meetup) {
        return jdbc.queryForList("select table_no, spot from brd_meetup_table where meetup_meetup_id = ? order by table_no",
                meetup);
    }

    private static long key(Map<String, Object> row) {
        return ((Number) row.get("GUEST_ID")).longValue();
    }

    private static List<Object> column(List<Map<String, Object>> rows, String name) {
        return rows.stream().map(r -> r.get(name)).toList();
    }

    @Test
    @DisplayName("an entry with the key of another meet-up's guest does not reach that guest")
    void anothersGuestIsNotReached() throws Exception {
        long kim = subscriber("kim");
        long mine = meetup(guest(kim, 1));
        long theirs = meetup(guest(kim, 2));
        List<Map<String, Object>> before = guests(theirs);
        long taken = key(before.get(0));

        change("{\"meetupId\":" + mine + ",\"guests\":[{\"guestId\":" + taken + ",\"subscriberId\":" + kim
                + ",\"seats\":7}]}");
        assertThat(guests(theirs)).as("the other meet-up is as it was").isEqualTo(before);
        assertThat(column(guests(mine), "SEATS")).containsExactly(7);
        assertThat(key(guests(mine).get(0))).as("a new guest, with a key of its own").isNotEqualTo(taken);

        long created = meetup("{\"guestId\":" + taken + ",\"subscriberId\":" + kim + ",\"seats\":8}");
        assertThat(guests(theirs)).as("nor by a create").isEqualTo(before);
        assertThat(column(guests(created), "SEATS")).containsExactly(8);
    }

    @Test
    @DisplayName("a meet-up read, its place changed and sent back whole keeps what no request carries")
    void whatARequestCannotCarryIsKept() throws Exception {
        long lee = subscriber("lee");
        long id = meetup(guest(lee, 1), guest(lee, 2));
        jdbc.update("update brd_meetup_guest set came_at = timestamp '2026-01-02 03:04:05' where meetup_meetup_id = ?", id);
        List<Map<String, Object>> before = guests(id);
        // The nickname is the one the guest signed up with, whatever the subscriber is called since.
        jdbc.update("update brd_subscriber set nickname = 'lee the second' where subscriber_id = ?", lee);

        ObjectNode read = (ObjectNode) ok(mvc.perform(get(BASE + "meetup/" + id)).andReturn().getResponse());
        assertThat(read.path("guests").findValuesAsText("email")).containsExactly("gu****@example.com", "gu****@example.com");
        change(read.put("place", "there").toString());

        assertThat(guests(id)).isEqualTo(before);
        assertThat(jdbc.queryForObject("select place from brd_meetup where meetup_id = ?", String.class, id)).isEqualTo("there");
    }

    @Test
    @DisplayName("guests are changed in place, taken out, added and sent in any order")
    void guestsComeAndGo() throws Exception {
        long id = meetup(guest(subscriber("a"), 1), guest(subscriber("b"), 2));
        List<Map<String, Object>> before = guests(id);
        long first = key(before.get(0));
        long second = key(before.get(1));

        // Only what an entry sends is changed: the rest of the guest stays, a required value too.
        change("{\"meetupId\":" + id + ",\"guests\":[{\"guestId\":" + second + ",\"seats\":22},{\"guestId\":" + first
                + ",\"email\":\"new@example.com\"}]}");
        List<Map<String, Object>> after = guests(id);
        assertThat(column(after, "GUEST_ID")).isEqualTo(column(before, "GUEST_ID"));
        assertThat(column(after, "SEATS")).containsExactly(1, 22);
        assertThat(column(after, "EMAIL")).containsExactly("new@example.com", "guest2@example.com");
        assertThat(column(after, "NICKNAME")).containsExactly("a", "b");

        change("{\"meetupId\":" + id + ",\"guests\":[{\"guestId\":" + second + "}," + guest(subscriber("c"), 3) + "]}");
        after = guests(id);
        assertThat(column(after, "NICKNAME")).containsExactly("b", "c");
        assertThat(key(after.get(0))).isEqualTo(second);

        // Two entries with one key: the second does not write over what the first one wrote.
        change("{\"meetupId\":" + id + ",\"guests\":[{\"guestId\":" + second + ",\"seats\":5},{\"guestId\":" + second
                + ",\"subscriberId\":" + subscriber("d") + ",\"seats\":6}]}");
        after = guests(id);
        assertThat(column(after, "SEATS")).containsExactly(5, 6);
        assertThat(column(after, "NICKNAME")).containsExactly("b", "d");

        assertThat(refused("{\"meetupId\":" + id + ",\"guests\":[{\"guestId\":" + second + "},{\"seats\":1}]}"))
                .as("a new guest without its subscriber").isEqualTo(400);
        assertThat(refused("{\"meetupId\":" + id + ",\"guests\":[{\"guestId\":" + second + ",\"seats\":0}]}"))
                .as("what an entry sends is checked").isEqualTo(400);
    }

    @Test
    @DisplayName("a guest who is another subscriber now takes that one's nickname")
    void anotherRowIsTakenAgain() throws Exception {
        long id = meetup(guest(subscriber("before"), 1));
        long guest = key(guests(id).get(0));
        change("{\"meetupId\":" + id + ",\"guests\":[{\"guestId\":" + guest + ",\"subscriberId\":" + subscriber("after") + "}]}");
        assertThat(column(guests(id), "NICKNAME")).containsExactly("after");
        assertThat(key(guests(id).get(0))).isEqualTo(guest);
    }

    @Test
    @DisplayName("an empty list lets every member go, as far as the root's promises allow it")
    void anEmptyList() throws Exception {
        long kim = subscriber("kim");
        long id = ok(send(post(BASE + "meetup"), "{\"guests\":[" + guest(kim, 1) + "],\"tables\":[{\"tableNo\":\"E-"
                + UUID.randomUUID().toString().substring(0, 6) + "\"}]}")).path("meetupId").asLong();
        change("{\"meetupId\":" + id + ",\"tables\":[]}");
        assertThat(tables(id)).isEmpty();

        assertThat(refused("{\"meetupId\":" + id + ",\"guests\":[]}")).as("a meet-up has a guest").isEqualTo(422);
        assertThat(guests(id)).hasSize(1);

        // One more than it takes, beside the one it has: nothing leaves, so the arriving ones have to be asked.
        String one = "{\"guestId\":" + key(guests(id).get(0)) + "}";
        assertThat(refused("{\"meetupId\":" + id + ",\"guests\":[" + String.join(",", one, guest(kim, 2), guest(kim, 3),
                guest(kim, 4), guest(kim, 5)) + "]}")).as("four at most").isEqualTo(422);
        assertThat(guests(id)).hasSize(1);
        change("{\"meetupId\":" + id + ",\"guests\":[" + String.join(",", one, guest(kim, 2), guest(kim, 3), guest(kim, 4)) + "]}");
        assertThat(guests(id)).hasSize(4);
    }

    @Test
    @DisplayName("a key the request gives: the meet-up's own table is changed, one another has is 409 and nothing is written")
    void aGivenKey() throws Exception {
        String t = UUID.randomUUID().toString().substring(0, 6);
        long kim = subscriber("kim");
        long mine = ok(send(post(BASE + "meetup"), "{\"guests\":[" + guest(kim, 1) + "],\"tables\":[{\"tableNo\":\"" + t
                + "-1\",\"spot\":\"door\"}]}")).path("meetupId").asLong();
        long theirs = ok(send(post(BASE + "meetup"), "{\"guests\":[" + guest(kim, 1) + "],\"tables\":[{\"tableNo\":\"" + t
                + "-2\",\"spot\":\"window\"}]}")).path("meetupId").asLong();
        List<Map<String, Object>> others = tables(theirs);

        assertThat(refused("{\"meetupId\":" + mine + ",\"place\":\"x\",\"tables\":[{\"tableNo\":\"" + t
                + "-1\",\"spot\":\"stage\"},{\"tableNo\":\"" + t + "-2\",\"spot\":\"taken\"}]}")).isEqualTo(409);
        assertThat(tables(theirs)).isEqualTo(others);
        assertThat(column(tables(mine), "SPOT")).containsExactly("door");
        assertThat(jdbc.queryForObject("select place from brd_meetup where meetup_id = ?", String.class, mine)).isNull();
        assertThat(send(post(BASE + "meetup"), "{\"guests\":[" + guest(kim, 1) + "],\"tables\":[{\"tableNo\":\"" + t
                + "-2\",\"spot\":\"taken\"}]}").getStatus()).as("a create").isEqualTo(409);
        assertThat(tables(theirs)).isEqualTo(others);

        change("{\"meetupId\":" + mine + ",\"tables\":[{\"tableNo\":\"" + t + "-3\",\"spot\":\"garden\"},{\"tableNo\":\"" + t
                + "-1\",\"spot\":\"stage\"}]}");
        assertThat(column(tables(mine), "SPOT")).containsExactly("stage", "garden");
        assertThat(refused("{\"meetupId\":" + mine + ",\"tables\":[{\"tableNo\":\"" + t + "-4\"},{\"tableNo\":\"" + t
                + "-4\"}]}")).as("one key for two tables").isEqualTo(409);
    }

    @Test
    @DisplayName("a member's own list goes by the same rules: a survey's options keep their votes")
    void membersOfAMember() throws Exception {
        String survey = "{\"title\":\"t\",\"questions\":[{\"text\":\"q\",\"options\":[{\"text\":\"%s\"}]}]}";
        long mine = ok(send(post(BASE + "survey"), String.format(survey, "yes"))).path("surveyId").asLong();
        long theirs = ok(send(post(BASE + "survey"), String.format(survey, "no"))).path("surveyId").asLong();
        jdbc.update("update brd_survey_option set votes = 7");
        String options = "select o.* from brd_survey_option o join brd_survey_question q on o.question_question_id = q.question_id"
                + " where q.survey_survey_id = ? order by o.option_id";
        List<Map<String, Object>> others = jdbc.queryForList(options, theirs);
        Map<String, Object> yes = jdbc.queryForList(options, mine).get(0);

        ok(send(put(BASE + "survey"), "{\"surveyId\":" + mine + ",\"questions\":[{\"questionId\":" + yes.get("QUESTION_QUESTION_ID")
                + ",\"options\":[{\"optionId\":" + others.get(0).get("OPTION_ID") + ",\"text\":\"maybe\"},{\"optionId\":"
                + yes.get("OPTION_ID") + ",\"text\":\"of course\"}]}]}"));
        assertThat(jdbc.queryForList(options, theirs)).isEqualTo(others);
        List<Map<String, Object>> after = jdbc.queryForList(options, mine);
        assertThat(column(after, "TEXT")).containsExactly("of course", "maybe");
        assertThat(column(after, "VOTES")).containsExactly(7L, 0L);
        assertThat(after.get(0).get("OPTION_ID")).isEqualTo(yes.get("OPTION_ID"));
    }

    @Test
    @DisplayName("a second reference to a guest names one of the meet-up's own, and is no way to write one")
    void theHostIsAGuestOfTheMeetup() throws Exception {
        long kim = subscriber("kim");
        long mine = meetup(guest(kim, 1));
        long theirs = meetup(guest(kim, 2));
        List<Map<String, Object>> others = guests(theirs);
        String host = "select host_guest_id from brd_meetup where meetup_id = ?";

        assertThat(refused("{\"meetupId\":" + mine + ",\"hostGuestId\":" + key(others.get(0)) + "}")).isEqualTo(404);
        assertThat(jdbc.queryForObject(host, Long.class, mine)).isNull();
        change("{\"meetupId\":" + mine + ",\"host\":{\"guestId\":" + key(others.get(0)) + ",\"seats\":9}}");
        assertThat(guests(theirs)).isEqualTo(others);

        long own = key(guests(mine).get(0));
        change("{\"meetupId\":" + mine + ",\"hostGuestId\":" + own + "}");
        assertThat(jdbc.queryForObject(host, Long.class, mine)).isEqualTo(own);
        change("{\"meetupId\":" + mine + ",\"host\":{\"seats\":9}}");
        assertThat(column(guests(mine), "SEATS")).containsExactly(1);
    }

    @Test
    @DisplayName("an update by condition: a guest is changed in the meet-up that has it, the others get their own")
    void byCondition() throws Exception {
        String place = "p-" + UUID.randomUUID();
        long kim = subscriber("kim");
        long first = meetup(guest(kim, 1));
        long second = meetup(guest(kim, 2));
        jdbc.update("update brd_meetup set place = ? where meetup_id in (?, ?)", place, first, second);
        List<Map<String, Object>> before = guests(second);
        long guest = key(guests(first).get(0));

        MeetupDTO dto = json.readValue("{\"guests\":[{\"guestId\":" + guest + ",\"subscriberId\":" + kim
                + ",\"seats\":9}]}", MeetupDTO.class);
        MeetupSrchDTO where = new MeetupSrchDTO();
        where.setPlace(place);
        assertThat(service.updateBySpecification(dto, where)).isEqualTo(2);

        assertThat(guests(first)).hasSize(1);
        assertThat(key(guests(first).get(0))).isEqualTo(guest);
        assertThat(column(guests(first), "SEATS")).containsExactly(9);
        assertThat(column(guests(second), "SEATS")).containsExactly(9);
        assertThat(key(guests(second).get(0))).isNotIn(guest, key(before.get(0)));
    }

    @Test
    @DisplayName("a refused update leaves the guests as stored, in what its transaction reads too")
    void aRefusedUpdateChangesNoGuest() throws Exception {
        long id = meetup(guest(subscriber("kim"), 1), guest(subscriber("lee"), 2));
        List<Map<String, Object>> before = guests(id);
        MeetupDTO dto = json.readValue("{\"meetupId\":" + id + ",\"guests\":[{\"guestId\":" + key(before.get(0))
                + ",\"seats\":9},{\"subscriberId\":-1,\"seats\":1}]}", MeetupDTO.class);
        tx.executeWithoutResult(s -> {
            assertThatThrownBy(() -> service.update(dto)).isInstanceOf(InvariantViolationException.class);
            assertThat(service.findById(id).orElseThrow().getGuests()).extracting("seats").containsExactlyInAnyOrder(1, 2);
            s.setRollbackOnly();
        });
        assertThat(guests(id)).isEqualTo(before);
    }
}
