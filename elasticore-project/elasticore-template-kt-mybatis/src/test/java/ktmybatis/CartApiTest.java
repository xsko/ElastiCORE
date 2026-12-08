package ktmybatis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The cart: an aggregate over MyBatis in Kotlin, layered. Its members (the
 * basket's lines) are written, replaced and deleted with it by the generated
 * Kotlin service; another root (a tag) is read with it through an id field.
 */
@SpringBootTest(classes = MyBatisSampleApp.class)
@AutoConfigureMockMvc
public class CartApiTest {

    private static final String API = "/api/cart";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    public void theMembersAreWrittenReplacedAndDeletedWithTheirRoot() throws Exception {
        JsonNode basket = body(perform(post(API + "/basket").contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"weekly\",\"lines\":[{\"qty\":2,\"note\":\"milk\"},{\"qty\":1,\"note\":\"bread\"}]}"),
                200));
        String id = basket.get("basketId").asText();
        // @genid: the service made the key.
        assertFalse(id.isEmpty(), basket.toString());
        assertEquals(2, basket.get("lines").size(), basket.toString());
        assertEquals(2, count(id));
        // The member's creation time, stamped as JPA's auditing did.
        assertEquals(0, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM basket_line WHERE basket_basket_id = ? AND created_at IS NULL", Integer.class, id));

        // Another root, read with the basket through its id field (@joinBy).
        JsonNode tag = body(perform(post(API + "/tag").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"food\",\"basketId\":\"" + id + "\"}"), 200));
        assertEquals(id, tag.get("basketId").asText(), tag.toString());

        JsonNode read = body(perform(get(API + "/basket/" + id), 200));
        assertEquals("weekly", read.get("label").asText(), read.toString());
        assertEquals(2, read.get("lines").size(), read.toString());

        // The lines the request sends replace the ones the basket had.
        JsonNode updated = body(perform(put(API + "/basket").contentType(MediaType.APPLICATION_JSON)
                .content("{\"basketId\":\"" + id + "\",\"lines\":[{\"qty\":5,\"note\":\"eggs\"}]}"), 200));
        assertEquals(1, updated.get("lines").size(), updated.toString());
        assertEquals("weekly", updated.get("label").asText(), "what the update did not send is kept");
        assertEquals(1, count(id));
        assertEquals("eggs", jdbc.queryForObject(
                "SELECT note FROM basket_line WHERE basket_basket_id = ?", String.class, id));

        // An update that sends no lines keeps them.
        perform(put(API + "/basket").contentType(MediaType.APPLICATION_JSON)
                .content("{\"basketId\":\"" + id + "\",\"label\":\"monthly\"}"), 200);
        assertEquals(1, count(id));

        // Deleted: the members with their root.
        perform(delete(API + "/tag/" + tag.get("tagId").asLong()), 200);
        perform(delete(API + "/basket/" + id), 200);
        perform(get(API + "/basket/" + id), 404);
        assertEquals(0, count(id));
    }

    private int count(String basket) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM basket_line WHERE basket_basket_id = ?", Integer.class, basket);
    }

    private MvcResult perform(MockHttpServletRequestBuilder request, int status) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertEquals(status, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        return result;
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }
}
