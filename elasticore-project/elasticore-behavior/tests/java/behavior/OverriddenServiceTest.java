package behavior;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/**
 * What an application overrides in its own service (overrides/): searchCondition, shown and shownInList.
 *
 * <p>The Talk service leaves hidden talks out of every search but those called "pinned" - a condition with an OR - and
 * lets the administrator ask for them; it shows who wrote a talk and its memo to the writer alone, and no body in a
 * list.
 */
class OverriddenServiceTest extends Behavior {

    private static final String TALKS = "/shop/talk";

    @Autowired
    private ApplicationContext application;

    /** The application's; Boot 4 has none of Jackson 2, and a plain one makes the same DTOs. */
    @Autowired(required = false)
    private ObjectMapper mapper = new ObjectMapper();

    private long writer;

    /** Each test its own writer: the talks of the others are not in its searches. */
    @BeforeEach
    void aWriterOfItsOwn() {
        writer = System.nanoTime();
    }

    private long talk(String title, boolean hidden) {
        Map<String, Object> talk =
                of("title", title, "body", "a body", "memo", "a memo", "hidden", hidden, "writerId", 1);
        return post(user(writer), TALKS, talk).is(200).id("talkId");
    }

    private List<Long> found(Caller caller, Map<String, Object> search) {
        Answer page = post(caller, TALKS + "/search", search).is(200);
        List<Long> out = new ArrayList<>();
        for (JsonNode row : page.at("content")) out.add(row.path("talkId").asLong());
        assertThat(page.at("totalElements").asInt()).as("the count of " + page.text()).isEqualTo(out.size());
        return out;
    }

    /** A method of an entity's service that no request reaches, with its DTOs made of JSON. */
    private Object call(String entity, String method, Object... arguments) throws Throwable {
        Object service = application.getBean(entity.toLowerCase(java.util.Locale.ROOT) + "Service");
        for (Method m : service.getClass().getMethods()) {
            if (!m.getName().equals(method) || m.getParameterCount() != arguments.length || m.isBridge()) continue;
            Class<?>[] types = m.getParameterTypes();
            boolean dtos = true;
            for (Class<?> type : types) dtos &= type.getSimpleName().startsWith(entity);
            if (!dtos) continue;
            Object[] made = new Object[arguments.length];
            for (int i = 0; i < made.length; i++) made[i] = mapper.convertValue(arguments[i], types[i]);
            try {
                return m.invoke(service, made);
            } catch (InvocationTargetException e) {
                throw e.getTargetException();
            }
        }
        throw new AssertionError("no " + method + " of " + arguments.length + " DTOs in " + service.getClass());
    }

