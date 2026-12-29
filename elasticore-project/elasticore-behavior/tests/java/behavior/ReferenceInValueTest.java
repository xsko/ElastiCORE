package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.util.ClassUtils;

/**
 * The entity a value object refers to, in an answer that holds the value itself: its key and its plain fields, each as the
 * entity's own API shows it, and nothing else - whatever marks the others have.
 */
class ReferenceInValueTest extends Behavior {

    private long warden;

    /** What the entity's own API answers of the fields the reference may show, by their names in the class. */
    private Map<String, JsonNode> plain;

    /** The fields such a reference has, by their names in the class. */
    private static List<String> plainNames() {
        List<String> names = new ArrayList<>(List.of("wardenId", "name", "born", "medal"));
        for (String field : EveryMarkTest.FIELDS) if (EveryMarkTest.asItIs(field)) names.add(field);
        assertThat(names).hasSize(13);
        // The id a domain model has beside a relation; the relation itself is not there.
        if (!LAYERED) names.add("bossWardenId");
        return names;
    }

    private void aWardenWithEveryMark() {
        valuesHoldValues();
        Assumptions.assumeTrue(EveryMarkTest.WHOLE, "the DTO of the value, in layered JPA, holds the entity's DTO");
        Map<String, Object> body = of("name", "warden " + System.nanoTime(), "secret", "Secret-1", "rank", "RANK-1");
        body.putAll(of("phone", "010-1234-5678", "hint", "HINT-1", "born", "2026-12-25"));
        body.putAll(
                of("medal", of("shape", "round", "metal", "tin"), "cabinet", of("shelf", "SHELF-1", "lock", "LOCK-1")));
        for (String field : EveryMarkTest.FIELDS) body.put(EveryMarkTest.inJson(field), "k-" + field);
        body.put(
                "bossWardenId",
                post(ADMIN, "/shop/warden", of("name", "boss")).is(200).id("wardenId"));
        warden = post(ADMIN, "/shop/warden", body).is(200).id("wardenId");
        // Those no request sets.
        for (String field : EveryMarkTest.FIELDS) stored.set("warden", "wardenId", warden, field, "k-" + field);

        JsonNode itself = get(VISITOR, "/shop/warden/" + warden).is(200).body();
        plain = new TreeMap<>();
        List<String> marked = List.of(EveryMarkTest.FIELDS);
        for (String field : plainNames()) {
            plain.put(field, itself.path(marked.contains(field) ? EveryMarkTest.inJson(field) : field));
        }
        assertThat(plain.values()).noneMatch(v -> v.isMissingNode() || v.isNull());
    }

    @Test
    @DisplayName(
            "a value with a DTO of its own takes the key of the reference it has from the class above, and keeps it where none is sent")
    void theKeyInADtoOfTheValue() {
        valuesHoldValues();
        Assumptions.assumeTrue(
                LAYERED && !"mongo".equals(STORE),
                "the DTO of a value is layered's over JPA: layered MongoDB carries the value object itself in its DTO");
        long first = post(ADMIN, "/shop/warden", of("name", "first")).is(200).id("wardenId");
        long second = post(ADMIN, "/shop/warden", of("name", "second")).is(200).id("wardenId");

        long id = post(VISITOR, "/shop/wharf", of("buoy", of("label", "north", "wardenWardenId", first)))
                .is(200)
                .id("wharfId");
        isTended(id, "north", first);
        put(VISITOR, "/shop/wharf", of("wharfId", id, "buoy", of("label", "south")))
                .is(200);
        isTended(id, "south", first);
        put(VISITOR, "/shop/wharf", of("wharfId", id, "buoy", of("label", "east", "wardenWardenId", second)))
                .is(200);
        isTended(id, "east", second);
    }

    private void isTended(long wharf, String label, long by) {
        JsonNode buoy = get(VISITOR, "/shop/wharf/" + wharf).is(200).at("buoy");
        assertThat(buoy.path("label").asText()).as(buoy.toString()).isEqualTo(label);
        assertThat(buoy.path("wardenWardenId").asLong()).as(buoy.toString()).isEqualTo(by);
    }

    private Map<String, Object> stand(String city) {
        return of("city", city, "warden", of("wardenId", warden), "deputy", of("wardenId", warden));
    }

    private long duty(String name) {
        Map<String, Object> watch = of("label", "w", "stand", stand("Busan"), "helpers", list(of("wardenId", warden)));
        return post(VISITOR, "/shop/duty", of("name", name, "stand", stand("Seoul"), "watch", watch))
                .is(200)
                .id("dutyId");
    }

    /** The value's own reference, one it takes over from an @abstract class, and one of a list. */
    private void isPlain(JsonNode duty, JsonNode watch) {
        isPlain(duty.path("stand").path("warden"));
        isPlain(duty.path("stand").path("deputy"));
        isPlain(watch.path("stand").path("warden"));
        isPlain(watch.path("stand").path("deputy"));
        // MongoDB has no @ManyToMany yet (env guide, "Not yet").
        if (!"mongo".equals(STORE)) {
            assertThat(watch.path("helpers")).hasSize(1);
            isPlain(watch.path("helpers").get(0));
        }
    }

