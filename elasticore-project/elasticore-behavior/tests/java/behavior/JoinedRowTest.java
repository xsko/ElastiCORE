package behavior;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** A row joined on a field no request writes, a row of another domain, and what rows keep of an update by condition. */
class JoinedRowTest extends Behavior {

    @Autowired
    private ApplicationContext application;

    /** The application's; Boot 4 has none of Jackson 2, and a plain one makes the same DTOs. */
    @Autowired(required = false)
    private ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("a new row nothing would point at is not stored")
    void joinedOnAFieldNoRequestWrites() {
        assumeTrue(!LAYERED && !"mongo".equals(STORE), "blueprint-joined-row is not in this combination");
        long id = post(VISITOR, "/shop/lodger", of("name", "a", "fob", of("label", "one")))
                .is(200)
                .id("lodgerId");
        put(VISITOR, "/shop/lodger", of("lodgerId", id, "fob", of("label", "two")))
                .is(200);
        // No other test sends one, so the first key would be its.
        for (int key = 1; key < 5; key++) {
            assertThat(stored.row("fob", "fobId", key)).isNull();
        }
        assertThat(stored.row("lodger", "lodgerId", id).get("name")).isEqualTo("a");
    }

    @Test
    @DisplayName("an entity that refers to one of another domain without a repository is served")
    void ofAnotherDomain() {
        assumeTrue("jpa".equals(STORE), "blueprint-hierarchies is JPA's");
        long id = post(VISITOR, "/shop/errand", of("name", "a")).is(200).id("errandId");
        assertThat(get(VISITOR, "/shop/errand/" + id).is(200).at("name").asText())
                .isEqualTo("a");
    }

    @Test
    @DisplayName("each row of an update by condition keeps its own value of a field that is not the caller's to set")
    void eachRowKeepsItsOwn() throws Exception {
        String name = "n" + System.nanoTime();
        long first = post(VISITOR, "/shop/cubby", of("name", name, "note", "x"))
                .is(200)
                .id("cubbyId");
        long second = post(VISITOR, "/shop/cubby", of("name", name, "note", "y"))
                .is(200)
                .id("cubbyId");
        stored.set("cubby", "cubbyId", first, "grade", "A");
        stored.set("cubby", "cubbyId", second, "grade", "B");

        Object service = application.getBean("cubbyService");
        Object changed = null;
        for (Method m : service.getClass().getMethods()) {
            if (!m.getName().equals("updateBySpecification") || m.isBridge() || m.getParameterCount() != 2) continue;
            Class<?>[] types = m.getParameterTypes();
            if (!types[1].getSimpleName().startsWith("Cubby")) continue;
            changed = m.invoke(
                    service,
                    mapper.convertValue(of("grade", "sent"), types[0]),
                    mapper.convertValue(of("name", name), types[1]));
        }

        assertThat(changed).isEqualTo(2);
        assertThat(stored.row("cubby", "cubbyId", first).get("grade")).isEqualTo("A");
        assertThat(stored.row("cubby", "cubbyId", second).get("grade")).isEqualTo("B");
        assertThat(stored.row("cubby", "cubbyId", first).get("note"))
                .as("@forceupdate: not sent, so none")
                .isNull();
    }
}
