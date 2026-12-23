package dddmybatis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.springboot3.security.SessionCurrentUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * What the server decides on a create is not the request's, in the service behind the ports as in the others: the key
 * the database generates, and the owner of a row whose owner field is readonly (Remark).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ServerDecidesApiTest {

    private static final String CUSTOMERS = "/api/v1/shop/customer";
    private static final String REMARKS = "/api/v1/shop/remark";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    private JsonNode send(MockHttpServletRequestBuilder request, String body) throws Exception {
        MockHttpServletResponse answer = mvc.perform(
                        request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn()
                .getResponse();
        assertThat(answer.getStatus()).as(answer.getContentAsString()).isEqualTo(200);
        return json.readTree(answer.getContentAsString());
    }

    @Test
    @DisplayName("a key the client sends for a generated one is dropped, and the row is made under its own")
    void aSentKeyIsNotTheRows() throws Exception {
        JsonNode made = send(
                post(CUSTOMERS),
                "{\"customerId\":987654,\"firstName\":\"Ke\",\"lastName\":\"Y\",\"email\":\"key@example.com\"}");
        assertThat(made.path("customerId").asLong()).as(made.toString()).isPositive().isNotEqualTo(987654L);
    }

    @Test
    @DisplayName("a readonly owner is whoever is signed in when the row is made")
    void theOwnerIsWhoeverMadeIt() throws Exception {
        JsonNode made = send(post(REMARKS).sessionAttr(SessionCurrentUser.ID, 7L), "{\"text\":\"mine\",\"writerId\":8}");
        assertThat(made.path("writerId").asLong()).as(made.toString()).isEqualTo(7L);
        String path = REMARKS + "/" + made.path("remarkId").asLong();
        assertThat(read(path, 7L)).as("the writer reads it").isEqualTo(200);
        assertThat(read(path, 8L)).as("nobody else does").isEqualTo(404);
    }

    private int read(String path, long caller) throws Exception {
        return mvc.perform(get(path).sessionAttr(SessionCurrentUser.ID, caller))
                .andReturn()
                .getResponse()
                .getStatus();
    }
}
