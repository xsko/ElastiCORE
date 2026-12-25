package io.elasticore.springboot3.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.elasticore.springboot.autoconfigure.ElastiCoreMaskAutoConfiguration;
import io.elasticore.springboot3.mask.Mask;
import io.elasticore.springboot3.mask.MaskType;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.json.JsonMapper;

/** The export's rows are what the response's JSON shows, on Spring Boot 4, with its JsonMapper and with one of the application's. */
class JsonRowsOnBoot4Test {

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
    @DisplayName("a JsonMapper bean of the application's own, beside the mappers Spring Boot has for other formats")
    void theApplicationsOwnMapper() {
        assertRow(runner.withBean(JsonMapper.class, () -> JsonMapper.builder().build()));
    }
}
