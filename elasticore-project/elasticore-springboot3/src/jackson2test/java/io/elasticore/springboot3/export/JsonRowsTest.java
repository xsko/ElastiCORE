package io.elasticore.springboot3.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.springboot.autoconfigure.ElastiCoreMaskAutoConfiguration;
import io.elasticore.springboot3.mask.Mask;
import io.elasticore.springboot3.mask.MaskType;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The export's rows are what the response's JSON shows, on Spring Boot 3, with its ObjectMapper and with one of the application's. */
class JsonRowsTest {

    public static class Person {
        public String name = "Hong";

        @Mask(MaskType.PHONE)
        public String tel = "010-1234-5678";
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(
                    AutoConfigurations.of(JacksonAutoConfiguration.class, ElastiCoreMaskAutoConfiguration.class));

    private static void assertRow(ApplicationContextRunner runner) {
        runner.run(context -> {
            JsonRows rows = JsonRows.of(context);
            assertEquals(List.of("name", "tel"), rows.columns(Person.class, null));
            assertEquals(
                    List.of("Hong", "010-****-5678"), rows.values(new Person(), null, List.of("name", "tel"), false));
        });
    }

    @Test
    @DisplayName("Spring Boot's mapper")
    void theMapperOfSpringBoot() {
        assertRow(runner);
    }

    @Test
    @DisplayName("an ObjectMapper bean of the application's own")
    void theApplicationsOwnMapper() {
        assertRow(runner.withBean(ObjectMapper.class, ObjectMapper::new));
    }

    @Test
    @DisplayName("no bean at all")
    void noMapper() throws Exception {
        JsonRows rows = JsonRows.of(null);
        assertEquals(List.of("name", "tel"), rows.columns(Person.class, null));
        assertEquals(List.of("Hong", "010-****-5678"), rows.values(new Person(), null, List.of("name", "tel"), false));
    }
}
