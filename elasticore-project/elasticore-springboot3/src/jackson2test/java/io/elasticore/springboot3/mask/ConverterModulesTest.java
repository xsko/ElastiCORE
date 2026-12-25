package io.elasticore.springboot3.mask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.cbor.databind.CBORMapper;
import com.fasterxml.jackson.dataformat.smile.databind.SmileMapper;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import io.elasticore.springboot.autoconfigure.ElastiCoreMaskAutoConfiguration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.AbstractJackson2HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** An answer of Spring Boot 3's web layer says the same in every format Jackson writes, whoever made the converter. */
class ConverterModulesTest {

    /** Each format Spring MVC answers in where its library is there, and how it is read back. */
    private static final Map<String, ObjectMapper> FORMATS = Map.of(
            "application/xml", new XmlMapper(),
            "application/yaml", new YAMLMapper(),
            "application/cbor", new CBORMapper(),
            "application/x-jackson-smile", new SmileMapper());

    private static final String OWN = "application/vnd.acme+json";

    private static final ObjectMapper JSON = new ObjectMapper();

    public static class Home {
        public String city = "Seoul";
        public String tel = "02-123-4567";
    }

    public static class Person {
        public String name = "Hong";

        @Mask(MaskType.PHONE)
        public String tel = "010-1234-5678";

        @Mask(value = MaskType.DIGITS, tail = 4, scope = MaskScope.LIST)
        public String account = "110-123-456789";

        @Mask(value = MaskType.PHONE, part = "tel")
        public Home home = new Home();
    }

    @RestController
    static class People {
        @GetMapping("/one")
        Person one() {
            return new Person();
        }

