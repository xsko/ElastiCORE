package ddd;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.graphql.tester.AutoConfigureHttpGraphQlTester;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Invite says @jsonview on its meta line and @view on its fields, and its guest - a value object - has a masked phone.
 * Every answer there is keeps to both, REST and GraphQL, and a request writes only what its operation reads - with
 * Spring Boot's own setting, under which a controller that named a view would answer an empty page.
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureHttpGraphQlTester
class InviteViewApiTest {

    private static final String INVITES = "/api/v1/board/invite";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private HttpGraphQlTester graphql;

    private JsonNode send(MockHttpServletRequestBuilder request, JsonNode body) throws Exception {
        MockHttpServletResponse res = mvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                        .content(body == null ? "" : body.toString()))
                .andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(200);
        return res.getContentAsString().isEmpty() ? null : json.readTree(res.getContentAsString());
    }

    /** A request that says every field there is. */
    private ObjectNode whole(String code) {
        ObjectNode body = json.createObjectNode();
        body.put("code", code).put("inviter", "kim").put("reply", "r-" + code).put("opened", 77).put("note", "n");
        body.putObject("guest").put("name", "Hong").put("phone", "010-1234-5678");
        body.putArray("topics").addObject().put("title", "news").put("weight", 5);
        return body;
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("select * from brd_invite where invite_id = ?", id);
    }

    private void shown(JsonNode invite) {
        assertThat(invite.has("code")).as(invite.toString()).isFalse();
        // What says nothing of a view is there, and what is nested: under a view named on the method neither would be.
        assertThat(invite.path("note").asText()).as(invite.toString()).isEqualTo("n");
        assertThat(invite.path("guest").path("name").asText()).isEqualTo("Hong");
        assertThat(invite.path("guest").path("phone").asText()).isEqualTo("010-****-5678");
        assertThat(invite.path("topics").get(0).path("title").asText()).isEqualTo("news");
        assertThat(invite.path("topics").get(0).has("weight")).as(invite.toString()).isFalse();
    }

    @Test
    @DisplayName("no answer has a field without the read view, and each has the rest")
    void everyAnswerKeepsToTheViews() throws Exception {
        assertThat(json.isEnabled(MapperFeature.DEFAULT_VIEW_INCLUSION)).isFalse();

        JsonNode created = send(post(INVITES), whole("answers"));
        long id = created.path("inviteId").asLong();
        shown(created);
        assertThat(row(id)).containsEntry("CODE", "answers");
        shown(send(get(INVITES + "/" + id), null));
        JsonNode page = send(post(INVITES + "/search"), json.createObjectNode().put("inviteId", id));
        assertThat(page.path("totalElements").asLong()).isEqualTo(1);
        shown(page.path("content").get(0));
        shown(send(put(INVITES), json.createObjectNode().put("inviteId", id).put("reply", "yes")));
        shown(send(post(INVITES + "/" + id + "/accept"), null));

        String csv = mvc.perform(post(INVITES + "/export").contentType(MediaType.APPLICATION_JSON)
                        .accept("text/csv").content("{\"search\":{\"inviteId\":" + id + "}}"))
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("inviter").contains("010-****-5678")
                .doesNotContain("code").doesNotContain("weight").doesNotContain("1234");
    }

    @Test
    @DisplayName("a create and an update each write what their view reads")
    void aRequestIsReadByItsOperation() throws Exception {
        long id = send(post(INVITES), whole("first")).path("inviteId").asLong();
        // The reply is required, and an update's: a create is not refused for it, and stores the default.
        assertThat(row(id)).containsEntry("CODE", "first").containsEntry("INVITER", "kim")
                .containsEntry("REPLY", "none").containsEntry("OPENED", null);
        assertThat(weight(id)).isEqualTo(5);

        ObjectNode update = whole("second").put("inviteId", id).put("inviter", "lee");
        update.remove("topics");
        JsonNode updated = send(put(INVITES), update);
        assertThat(updated.path("reply").asText()).isEqualTo("r-second");
        assertThat(row(id)).containsEntry("CODE", "first").containsEntry("INVITER", "kim")
                .containsEntry("REPLY", "r-second").containsEntry("OPENED", null);

        send(put(INVITES + "/batch"), json.createArrayNode().add(whole("third").put("inviteId", id)));
        assertThat(row(id)).containsEntry("CODE", "first").containsEntry("REPLY", "r-third");
    }

    private Object weight(long id) {
        return jdbc.queryForObject("select weight from brd_invite_topic where invite_invite_id = ?", Object.class, id);
    }

    @Test
    @DisplayName("the masked phone of the guest sent back as shown keeps the stored one")
    void aMaskedPartSentBackKeepsTheStoredOne() throws Exception {
        long id = send(post(INVITES), whole("guest")).path("inviteId").asLong();
        assertThat(row(id)).containsEntry("PHONE", "010-1234-5678");

        ObjectNode sent = (ObjectNode) send(get(INVITES + "/" + id), null);
        sent.remove("topics");
        ((ObjectNode) sent.path("guest")).put("name", "Hong G.");
        send(put(INVITES), sent);
        assertThat(row(id)).containsEntry("PHONE", "010-1234-5678").containsEntry("NAME", "Hong G.");

        ((ObjectNode) sent.path("guest")).put("phone", "010-9999-0000");
        JsonNode updated = send(put(INVITES), sent);
        assertThat(updated.path("guest").path("phone").asText()).isEqualTo("010-****-0000");
        assertThat(row(id)).containsEntry("PHONE", "010-9999-0000");
    }

    @Test
    @DisplayName("a member held as one is read with its root: by the update's view if it stands, by the create's if it is new")
    void aMemberHeldAsOneIsReadWithItsRoot() throws Exception {
        String folders = "/api/v1/board/folder";
        ObjectNode folder = json.createObjectNode().put("name", "f");
        folder.putObject("cover").put("title", "t").put("code", "C-1").put("approvedBy", "me");
        long id = send(post(folders), folder).path("folderId").asLong();
        assertThat(cover(id)).containsEntry("TITLE", "t").containsEntry("CODE", "C-1").containsEntry("APPROVED_BY", null);

        folder.put("folderId", id);
        folder.putObject("cover").put("title", "t2").put("code", "C-2").put("approvedBy", "me");
        send(put(folders), folder);
        assertThat(cover(id)).containsEntry("TITLE", "t2").containsEntry("CODE", "C-1").containsEntry("APPROVED_BY", null);

        // What no request sets (approvedBy) is in no input of the schema.
        graphql.document("mutation { updateFolder(input: {folderId: " + id
                        + ", cover: {title: \"t3\", code: \"C-3\"}}) { folderId } }")
                .execute()
                .path("updateFolder.folderId")
                .entity(Long.class)
                .isEqualTo(id);
        assertThat(cover(id)).containsEntry("TITLE", "t3").containsEntry("CODE", "C-1").containsEntry("APPROVED_BY", null);

        long bare = send(post(folders), json.createObjectNode().put("name", "g")).path("folderId").asLong();
        send(put(folders), folder.put("folderId", bare));
        assertThat(cover(bare)).containsEntry("TITLE", "t2").containsEntry("CODE", "C-2").containsEntry("APPROVED_BY", null);
    }

    private Map<String, Object> cover(long folderId) {
        return jdbc.queryForMap("select c.* from brd_cover c join brd_folder f on f.cover_cover_id = c.cover_id"
                + " where f.folder_id = ?", folderId);
    }

    @Test
    @DisplayName("GraphQL answers what REST answers, and its mutations write what REST's requests do")
    void graphQlKeepsToTheSame() throws Exception {
        Long id = graphql.document("mutation { createInvite(input: {code: \"ql\", inviter: \"kim\", reply: \"r\","
                        + " guest: {name: \"Hong\", phone: \"010-1234-5678\"}, topics: [{title: \"news\", weight: 5}]})"
                        + " { inviteId guest { phone } } }")
                .execute()
                .path("createInvite.guest.phone").entity(String.class).isEqualTo("010-****-5678")
                .path("createInvite.inviteId").entity(Long.class).get();
        assertThat(row(id)).containsEntry("CODE", "ql").containsEntry("REPLY", "none")
                .containsEntry("PHONE", "010-1234-5678");

        graphql.document("mutation { updateInvite(input: {inviteId: " + id + ", code: \"x\", inviter: \"lee\","
                        + " reply: \"yes\"}) { reply inviter } }")
                .execute()
                .path("updateInvite.reply").entity(String.class).isEqualTo("yes")
                .path("updateInvite.inviter").entity(String.class).isEqualTo("kim");
        assertThat(row(id)).containsEntry("CODE", "ql");

        graphql.document("{ invites(search: {inviteId: " + id + "}) { content { guest { name phone } topics { title } } } }")
                .execute()
                .path("invites.content[0].guest.phone").entity(String.class).isEqualTo("010-****-5678")
                .path("invites.content[0].topics[0].title").entity(String.class).isEqualTo("news");

        // What no answer shows is no field of the type.
        for (String hidden : new String[] {"code", "topics { weight }"}) {
            graphql.document("{ invite(inviteId: " + id + ") { " + hidden + " } }")
                    .execute()
                    .errors()
                    .satisfy(errors -> assertThat(errors).isNotEmpty()
                            .allSatisfy(e -> assertThat(e.getMessage()).contains("FieldUndefined")));
        }

        // Subscriber.email, masked in the DTO itself.
        Long subscriber = graphql.document("mutation { createSubscriber(input: {nickname: \"ql\","
                        + " email: \"reader@example.com\"}) { subscriberId } }")
                .execute().path("createSubscriber.subscriberId").entity(Long.class).get();
        graphql.document("{ subscriber(subscriberId: " + subscriber + ") { email } }")
                .execute()
                .path("subscriber.email").entity(String.class).isEqualTo("re****@example.com");
    }
}
