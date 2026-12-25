package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * What every behaviour test starts from: the generated application of this combination, its API as different callers
 * see it, and what is stored.
 *
 * <p>A test says what the DSL promises, in requests and answers, and runs unchanged over every store, language and
 * architecture. Where the guides state a difference between them, the test asks for the capability by name
 * ({@link #membersAreWritten}) - never for the store, so a new combination is held to the same promise.
 *
 * <p>Requests are committed as in production: no test runs in a transaction of its own, each makes the rows it needs.
 */
@SpringBootTest(classes = BehaviorApp.class)
@WithMockMvc
abstract class Behavior {

    static final String STORE = System.getProperty("behavior.store");
    static final boolean LAYERED = "layered".equals(System.getProperty("behavior.architecture"));
    static final boolean JAVA = !"kotlin".equals(System.getProperty("behavior.language"));

    static final Caller VISITOR = new Caller(null, null);
    static final Caller ADMIN = new Caller(1L, "ADMIN");

    static Caller user(long id) {
        return new Caller(id, "USER");
    }

    static Caller manager(long id) {
        return new Caller(id, "MANAGER");
    }

    @Autowired
    private MockMvc mvc;

    /** The application's; Boot 4 has none of Jackson 2, and a plain one reads and writes the same maps. */
    @Autowired(required = false)
    ObjectMapper json = new ObjectMapper();

    @Autowired
    Stored stored;

    /** Who sends a request. */
    record Caller(Long id, String role) {}

    /** What came back: the status, the text as sent, and the text read. */
    record Answer(int status, String text, JsonNode body) {

        Answer is(int expected) {
            assertThat(status).as(text).isEqualTo(expected);
            return this;
        }

        /** Refused, whatever the reason: nothing of the row is in the answer. */
        Answer refused() {
            assertThat(status).as(text).isBetween(400, 499);
            return this;
        }

        JsonNode at(String field) {
            return body.path(field);
        }

        long id(String field) {
            assertThat(body.path(field).isNumber()).as(field + " in " + text).isTrue();
            return body.path(field).asLong();
        }
    }

    Answer send(Caller caller, String method, String path, Object body) {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), "/api" + path);
        if (caller.id() != null) request.header(BehaviorApp.USER, caller.id()).header(BehaviorApp.ROLE, caller.role());
        try {
            if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            String text = response.getContentAsString(StandardCharsets.UTF_8);
            boolean isJson = !text.isBlank() && "{[\"".indexOf(text.trim().charAt(0)) >= 0;
            return new Answer(response.getStatus(), text, isJson ? json.readTree(text) : json.createObjectNode());
        } catch (Exception e) {
            throw new AssertionError(method + " " + path + " did not answer: " + e, e);
        }
    }

    /** The text of an answer in the format asked for, to a body in the format said: the API speaks more than JSON. */
    String exchange(Caller caller, String method, String path, String sent, String body, String asked) {
        MockHttpServletRequestBuilder request =
                MockMvcRequestBuilders.request(HttpMethod.valueOf(method), "/api" + path).header("Accept", asked);
        if (caller.id() != null) request.header(BehaviorApp.USER, caller.id()).header(BehaviorApp.ROLE, caller.role());
        if (body != null) request.contentType(sent).content(body.getBytes(StandardCharsets.UTF_8));
        try {
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            String text = response.getContentAsString(StandardCharsets.UTF_8);
            assertThat(response.getStatus()).as(text).isEqualTo(200);
            assertThat(response.getContentType()).startsWith(asked);
            return text;
        } catch (Exception e) {
            throw new AssertionError(method + " " + path + " did not answer in " + asked + ": " + e, e);
        }
    }

    Answer get(Caller caller, String path) {
        return send(caller, "GET", path, null);
    }

    Answer post(Caller caller, String path, Object body) {
        return send(caller, "POST", path, body);
    }

    Answer put(Caller caller, String path, Object body) {
        return send(caller, "PUT", path, body);
    }

    /** The schemas of the OpenAPI document the application serves, by name. */
    JsonNode documented() {
        try {
            MockHttpServletResponse response = mvc.perform(MockMvcRequestBuilders.get("/v3/api-docs"))
                    .andReturn()
                    .getResponse();
            assertThat(response.getStatus()).isEqualTo(200);
            return json.readTree(response.getContentAsString(StandardCharsets.UTF_8))
                    .path("components")
                    .path("schemas");
        } catch (Exception e) {
            throw new AssertionError("the OpenAPI document did not answer: " + e, e);
        }
    }

    /** A GraphQL query's {@code data}; an error in the answer fails the test. */
    JsonNode graphQl(Caller caller, String query) {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post("/graphql")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON);
        if (caller.id() != null) request.header(BehaviorApp.USER, caller.id()).header(BehaviorApp.ROLE, caller.role());
        try {
            request.content(json.writeValueAsBytes(Map.of("query", query)));
            org.springframework.test.web.servlet.MvcResult result = mvc.perform(request).andReturn();
            if (result.getRequest().isAsyncStarted()) {
                result = mvc.perform(MockMvcRequestBuilders.asyncDispatch(result)).andReturn();
            }
            JsonNode answer = json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
            assertThat(answer.path("errors").isMissingNode()).as(answer.toString()).isTrue();
            return answer.path("data");
        } catch (Exception e) {
            throw new AssertionError(query + " did not answer: " + e, e);
        }
    }

    /** A JSON object, a null value kept: {@code of("name", "x", "price", null)}. */
    static Map<String, Object> of(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i + 1]);
        return out;
    }

    static List<Object> list(Object... items) {
        return Arrays.asList(items);
    }

    /** The answer of a read as the body of the next write, one field changed: what a form does. */
    @SuppressWarnings("unchecked")
    Map<String, Object> sentBack(Answer read, String field, Object value) {
        Map<String, Object> body = json.convertValue(read.body(), LinkedHashMap.class);
        body.put(field, value);
        return body;
    }

    /** The property a request names a goods row by: the relation's key, as the architecture writes it. */
    static String goodsRef() {
        return LAYERED ? "goodsGoodsId" : "goodsId";
    }

    /**
     * Members travel with their root everywhere but in layered JPA, where each entity is written through a service of its
     * own (rule guide, "Aggregate members").
     */
    static void membersAreWritten() {
        Assumptions.assumeTrue(membersWritten(), "layered JPA does not write members with their root");
    }

    /** The same, for a test that has more to say than its members. */
    static boolean membersWritten() {
        return !(LAYERED && "jpa".equals(STORE));
    }

    /** Whether {@code @updatable(false)} keeps a column from an update: a document of MongoDB is written whole. */
    static boolean keepsWhatIsFixed() {
        return !"mongo".equals(STORE);
    }

    /**
     * One row held by a to-one relation is written with its root everywhere but in layered MyBatis, which refuses such a
     * model (env guide, "Not yet written"): blueprint-one-row is not in that combination.
     */
    static void oneRowIsWritten() {
        Assumptions.assumeFalse(LAYERED && "mybatis".equals(STORE), "layered MyBatis writes no member held by a to-one relation");
    }

    /**
     * Whether a member is a row that another root's could be mistaken for. In MongoDB it is not: "the lines inside the
     * order's document" (env guide, MongoDB), so a key given by the request is unique in its root only.
     */
    static boolean membersAreRows() {
        return !"mongo".equals(STORE);
    }

    /**
     * Whether the row a root holds as one can name a row of the root's lists. In a layered MongoDB document it holds a
     * document of its own there (env guide, MongoDB: a row without a collection is inside its holder's document).
     */
    static boolean oneRowRefersToMembers() {
        return !(LAYERED && "mongo".equals(STORE));
    }

    /**
     * {@code @encrypt} is written over JPA and MyBatis; MongoDB stops the build (annotation guide, {@code @encrypt}):
     * blueprint-encrypt is not in those combinations.
     */
    static void encryptedColumnsAreKept() {
        Assumptions.assumeFalse("mongo".equals(STORE), "@encrypt stops the build under mode: mongo");
    }

    /**
     * A native query answers a Page or a Slice over JPA; MyBatis stops the build (DSL guide, "Repository definition"):
     * blueprint-native-page is not in its combinations.
     */
    static void nativePagesAreAnswered() {
        Assumptions.assumeTrue(
                "jpa".equals(STORE), "a native query that answers a Page stops the build under mode: mybatis");
    }

    /**
     * A value object inside a value object is written over JPA and MongoDB; MyBatis stops the build (annotation guide,
     * {@code @embeddable}): blueprint-nested-values is not in those combinations.
     */
    static void valuesHoldValues() {
        Assumptions.assumeFalse("mybatis".equals(STORE), "a value object inside a value object stops the build under mode: mybatis");
    }

    /** A list of an enumeration has a table of its own over JPA; MyBatis stops the build: blueprint-value-lists. */
    static void listsOfValuesAreKept() {
        Assumptions.assumeFalse("mybatis".equals(STORE), "a list of values stops the build under mode: mybatis");
    }

    /** A field called io or java hides that package from the Kotlin code: blueprint-package-names is in Java's combinations. */
    static void packageNamesAreFields() {
        Assumptions.assumeFalse(
                Boolean.getBoolean("behavior.kotlin"), "a field called as a package does not compile in Kotlin");
    }

    /** Entities that extend one another, each with rows, are JPA's inheritance: blueprint-hierarchies. */
    static void entitiesOfOneHierarchyAreKept() {
        Assumptions.assumeTrue("jpa".equals(STORE), "an entity with rows that extends another is JPA's");
    }

    /** The conditions of a search are Specifications in the mapper with JPA alone: blueprint-many-searches. */
    static void conditionsAreInTheMapper() {
        Assumptions.assumeTrue("jpa".equals(STORE), "MyBatis and MongoDB keep no condition in the mapper");
    }

    /** A search fetches relations with {@code @fetchjoin} over JPA; in Kotlin it sorts by the fetched alone so far. */
    static void relationsAreFetched() {
        Assumptions.assumeTrue(
                "jpa".equals(STORE) && "java".equals(System.getProperty("behavior.language")),
                "blueprint-fetched-sorts is in the combinations of JPA in Java");
    }

    /**
     * The key of a one-to-one is unique in a table; a MongoDB document has no index for it (env guide, 2.4).
     */
    static void oneToOneIsUnique() {
        Assumptions.assumeFalse("mongo".equals(STORE), "MongoDB makes no unique index for a one-to-one");
    }

    /**
     * An entity that extends one with rows of its own, and a composite key, are JPA's: MyBatis stops the build (env guide,
     * "Not yet written"), and a MongoDB document of such an entity has no service: blueprint-inheritance is JPA's alone.
     */
    static void tablesAreInherited() {
        Assumptions.assumeTrue("jpa".equals(STORE), "an entity that extends one with rows of its own is mapped by JPA");
    }

    /** A key that refers to another aggregate holds its id under ddd and hexagonal; layered stops the build (DSL guide, 10.3). */
    static void keysReferById() {
        Assumptions.assumeFalse(LAYERED, "a relation in the key of an exposed entity stops the build in the layered bundles");
    }

    /** A key of several fields is JPA's: MyBatis and MongoDB stop the build (env guide, "Not yet written"). */
    static void keysOfSeveralFields() {
        Assumptions.assumeTrue("jpa".equals(STORE), "a key of several fields is written over JPA");
    }

    /**
     * A row filter of the model ({@code @jpa:SQLRestriction}) is Hibernate's. Over MyBatis the application writes it into
     * the mapper of the entity itself (annotation guide), and what a row naming a hidden one shows is the mapper's.
     */
    static void rowsAreHiddenByTheModel() {
        Assumptions.assumeTrue("jpa".equals(STORE), "a row filter of the model is read by Hibernate");
    }

    /** {@code @snapshot} and {@code @invariant} are the domain model's: ddd and hexagonal. */
    static void domainRulesHold() {
        Assumptions.assumeFalse(LAYERED, "@snapshot and @invariant are not in the layered bundles");
    }
}
