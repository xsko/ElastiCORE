package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.ReflectionUtils;

/**
 * SQL of the model's own ({@code repository:} with {@code nativeQuery: true}). No request reaches it, so the generated
 * repository is called, by its bean's name.
 *
 * <p>Over JPA the application does not even start where a JSqlParser is on its class path that is not the one its Spring
 * Data was built with: every native query is read with it as the repository is made.
 */
class NativeQueryTest extends Behavior {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("a native query finds the rows it says, in its order")
    void aNativeQueryFindsItsRows() throws Exception {
        for (int reading : new int[] {-30, -10, -20}) {
            post(VISITOR, "/shop/gauge", of("name", "g" + reading, "reading", reading)).is(200);
        }

        for (String query : new String[] {"readingBelow", "heldBelow"}) {
            assertThat(found(query, -10))
                    .extracting(gauge -> ReflectionTestUtils.<Object>invokeMethod(gauge, "getReading"))
                    .as(query)
                    .containsExactly(-30, -20);
        }
    }

    /** The repository's method, or where it has none - MyBatis in Kotlin - the mapper's extension function. */
    private List<Object> found(String query, int most) throws ClassNotFoundException {
        Object repository = context.getBean("gaugeRepository");
        if (ReflectionUtils.findMethod(repository.getClass(), query, (Class<?>[]) null) != null) {
            return ReflectionTestUtils.invokeMethod(repository, query, most);
        }
        Class<?> extensions = Class.forName(repository.getClass().getInterfaces()[0].getName() + "Kt");
        return ReflectionTestUtils.invokeMethod(extensions, query, repository, most);
    }
}
