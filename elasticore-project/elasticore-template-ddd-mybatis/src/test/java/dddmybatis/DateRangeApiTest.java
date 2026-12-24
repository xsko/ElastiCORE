package dddmybatis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/** A date searched with both ends answers the days between them, the last one too - and used to answer the day after. */
@SpringBootTest
@AutoConfigureMockMvc
class DateRangeApiTest {

    private static final String PRODUCTS = "/api/v1/shop/product";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    private JsonNode send(String path, String body) throws Exception {
        MockHttpServletResponse answer = mvc.perform(
                        post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn()
                .getResponse();
        assertThat(answer.getStatus()).as(answer.getContentAsString()).isEqualTo(200);
        return json.readTree(answer.getContentAsString());
    }

    @Test
    @DisplayName("a date range answers its first day to its last, and not the day after")
    void aDateRangeEndsOnItsLastDay() throws Exception {
        for (String day : new String[] {"2031-01-01", "2031-01-31", "2031-02-01"}) {
            send(
                    PRODUCTS,
                    "{\"name\":\"range " + day + "\",\"sku\":\"range " + day + "\",\"price\":10.00,\"launchDate\":\""
                            + day + "\"}");
        }
        assertThat(launched("\"launchDateFrom\":\"2031-01-01\",\"launchDateTo\":\"2031-01-31\""))
                .containsExactlyInAnyOrder("2031-01-01", "2031-01-31");
        assertThat(launched("\"launchDateFrom\":\"2031-01-31\",\"launchDateTo\":\"2031-01-31\""))
                .containsExactly("2031-01-31");
        // With one end, as it was.
        assertThat(launched("\"launchDateFrom\":\"2031-01-31\"")).containsExactlyInAnyOrder("2031-01-31", "2031-02-01");
        assertThat(launched("\"launchDateTo\":\"2031-01-31\"")).containsExactlyInAnyOrder("2031-01-01", "2031-01-31");
    }

    private List<String> launched(String range) throws Exception {
        JsonNode page = send(PRODUCTS + "/search", "{\"name\":\"range\",\"pageSize\":50," + range + "}");
        List<String> days = new ArrayList<>();
        for (JsonNode row : page.path("content")) days.add(row.path("launchDate").asText());
        return days;
    }
}
