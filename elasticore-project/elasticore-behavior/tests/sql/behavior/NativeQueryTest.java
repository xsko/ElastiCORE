package behavior;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.domain.Money;
import io.elasticore.springboot3.domain.Quantity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.KotlinDetector;
import org.springframework.dao.EmptyResultDataAccessException;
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
            assertThat(this.<List<Object>>asked(query, -10))
                    .extracting(gauge -> ReflectionTestUtils.<Object>invokeMethod(gauge, "getReading"))
                    .as(query)
                    .containsExactly(-30, -20);
        }
    }

    @Test
    @DisplayName("a native query of one value a row answers it as the type the model declares, alone and in a list")
    void aNativeQueryAnswersValues() throws Exception {
        for (int i = 0; i < 2; i++) {
            post(VISITOR, "/shop/gauge", of("name", "valued", "reading", 1)).is(200);
        }
        post(VISITOR, "/shop/gauge", of("name", "valued once", "reading", 1)).is(200);

        LocalDateTime at = LocalDateTime.of(2026, 10, 3, 9, 30);
        assertThat(values("dates")).containsExactly(at.toLocalDate(), at.toLocalDate());
        assertThat(values("times")).containsExactly(at.toLocalTime(), at.toLocalTime());
        assertThat(values("moments")).containsExactly(at, at);
        Instant instant = at.atZone(ZoneId.systemDefault()).toInstant();
        assertThat(values("instants")).containsExactly(instant, instant);
        assertThat(values("texts")).containsExactly("a long text", "a long text");
        assertThat(values("bytes")).hasSize(2).allMatch(one -> one instanceof byte[] bytes && bytes.length > 0);
        assertThat(values("amounts")).containsExactly(Money.of("2.50"), Money.of("2.50"));
        assertThat(values("counts")).containsExactly(Quantity.of(4), Quantity.of(4));
        assertThat(this.<Object>asked("text", "valued once")).isEqualTo("a long text");
        assertThat(this.<Object>asked("instant", "valued once")).isEqualTo(instant);
        assertThat(this.<Object>asked("oneBytes", "valued once")).isInstanceOf(byte[].class);
        if (context.containsBean("entityManagerFactory")
                && KotlinDetector.isKotlinType(
                        context.getBean("gaugeRepository").getClass().getInterfaces()[0])) {
            // Declared as String and not String?, which Spring Data keeps to.
            assertThatThrownBy(() -> asked("text", "nobody")).isInstanceOf(EmptyResultDataAccessException.class);
        } else {
            assertThat(this.<Object>asked("text", "nobody")).isNull();
        }
    }

    private List<Object> values(String query) throws ClassNotFoundException {
        return asked(query, "valued");
    }

    /** The repository's method, or where it has none - MyBatis in Kotlin - the mapper's extension function. */
    @SuppressWarnings("TypeParameterUnusedInFormals")
    private <T> T asked(String query, Object by) throws ClassNotFoundException {
        Object repository = context.getBean("gaugeRepository");
        if (ReflectionUtils.findMethod(repository.getClass(), query, (Class<?>[]) null) != null) {
            return ReflectionTestUtils.invokeMethod(repository, query, by);
        }
        Class<?> extensions = Class.forName(repository.getClass().getInterfaces()[0].getName() + "Kt");
        return ReflectionTestUtils.invokeMethod(extensions, query, repository, by);
    }
}
