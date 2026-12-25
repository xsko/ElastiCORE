package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

/** An answer says the same in each format the web layer speaks, and a request is read alike: JSON, YAML and XML here. */
class FormatsTest extends Behavior {

    private static final String YAML = "application/yaml";
    private static final String XML = "application/xml";
    private static final String JSON = "application/json";

    private static final ObjectMapper FROM_YAML = Jackson2ObjectMapperBuilder.yaml().build();
    private static final ObjectMapper FROM_XML = Jackson2ObjectMapperBuilder.xml().build();
    private static final ObjectMapper FROM_JSON = Jackson2ObjectMapperBuilder.json().build();

    /** YAML is compared whole; XML by the fields named, as it has texts only and a list inside an element of its name. */
    private void saysTheSame(String method, String path, String body, String... fields) throws Exception {
        JsonNode json = FROM_JSON.readTree(exchange(VISITOR, method, path, JSON, body, JSON));
        assertThat(FROM_YAML.readTree(exchange(VISITOR, method, path, JSON, body, YAML))).isEqualTo(json);
        JsonNode xml = FROM_XML.readTree(exchange(VISITOR, method, path, JSON, body, XML));
        for (String field : fields) {
            assertThat(json.findValuesAsText(field)).as(field + " in " + json).isNotEmpty();
            assertThat(xml.findValuesAsText(field)).as(field).isEqualTo(json.findValuesAsText(field));
        }
    }

    private long goods(String name) {
        return post(VISITOR, "/shop/goods", of("name", name, "price", 10, "tel", "010-1234-5678", "soldOn", "2026-01-31"))
                .is(200)
                .id("goodsId");
    }

    @Test
    @DisplayName("one row and a list of them")
    void aRowAndAList() throws Exception {
        String name = "formats " + System.nanoTime();
        long id = goods(name);
        goods(name);

        assertThat(get(VISITOR, "/shop/goods/" + id).is(200).at("tel").asText()).isEqualTo("010-****-5678");
        saysTheSame("GET", "/shop/goods/" + id, null, "name", "price", "tel", "soldOn", "stock", "active");
        saysTheSame("POST", "/shop/goods/search", "{\"name\":\"" + name + "\"}", "name", "price", "tel", "soldOn", "stock");
    }

    @Test
    @DisplayName("a value object and members")
    void whatTheRowHolds() throws Exception {
        long goods = goods("held");
        Map<String, Object> line = of(goodsRef(), goods, "quantity", 1, "tel", "010-1111-2222");
        Answer order = post(VISITOR, "/shop/order", of("memo", "m", "phone", "010-3333-4444",
                "home", of("city", "Seoul", "tel", "02-555-6666"), "lines", list(line, line))).is(200);

        saysTheSame("GET", "/shop/order/" + order.id("orderId"), null, "memo", "phone");
    }

    @Test
    @DisplayName("an answer sent back in its own format changes nothing but the field that was changed")
    void sentBack() {
        long id = goods("sent back");
        Map<String, Object> before = stored.row("goods", "goodsId", id);

        String yaml = exchange(VISITOR, "GET", "/shop/goods/" + id, null, null, YAML);
        exchange(VISITOR, "PUT", "/shop/goods", YAML, yaml.replace("sent back", "in YAML"), YAML);
        assertThat(stored.row("goods", "goodsId", id))
                .containsEntry("name", "in YAML")
                .containsEntry("tel", before.get("tel"))
                .containsEntry("soldOn", before.get("soldOn"));

        String xml = exchange(VISITOR, "GET", "/shop/goods/" + id, null, null, XML);
        exchange(VISITOR, "PUT", "/shop/goods", XML, xml.replace("in YAML", "in XML"), XML);
        assertThat(stored.row("goods", "goodsId", id))
                .containsEntry("name", "in XML")
                .containsEntry("tel", before.get("tel"))
                .containsEntry("soldOn", before.get("soldOn"));
    }
}