    private void isPlain(JsonNode said) {
        Map<String, JsonNode> fields = new TreeMap<>();
        said.fields().forEachRemaining(f -> fields.put(f.getKey(), f.getValue()));
        assertThat(fields).isEqualTo(plain);
    }

    @Test
    @DisplayName("a read, a search and an export have the key and the plain fields, in a value and in a value of it")
    void anAnswerHasThePlainFields() {
        aWardenWithEveryMark();
        String name = "duty " + System.nanoTime();
        long id = duty(name);

        JsonNode read = get(VISITOR, "/shop/duty/" + id).is(200).body();
        isPlain(read, read.path("watch"));
        JsonNode updated = put(VISITOR, "/shop/duty", of("dutyId", id, "name", name))
                .is(200)
                .body();
        isPlain(updated, updated.path("watch"));
        JsonNode found = post(VISITOR, "/shop/duty/search", of("name", name))
                .is(200)
                .at("content")
                .get(0);
        isPlain(found, found.path("watch"));

        String file = post(VISITOR, "/shop/duty/export", of("search", of("name", name)))
                .is(200)
                .text();
        assertThat(file)
                .contains("k-pl", "k-ro", name)
                .doesNotContain("pbkdf2", "RANK-1", "-1234", "HINT-1", "SHELF-1", "LOCK-1");
        for (String field : EveryMarkTest.FIELDS) {
            if (!EveryMarkTest.asItIs(field)) assertThat(file).doesNotContain("k-" + field);
        }
    }

    /** Where the other system is: what it was sent last. */
    private static final class Other implements AutoCloseable {
        private final HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        private volatile String sent;

        Other() throws IOException {
            server.createContext("/warden", call -> {
                sent = new String(call.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                byte[] ok = "ok".getBytes(StandardCharsets.UTF_8);
                call.sendResponseHeaders(200, ok.length);
                call.getResponseBody().write(ok);
                call.close();
            });
            server.start();
            System.setProperty(
                    "shop.WardenMail.url",
                    "http://localhost:" + server.getAddress().getPort());
        }

        @Override
        public void close() {
            System.clearProperty("shop.WardenMail.url");
            server.stop(0);
        }
    }

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("a port sends the same of a row its body refers to, and the body's own fields")
    void aPortSendsThePlainFieldsOfARow() throws Exception {
        valuesHoldValues();
        Class<?> type = portNamed("WardenMail");
        Object port = context.getBean(type);
        for (Method send : type.getMethods()) {
            Object boss = rowOf(send.getParameterTypes()[0], "k-");
            Object body = rowOf(send.getParameterTypes()[0], "o-");
            set(body, "boss", boss);
            try (Other other = new Other()) {
                send.invoke(port, body);
                boolean form = send.getName().equals("form");
                JsonNode sent = form
                        ? json.readTree(URLDecoder.decode(
                                other.sent.replaceAll("(?:^|.*&)boss=([^&]*).*", "$1"), StandardCharsets.UTF_8))
                        : json.readTree(other.sent).path("boss");
                List<String> names = new ArrayList<>();
                sent.fieldNames().forEachRemaining(names::add);
                assertThat(names).containsExactlyInAnyOrderElementsOf(plainNames());
                assertThat(sent.path("name").asText()).isEqualTo("k-name");
                // The body's own fields go out, one no answer shows too: the build names those (a DSL warning).
                assertThat(other.sent).contains("o-name", "o-pl", "o-secret");
            }
        }
    }

    /** The port's interface. The class Spring says of the bean is the interface until the bean is made, and the proxy's from then on. */
    private Class<?> portNamed(String name) {
        return Arrays.stream(context.getBeanDefinitionNames())
                .map(context::getType)
                .filter(Objects::nonNull)
                .flatMap(type -> Arrays.stream(ClassUtils.getAllInterfacesForClass(type)))
                .filter(type -> type.getSimpleName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    /** A row of the class, each text of it the prefix and the field's name. */
    private static Object rowOf(Class<?> type, String prefix) throws Exception {
        Constructor<?> made = type.getDeclaredConstructor();
        made.setAccessible(true);
        Object row = made.newInstance();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (field.getType() != String.class || Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                field.set(row, prefix + field.getName());
            }
        }
        return row;
    }

    private static void set(Object row, String name, Object value) throws Exception {
        for (Class<?> c = row.getClass(); c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (!field.getName().equals(name)) continue;
                field.setAccessible(true);
                field.set(row, value);
                return;
            }
        }
        throw new AssertionError(row.getClass() + " has no field " + name);
    }