    private Object asSystem(String entity, String method, Object... arguments) {
        return io.elasticore.springboot3.security.CurrentUser.callAsSystem(() -> {
            try {
                return call(entity, method, arguments);
            } catch (RuntimeException e) {
                throw e;
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        });
    }

    // ---- searchCondition

    @Test
    @DisplayName("the application's condition narrows the search and its count, and a read by key does not ask it")
    void theConditionNarrowsTheSearch() {
        long open = talk("open", false);
        long hidden = talk("hidden", true);

        assertThat(found(user(writer), of())).containsExactly(open);
        assertThat(found(user(writer), of("title", "hidden"))).isEmpty();
        assertThat(get(user(writer), TALKS + "/" + hidden).is(200).at("title").asText()).isEqualTo("hidden");
        assertThat(graphQl(user(writer), "{ talks(search: {}) { content { title } } }").toString())
                .contains("open")
                .doesNotContain("hidden");
        String file = post(user(writer), TALKS + "/export", of("columns", list("title"))).is(200).text();
        assertThat(file).contains("open").doesNotContain("hidden");
    }

    @Test
    @DisplayName("an OR of the application's condition does not reach past the rows @access lets the caller see")
    void theConditionStaysWithinTheOwnersRows() {
        long pinned = talk("pinned", true);
        long others = post(user(writer + 1), TALKS, of("title", "pinned", "hidden", true)).is(200).id("talkId");

        assertThat(found(user(writer), of())).containsExactly(pinned).doesNotContain(others);
        assertThat(found(user(writer), of("title", "no such title"))).isEmpty();
        post(VISITOR, TALKS + "/search", of()).is(401);
    }

    @Test
    @DisplayName("the condition reads the search as it was sent: null adds none, and it may refuse before any query")
    void theConditionReadsTheSearch() {
        String title = "asked for " + writer;
        long hidden = talk(title, true);

        assertThat(found(ADMIN, of("title", title))).isEmpty();
        assertThat(found(ADMIN, of("title", title, "hiddenToo", true))).containsExactly(hidden);
        post(user(writer), TALKS + "/search", of("hiddenToo", true)).is(403);
        // Who may not search at all is told so first.
        post(VISITOR, TALKS + "/search", of("hiddenToo", true)).is(401);
    }

    @Test
    @DisplayName("the list, the count, a delete and an update by a search are within the condition too")
    void theConditionHoldsWhereverASearchIsUsed() {
        String title = "by a search " + writer;
        long open = talk(title, false);
        long hidden = talk(title, true);

        assertThat((List<?>) asSystem("Talk", "listBySearch", of("title", title))).hasSize(1);
        assertThat(asSystem("Talk", "countBySearch", of("title", title))).isEqualTo(1L);
        assertThat(asSystem("Talk", "updateBySpecification", of("body", "changed"), of("title", title))).isEqualTo(1);
        assertThat(stored.row("talk", "talkId", open)).containsEntry("body", "changed");
        assertThat(stored.row("talk", "talkId", hidden)).containsEntry("body", "a body");

        assertThat(asSystem("Talk", "delete", of("title", title))).isEqualTo(1L);
        assertThat(stored.row("talk", "talkId", open)).isNull();
        assertThat(stored.row("talk", "talkId", hidden)).isNotNull();
    }

    @Test
    @DisplayName(
            "an update, of one row or by a search, keeps what @updatable(false) says - also where the row has no value")
    void whatIsNotUpdatedIsKeptByEveryUpdate() {
        valuesHoldValues(); // the model of Warden (blueprint-value-reference)
        String name = "kept " + System.nanoTime();
        long with = post(ADMIN, "/shop/warden", of("name", name, "fx", "first"))
                .is(200)
                .id("wardenId");
        long without = post(ADMIN, "/shop/warden", of("name", name)).is(200).id("wardenId");

        assertThat(asSystem("Warden", "updateBySpecification", of("fx", "second", "pl", "p2"), of("name", name)))
                .isEqualTo(2);
        for (long id : new long[] {with, without})
            assertThat(stored.row("warden", "wardenId", id)).containsEntry("pl", "p2");
        assertThat(stored.row("warden", "wardenId", with)).containsEntry("fx", "first");
        assertThat(stored.row("warden", "wardenId", without).get("fx")).isNull();

        put(ADMIN, "/shop/warden", of("wardenId", without, "name", name, "fx", "third"))
                .is(200);
        assertThat(stored.row("warden", "wardenId", without).get("fx")).isNull();
    }

    @Test
    @DisplayName("an update by a search that asks for nothing is refused: the application's condition is not the request's")
    void theConditionAloneIsNoUpdateOfEverything() {
        long id = talk("not everything", false);

        assertThatThrownBy(() -> asSystem("Talk", "updateBySpecification", of("body", "all"), of()))
                .hasStackTraceContaining("Update condition is missing");
        assertThatThrownBy(() -> call("Talk", "updateBySpecification", of("body", "all"), of("title", "not everything")))
                .isInstanceOf(io.elasticore.springboot3.security.NotSignedInException.class);

        assertThat(stored.row("talk", "talkId", id)).containsEntry("body", "a body");
    }

    @Test
    @DisplayName("without a condition of the application's an update by a search that asks for nothing is refused as well")
    void anUpdateOfEverythingIsRefused() {
        long id = post(VISITOR, "/shop/goods", of("name", "not all", "price", 10)).is(200).id("goodsId");

        assertThatThrownBy(() -> asSystem("Goods", "updateBySpecification", of("price", 99), of()))
                .hasStackTraceContaining("Update condition is missing");

        assertThat(((Number) stored.row("goods", "goodsId", id).get("price")).intValue()).isEqualTo(10);
    }

    @Test
    @DisplayName("a text of white space or control characters asks for nothing: a search finds as without it, an update is refused")
    void aTextThatSaysNothingIsNoCondition() {
        long id = talk("said", false);

        for (String text : new String[] {"", "  ", "\t", "\u0001", "\u00a0", "\u3000"}) {
            String title = "the title '" + text + "'";
            assertThat(found(user(writer), of("title", text))).as(title).containsExactly(id);
            assertThatThrownBy(() -> asSystem("Talk", "updateBySpecification", of("body", "all"), of("title", text)))
                    .as(title)
                    .hasStackTraceContaining("Update condition is missing");
        }

        assertThat(stored.row("talk", "talkId", id)).containsEntry("body", "a body");
    }

    @Test
    @DisplayName("that a row is not deleted (@deleted) is no condition of the request's either")
    void aRowKeptWhenDeletedIsNoCondition() {
        String title = "not all " + writer;
        long id = post(VISITOR, "/shop/paper", of("title", title, "body", "kept")).is(200).id("paperId");

        assertThatThrownBy(() -> asSystem("Paper", "updateBySpecification", of("body", "all"), of()))
                .hasStackTraceContaining("Update condition is missing");
        assertThat(stored.row("paper", "paperId", id)).containsEntry("body", "kept");

        assertThat(asSystem("Paper", "updateBySpecification", of("body", "changed"), of("title", title))).isEqualTo(1);
        assertThat(stored.row("paper", "paperId", id)).containsEntry("body", "changed");
    }

    // ---- shown, shownInList

    @Test
    @DisplayName("a read shows what the application leaves of a row, a list what it leaves of a row of a list")
    void aReadShowsWhatTheApplicationLeaves() {
        String title = "shown " + writer;
        long id = talk(title, false);

        Answer own = get(user(writer), TALKS + "/" + id).is(200);
        assertThat(own.at("body").asText()).isEqualTo("a body");
        assertThat(own.at("memo").asText()).isEqualTo("a memo");
        assertThat(own.at("writerId").asLong()).isEqualTo(writer);
        Answer read = get(ADMIN, TALKS + "/" + id).is(200);
        assertThat(read.at("body").asText()).isEqualTo("a body");
        assertThat(read.text()).doesNotContain("a memo").doesNotContain(String.valueOf(writer) + ",");
        assertThat(read.at("writerId").isNumber()).isFalse();

        // A rule of shown holds in a list that calls it, which takes the body out as well.
        JsonNode row = post(user(writer), TALKS + "/search", of("title", title)).is(200).at("content").path(0);
        assertThat(row.path("memo").asText()).isEqualTo("a memo");
        assertThat(row.toString()).doesNotContain("a body");
        row = post(ADMIN, TALKS + "/search", of("title", title)).is(200).at("content").path(0);
        assertThat(row.path("title").asText()).isEqualTo(title);
        assertThat(row.toString()).doesNotContain("a memo").doesNotContain("a body");
        assertThat(post(ADMIN, TALKS + "/export", of("search", of("title", title))).is(200).text())
                .contains(title)
                .doesNotContain("a memo")
                .doesNotContain("a body");
        assertThat(graphQl(ADMIN, "{ talks(search: {title: \"" + title + "\"}) { content { title memo body } } }").toString())
                .contains(title)
                .doesNotContain("a memo")
                .doesNotContain("a body");
    }

    @Test
    @DisplayName("what a create and an update answer is the row itself")
    void aWriteAnswersTheRow() {
        Answer created = post(user(writer), TALKS, of("title", "whole", "memo", "a memo")).is(200);
        assertThat(created.at("memo").asText()).isEqualTo("a memo");

        Answer updated = put(ADMIN, TALKS, of("talkId", created.id("talkId"), "body", "by the administrator")).is(200);

        assertThat(updated.at("memo").asText()).isEqualTo("a memo");
        assertThat(updated.at("writerId").asLong()).isEqualTo(writer);
    }

    @Test
    @DisplayName("a search that answers a DTO of its own has a row of a list of its own")
    void aSearchResultHasItsOwn() {
        String title = "paper " + writer;
        long id = post(VISITOR, "/shop/paper", of("title", title, "body", "12345")).is(200).id("paperId");

        assertThat(get(VISITOR, "/shop/paper/" + id).at("body").asText()).isEqualTo("shown: 12345");
        Answer page = post(VISITOR, "/shop/paper/search", of("title", title)).is(200);
        assertThat(page.at("content").path(0).path("title").asText()).isEqualTo(title + " (5)");
        assertThat(page.text()).doesNotContain("shown: ").doesNotContain("\"body\"");
    }
}
