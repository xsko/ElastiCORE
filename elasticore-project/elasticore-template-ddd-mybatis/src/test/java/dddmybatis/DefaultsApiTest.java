package dddmybatis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.sample.dddmybatis.shop.application.ProductService;
import io.elasticore.sample.dddmybatis.shop.application.dto.ProductDTO;
import io.elasticore.sample.dddmybatis.shop.application.dto.ProductSrchDTO;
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
 * A @default is given where a row is made and nowhere else: an update that names only the name used to put the stock
 * back to 0, because the DTO carried the default and sent it.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DefaultsApiTest {

    private static final String PRODUCTS = "/api/v1/shop/product";
    private static final String CATEGORIES = "/api/v1/shop/category";
    private static final String CUSTOMERS = "/api/v1/shop/customer";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private ProductService products;

    private JsonNode send(MockHttpServletRequestBuilder request, String body) throws Exception {
        MockHttpServletResponse answer = mvc.perform(
                        request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn()
                .getResponse();
        assertThat(answer.getStatus()).as(answer.getContentAsString()).isEqualTo(200);
        return json.readTree(answer.getContentAsString());
    }

    private JsonNode read(String path) throws Exception {
        return json.readTree(mvc.perform(get(path)).andReturn().getResponse().getContentAsString());
    }

    private String product(String sku, String more) throws Exception {
        return send(post(PRODUCTS), "{\"name\":\"" + sku + "\",\"sku\":\"" + sku + "\",\"price\":10.00" + more + "}")
                .path("productId")
                .asText();
    }

    private void hasWhatWasSet(String id) throws Exception {
        JsonNode after = read(PRODUCTS + "/" + id);
        assertThat(after.path("stockQuantity").asInt()).as(after.toString()).isEqualTo(40);
        assertThat(after.path("active").asBoolean(true)).as(after.toString()).isFalse();
        assertThat(after.path("rating").asDouble()).as(after.toString()).isEqualTo(4.5);
    }

    @Test
    @DisplayName("a create that leaves a field out stores its default, and the answer shows it")
    void aCreateStoresTheDefault() throws Exception {
        JsonNode made = send(post(PRODUCTS), "{\"name\":\"d1\",\"sku\":\"d1\",\"price\":10.00}");
        assertThat(made.path("stockQuantity").asInt(-1)).as(made.toString()).isZero();
        assertThat(made.path("active").asBoolean()).as(made.toString()).isTrue();
        JsonNode stored = read(PRODUCTS + "/" + made.path("productId").asText());
        assertThat(stored.path("stockQuantity").asInt(-1)).isZero();
        assertThat(stored.path("active").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("an update that leaves the fields out keeps them: one row, a batch, and by condition")
    void anUpdateKeepsWhatItDoesNotSend() throws Exception {
        String id = product("d2", ",\"stockQuantity\":40,\"active\":false,\"rating\":4.5");

        send(put(PRODUCTS), "{\"productId\":\"" + id + "\",\"name\":\"d2 renamed\"}");
        hasWhatWasSet(id);

        mvc.perform(put(PRODUCTS + "/batch")
                .contentType(MediaType.APPLICATION_JSON)
                .content("[{\"productId\":\"" + id + "\",\"name\":\"d2 again\"}]"));
        assertThat(read(PRODUCTS + "/" + id).path("name").asText()).isEqualTo("d2 again");
        hasWhatWasSet(id);

        ProductDTO change = new ProductDTO();
        change.setDescription("by condition");
        ProductSrchDTO search = new ProductSrchDTO();
        search.setSku("d2");
        assertThat(products.updateBySpecification(change, search)).isEqualTo(1);
        assertThat(read(PRODUCTS + "/" + id).path("description").asText()).isEqualTo("by condition");
        hasWhatWasSet(id);
    }

    @Test
    @DisplayName("a required field with a default may be left out of a create")
    void aRequiredFieldWithADefaultMayBeLeftOut() throws Exception {
        JsonNode made = send(post(CATEGORIES), "{\"name\":\"left out\"}");
        assertThat(made.path("sortOrder").asInt(-1)).as(made.toString()).isZero();

        String key = "{\"catId\":" + made.path("catId").asLong();
        send(put(CATEGORIES), key + ",\"sortOrder\":7}");
        assertThat(send(put(CATEGORIES), key + ",\"name\":\"renamed\"}")
                        .path("sortOrder")
                        .asInt())
                .isEqualTo(7);
    }

    @Test
    @DisplayName("a default only the DTO has is given to a new row, and not to an update")
    void theDtosOwnDefaultIsForANewRow() throws Exception {
        JsonNode made = send(post(CATEGORIES), "{\"name\":\"undescribed\"}");
        assertThat(made.path("description").asText()).as(made.toString()).isEqualTo("no description yet");

        String key = "{\"catId\":" + made.path("catId").asLong();
        send(put(CATEGORIES), key + ",\"description\":\"described\"}");
        assertThat(send(put(CATEGORIES), key + ",\"name\":\"renamed\"}")
                        .path("description")
                        .asText())
                .isEqualTo("described");
    }

    @Test
    @DisplayName("a member written through its root keeps what the update of it does not send")
    void aMemberKeepsItsValueToo() throws Exception {
        JsonNode made = send(
                post(CUSTOMERS),
                "{\"firstName\":\"De\",\"lastName\":\"Fault\",\"email\":\"default@example.com\","
                        + "\"vipProfile\":{\"tier\":\"GOLD\",\"discountRate\":10.0}}");
        JsonNode after = send(
                put(CUSTOMERS),
                "{\"customerId\":" + made.path("customerId").asLong() + ",\"vipProfile\":{\"tier\":\"PLATINUM\"}}");
        assertThat(after.path("vipProfile").path("tier").asText()).isEqualTo("PLATINUM");
        assertThat(after.path("vipProfile").path("discountRate").asDouble()).isEqualTo(10.0);
    }

    @Test
    @DisplayName("a root whose fields are locked after its creation takes the default of a required one too")
    void aLockedRootTakesTheDefault() throws Exception {
        JsonNode made =
                send(post(CUSTOMERS), "{\"firstName\":\"Lo\",\"lastName\":\"Cked\",\"email\":\"locked@example.com\"}");
        assertThat(made.path("loyaltyPoints").asInt(-1)).as(made.toString()).isZero();
        // The default did not come along: a locked field sent with another value is refused (422).
        send(put(CUSTOMERS), "{\"customerId\":" + made.path("customerId").asLong() + ",\"phone\":\"010-1111-2222\"}");
    }
}
