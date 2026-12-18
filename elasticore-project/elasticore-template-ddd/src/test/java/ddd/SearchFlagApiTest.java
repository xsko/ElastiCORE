package ddd;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * {@code @searchFlag} over JPA, in Java: the category's {@code topLevel} (isNull on its parent, a many-to-one whose
 * key the row holds) and {@code childless} (isEmpty on its sub-categories) - true asks the condition, false its
 * pair, absent nothing.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SearchFlagApiTest {

    private static final String CATEGORIES = "/api/v1/shop/category";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    private long create(String body) throws Exception {
        MockHttpServletResponse response = mvc.perform(
                        post(CATEGORIES).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn()
                .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return json.readTree(response.getContentAsString()).path("catId").asLong();
    }

    /** The names of the categories the search finds. */
    private List<String> found(String search) throws Exception {
        MockHttpServletResponse response = mvc.perform(
                        post(CATEGORIES + "/search").contentType(MediaType.APPLICATION_JSON).content(search))
                .andReturn()
                .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        // Each row's own name: a row also carries its parent and sub-categories, with names of their own.
        List<String> names = new java.util.ArrayList<String>();
        for (JsonNode row : json.readTree(response.getContentAsString()).path("content")) {
            names.add(row.path("name").asText());
        }
        return names;
    }

    @Test
    @DisplayName("topLevel and childless: true asks the condition, false its pair, absent nothing")
    void eachFlagAsksTrueFalseOrNothing() throws Exception {
        String tag = "flag" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        long root = create("{\"name\":\"" + tag + " root\"}");
        long mid = create("{\"name\":\"" + tag + " mid\",\"parentCategoryCatId\":" + root + "}");
        create("{\"name\":\"" + tag + " leaf\",\"parentCategoryCatId\":" + mid + "}");
        create("{\"name\":\"" + tag + " alone\"}");
        String name = "\"name\":\"" + tag + "\"";

        assertThat(found("{" + name + "}"))
                .containsExactlyInAnyOrder(tag + " root", tag + " mid", tag + " leaf", tag + " alone");

        assertThat(found("{" + name + ",\"topLevel\":true}"))
                .containsExactlyInAnyOrder(tag + " root", tag + " alone");
        assertThat(found("{" + name + ",\"topLevel\":false}"))
                .containsExactlyInAnyOrder(tag + " mid", tag + " leaf");

        assertThat(found("{" + name + ",\"childless\":true}"))
                .containsExactlyInAnyOrder(tag + " leaf", tag + " alone");
        assertThat(found("{" + name + ",\"childless\":false}"))
                .containsExactlyInAnyOrder(tag + " root", tag + " mid");

        // Two flags together, by AND.
        assertThat(found("{" + name + ",\"topLevel\":true,\"childless\":true}")).containsExactly(tag + " alone");
        assertThat(found("{" + name + ",\"topLevel\":false,\"childless\":false}")).containsExactly(tag + " mid");
    }
}