        @GetMapping("/all")
        Map<String, List<Person>> all() {
            // Two of them: XML writes a list of one as the one.
            return Map.of("content", List.of(new Person(), new Person()));
        }
    }

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    HttpMessageConvertersAutoConfiguration.class,
                    WebMvcAutoConfiguration.class,
                    ElastiCoreMaskAutoConfiguration.class))
            .withBean(People.class);

    private static byte[] get(WebApplicationContext context, String path, String format) throws Exception {
        return MockMvcBuilders.webAppContextSetup(context)
                .build()
                .perform(MockMvcRequestBuilders.get(path).accept(MediaType.parseMediaType(format)))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
    }

    private static void assertShown(JsonNode one, JsonNode all) {
        String shown = one.toString();
        assertEquals("010-****-5678", one.path("tel").asText(), shown);
        assertEquals("110-123-456789", one.path("account").asText(), shown);
        assertEquals("02-***-4567", one.path("home").path("tel").asText(), shown);
        assertEquals("Seoul", one.path("home").path("city").asText(), shown);
        assertEquals(2, all.path("content").size(), all.toString());
        for (JsonNode row : all.path("content")) {
            assertEquals("010-****-5678", row.path("tel").asText(), row.toString());
            assertEquals("***-***-**6789", row.path("account").asText(), row.toString());
            assertEquals("02-***-4567", row.path("home").path("tel").asText(), row.toString());
        }
    }

    private static void assertShown(WebApplicationContext context, String format, ObjectMapper reader)
            throws Exception {
        assertShown(reader.readTree(get(context, "/one", format)), reader.readTree(get(context, "/all", format)));
    }

    @Test
    @DisplayName("JSON, XML, YAML, CBOR and Smile")
    void everyFormatSaysTheSame() {
        runner.run(context -> {
            assertShown(context, "application/json", JSON);
            JsonNode json = JSON.readTree(get(context, "/all", "application/json"));
            for (Map.Entry<String, ObjectMapper> format : FORMATS.entrySet()) {
                assertShown(context, format.getKey(), format.getValue());
                assertEquals(json, format.getValue().readTree(get(context, "/all", format.getKey())), format.getKey());
            }
        });
    }

    @Test
    @DisplayName("an ObjectMapper bean of the application's own: its answers have the module, the bean stays as it is")
    void theApplicationsOwnMapper() {
        ObjectMapper own = new ObjectMapper();
        runner.withBean(ObjectMapper.class, () -> own).run(context -> {
            assertSame(own, context.getBean(ObjectMapper.class));
            assertShown(context, "application/json", JSON);
            assertTrue(own.writeValueAsString(new Person()).contains("010-1234-5678"));
        });
    }

    /** A mapper that cannot be copied: a class of its own without a copy(). */
    static class OwnMapper extends ObjectMapper {}

    @Configuration
    static class OwnConverters implements WebMvcConfigurer {
        @Override
        public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
            MappingJackson2HttpMessageConverter own = new MappingJackson2HttpMessageConverter(new OwnMapper());
            own.setSupportedMediaTypes(List.of(MediaType.parseMediaType(OWN)));
            own.registerObjectMappersForType(
                    Map.class, mappers -> mappers.put(MediaType.parseMediaType(OWN), new ObjectMapper()));
            converters.add(0, own);
        }
    }

    @Test
    @DisplayName("a converter the application adds, and the mapper it has for some types alone")
    void aConverterOfTheApplications() {
        runner.withUserConfiguration(OwnConverters.class).run(context -> assertShown(context, OWN, JSON));
    }

    @Configuration
    @EnableWebMvc
    static class WithoutSpringBoot {
        @Bean
        People people() {
            return new People();
        }
    }

    @Test
    @DisplayName("a web layer the application sets up itself (@EnableWebMvc)")
    void aWebLayerOfTheApplications() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ElastiCoreMaskAutoConfiguration.class))
                .withUserConfiguration(WithoutSpringBoot.class)
                .run(context -> {
                    assertShown(context, "application/json", JSON);
                    for (Map.Entry<String, ObjectMapper> format : FORMATS.entrySet()) {
                        assertShown(context, format.getKey(), format.getValue());
                    }
                });
    }

    @Test
    @DisplayName("the parts of a multipart answer")
    void theParts() {
        runner.run(context -> {
            List<ObjectMapper> mappers = context
                    .getBean(org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter.class)
                    .getMessageConverters()
                    .stream()
                    .filter(FormHttpMessageConverter.class::isInstance)
                    .flatMap(form -> ((FormHttpMessageConverter) form).getPartConverters().stream())
                    .filter(AbstractJackson2HttpMessageConverter.class::isInstance)
                    .map(jackson -> ((AbstractJackson2HttpMessageConverter) jackson).getObjectMapper())
                    .collect(Collectors.toList());
            assertTrue(mappers.size() > 1, mappers.toString());
            for (ObjectMapper mapper : mappers) {
                assertTrue(
                        mapper.getRegisteredModuleIds().contains(MaskJackson2.NAME),
                        mapper.getClass().getName());
            }
        });
    }

    @Test
    @DisplayName("a Spring Framework the runtime does not know says so")
    void anUnknownSpring() {
        IllegalStateException refused =
                assertThrows(IllegalStateException.class, () -> ConverterModules.field(People.class, "mappers"));
        assertEquals(
                People.class.getName()
                        + " has no field mappers: this ElastiCORE runtime does not know this Spring Framework"
                        + " yet - take a newer runtime",
                refused.getMessage());
    }

    @Test
    @DisplayName("no converter is taken away or changes its place")
    void theSameConverters() {
        assertEquals(
                converters(runner),
                converters(new WebApplicationContextRunner()
                        .withConfiguration(AutoConfigurations.of(
                                JacksonAutoConfiguration.class,
                                HttpMessageConvertersAutoConfiguration.class,
                                WebMvcAutoConfiguration.class))));
    }

    private static List<String> converters(WebApplicationContextRunner runner) {
        List<String> found = new java.util.ArrayList<>();
        runner.run(context -> found.addAll(context
                .getBean(org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter.class)
                .getMessageConverters()
                .stream()
                .map(c -> c.getClass().getName())
                .collect(Collectors.toList())));
        assertTrue(found.size() > 5, found.toString());
        return found;
    }
}