    @Test
    @DisplayName(
            "a value held twice has the list of each place apart, and a row sent back as read adds nothing to them")
    void aListForEachPlace() {
        Assumptions.assumeFalse("mongo".equals(STORE), "MongoDB has no @ManyToMany yet (env guide, Not yet)");
        aWardenWithEveryMark();
        long other = post(ADMIN, "/shop/warden", of("name", "other")).is(200).id("wardenId");
        Map<String, Object> watch = of("label", "w", "helpers", list(of("wardenId", warden)));
        Map<String, Object> spare = of("label", "s", "helpers", list(of("wardenId", other), of("wardenId", warden)));
        long id = post(VISITOR, "/shop/duty", of("name", "twice", "watch", watch, "spare", spare))
                .is(200)
                .id("dutyId");
        for (int i = 0; i < 3; i++) {
            Answer read = get(VISITOR, "/shop/duty/" + id).is(200);
            assertThat(read.at("watch").path("helpers").findValuesAsText("wardenId"))
                    .containsExactly(String.valueOf(warden));
            assertThat(read.at("spare").path("helpers").findValuesAsText("wardenId"))
                    .containsExactlyInAnyOrder(String.valueOf(other), String.valueOf(warden));
            put(VISITOR, "/shop/duty", sentBack(read, "name", "twice " + i)).is(200);
        }
    }

    @Test
    @DisplayName("a row that is not there is not found, at every depth and in a list, and the row is as it was")
    void aRowThatIsNotThere() {
        aWardenWithEveryMark();
        Assumptions.assumeFalse(LAYERED, "the layered code finds out at the foreign key");
        long id = duty("duty " + System.nanoTime());
        JsonNode before = get(VISITOR, "/shop/duty/" + id).is(200).body();

        Map<String, Object> none = of("wardenId", 987654321);
        Map<String, Map<String, Object>> cases = new TreeMap<>();
        cases.put("stand.warden", of("stand", of("city", "Jeju", "warden", none)));
        cases.put("stand.deputy", of("stand", of("city", "Jeju", "deputy", none)));
        cases.put("watch.stand.warden", of("watch", of("stand", of("warden", none))));
        cases.put("spare.helpers", of("spare", of("helpers", list(of("wardenId", warden), none))));
        cases.forEach((way, body) -> {
            assertThat(post(VISITOR, "/shop/duty", body).is(404).at("code").asText())
                    .isEqualTo("reference.Duty." + way);
            body.put("dutyId", id);
            Answer refused = put(VISITOR, "/shop/duty", body).is(404);
            assertThat(refused.at("detail").asText()).isEqualTo("Warden 987654321 does not exist");
        });
        Map<String, Object> noKey = of("dutyId", id, "stand", of("city", "Jeju", "warden", of("name", "x")));
        assertThat(put(VISITOR, "/shop/duty", noKey).is(400).at("detail").asText())
                .contains("stand.warden", "wardenId");

        assertThat(get(VISITOR, "/shop/duty/" + id).is(200).body()).isEqualTo(before);
    }

    @Test
    @DisplayName("GraphQL's schema has the same fields of it, and answers them")
    void graphQlHasThePlainFields() {
        aWardenWithEveryMark();
        long id = duty("duty " + System.nanoTime());

        JsonNode type = graphQl(VISITOR, "{ __type(name: \"StandWarden\") { fields { name } } }")
                .path("__type")
                .path("fields");
        assertThat(type.findValuesAsText("name")).containsExactlyInAnyOrderElementsOf(plain.keySet());
        JsonNode said = graphQl(
                        VISITOR,
                        "{ duty(dutyId: " + id + ") { stand { warden { wardenId name pl medal { shape } } } } }")
                .at("/duty/stand/warden");
        assertThat(said.path("pl").asText()).isEqualTo("k-pl");
        assertThat(said.path("name")).isEqualTo(plain.get("name"));
        assertThat(said.path("medal").path("shape").asText()).isEqualTo("round");
    }

    @Test
    @DisplayName("a request says which entity it is, and writes nothing of it")
    void aRequestWritesNothingOfIt() {
        aWardenWithEveryMark();
        long id = duty("duty " + System.nanoTime());
        Map<String, Object> before = stored.row("warden", "wardenId", warden);

        Map<String, Object> forged =
                of("wardenId", warden, "name", "forged", "pl", "forged", "ro", "forged", "wo", "forged");
        put(VISITOR, "/shop/duty", of("dutyId", id, "stand", of("city", "Jeju", "warden", forged, "deputy", forged)))
                .is(200);

        assertThat(stored.row("warden", "wardenId", warden)).isEqualTo(before);
        JsonNode read = get(VISITOR, "/shop/duty/" + id).is(200).body().path("stand");
        assertThat(read.path("city").asText()).isEqualTo("Jeju");
        isPlain(read.path("warden"));
        isPlain(read.path("deputy"));
    }
}
