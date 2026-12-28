package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import io.elasticore.springboot3.entity.Op;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.ClassUtils;

/**
 * Two domains whose entities are in one package have one Q (blueprint-shared-query): its conditions find the rows of both.
 * That it compiles at all is the first half: the relation between the two did not. No request reaches Q, so it is called
 * by its name.
 */
class SharedQueryTest extends Behavior {

    @Autowired
    private ApplicationContext context;

    @BeforeEach
    void twoDomainsHaveOneQuery() {
        // The model is in JPA's Java combinations alone: where it is, there is a Q.
        Assumptions.assumeTrue(context.containsBean("cargoRepository"), "the model is not in this combination");
    }

    @Test
    @DisplayName("Q finds the rows of one domain, and those of the other by the row they refer to")
    void oneQueryOverBothDomains() {
        long north =
                post(VISITOR, "/harbour/kedge", of("name", "north")).is(200).id("kedgeId");
        long south =
                post(VISITOR, "/harbour/kedge", of("name", "south")).is(200).id("kedgeId");
        post(VISITOR, "/freight/cargo", of("name", "p1", "kedgeKedgeId", north))
                .is(200);
        post(VISITOR, "/freight/cargo", of("name", "p2", "kedgeKedgeId", south))
                .is(200);

        assertThat(found("kedgeRepository", condition(entity("Kedge"), "name", "south")))
                .containsExactly("south");
        Object at = ReflectionTestUtils.invokeMethod(entity("Cargo"), "kedge");
        assertThat(found("cargoRepository", condition(at, "name", "south"))).containsExactly("p2");
    }

    /** Q.Kedge, Q.Cargo: the one Q there is of the two. */
    private static Object entity(String name) {
        Class<?> q = ClassUtils.resolveClassName("behavior.wharf.Q", null);
        return ReflectionTestUtils.getField(q, name);
    }

    private static Object condition(Object of, String field, Object value) {
        return ReflectionTestUtils.invokeMethod(of, field, Op.EQ, value);
    }

    private List<Object> found(String repository, Object condition) {
        List<Object> rows = ReflectionTestUtils.invokeMethod(context.getBean(repository), "findAll", condition);
        return rows.stream()
                .map(row -> ReflectionTestUtils.<Object>invokeMethod(row, "getName"))
                .toList();
    }
}
