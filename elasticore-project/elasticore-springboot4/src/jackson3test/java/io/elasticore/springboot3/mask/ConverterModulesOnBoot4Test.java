package io.elasticore.springboot3.mask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.springboot.autoconfigure.ElastiCoreMaskAutoConfiguration;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractJacksonHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.converter.xml.MappingJackson2XmlHttpMessageConverter;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.cbor.CBORMapper;
import tools.jackson.dataformat.smile.SmileMapper;
import tools.jackson.dataformat.xml.XmlMapper;

/**
 * An answer of Spring Boot 4's web layer says the same in every format Jackson writes, whoever made the converter:
 * Jackson 3 for most, Jackson 2 for a format the application has only that library for (YAML here).
 */
@SuppressWarnings({"deprecation", "removal"}) // Spring's converters on Jackson 2, which an application may still have
class ConverterModulesOnBoot4Test {

    private static final ObjectMapper JSON = JsonMapper.shared();

    /** Each format Spring MVC answers in where its library is there, and how it is read back. */
    private static final Map<String, Function<byte[], JsonNode>> FORMATS = Map.of(
            "application/xml", new XmlMapper()::readTree,
            "application/cbor", new CBORMapper()::readTree,
            "application/x-jackson-smile", new SmileMapper()::readTree,
            "application/yaml", ConverterModulesOnBoot4Test::yaml);

    private static final String OWN = "application/vnd.acme+json";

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

    private static JsonNode yaml(byte[] text) {
        try {
            return JSON.readTree(new com.fasterxml.jackson.dataformat.yaml.YAMLMapper()
                    .readTree(text)
                    .toString());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] get(WebApplicationContext context, String path, String format) throws Exception {
        return MockMvcBuilders.webAppContextSetup(context)
                .build()
                .perform(MockMvcRequestBuilders.get(path).accept(MediaType.parseMediaType(format)))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
    }

    private static void assertShown(WebApplicationContext context, String format, Function<byte[], JsonNode> reader)
            throws Exception {
        JsonNode one = reader.apply(get(context, "/one", format));
        assertEquals("010-****-5678", one.path("tel").asString(), format + one);
        assertEquals("110-123-456789", one.path("account").asString(), format + one);
        assertEquals("02-***-4567", one.path("home").path("tel").asString(), format + one);
        assertEquals("Seoul", one.path("home").path("city").asString(), format + one);
        JsonNode all = reader.apply(get(context, "/all", format));
        assertEquals(2, all.path("content").size(), format + all);
        for (JsonNode row : all.path("content")) {
            assertEquals("010-****-5678", row.path("tel").asString(), format + row);
            assertEquals("***-***-**6789", row.path("account").asString(), format + row);
            assertEquals("02-***-4567", row.path("home").path("tel").asString(), format + row);
        }
    }

    @Test
    @DisplayName("JSON, XML, YAML, CBOR and Smile")
    void everyFormatSaysTheSame() {
        runner.run(context -> {
            assertShown(context, "application/json", JSON::readTree);
            JsonNode json = JSON.readTree(get(context, "/all", "application/json"));
            for (Map.Entry<String, Function<byte[], JsonNode>> format : FORMATS.entrySet()) {
                assertShown(context, format.getKey(), format.getValue());
                assertEquals(json, format.getValue().apply(get(context, "/all", format.getKey())), format.getKey());
            }
        });
    }

    @Test
    @DisplayName("a JsonMapper bean of the application's own: its answers have the module, the bean stays as it is")
    void theApplicationsOwnMapper() {
        JsonMapper own = JsonMapper.builder().build();
        runner.withBean(JsonMapper.class, () -> own).run(context -> {
            assertSame(own, context.getBean(JsonMapper.class));
            assertShown(context, "application/json", JSON::readTree);
            assertTrue(own.writeValueAsString(new Person()).contains("010-1234-5678"));
        });
    }

    @Configuration
    static class OwnConverters implements WebMvcConfigurer {
        @Override
        public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
            JacksonJsonHttpMessageConverter own = new JacksonJsonHttpMessageConverter(new JsonMapper());
            own.setSupportedMediaTypes(List.of(MediaType.parseMediaType(OWN)));
            own.registerMappersForType(
                    Map.class, mappers -> mappers.put(MediaType.parseMediaType(OWN), new JsonMapper()));
            builder.addCustomConverter(own);
        }
    }

    @Test
    @DisplayName("a converter the application adds, and the mapper it has for some types alone")
    void aConverterOfTheApplications() {
        runner.withUserConfiguration(OwnConverters.class).run(context -> assertShown(context, OWN, JSON::readTree));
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
                    assertShown(context, "application/json", JSON::readTree);
                    for (Map.Entry<String, Function<byte[], JsonNode>> format : FORMATS.entrySet()) {
                        assertShown(context, format.getKey(), format.getValue());
                    }
                });
    }

    @Test
    @DisplayName("the parts of a multipart answer: Spring Framework 7.0 and 7.1 keep them in different converters")
    void theParts() {
        runner.run(context -> {
            int jackson = 0;
            for (HttpMessageConverter<?> converter :
                    context.getBean(RequestMappingHandlerAdapter.class).getMessageConverters()) {
                for (Object part : parts(converter)) {
                    if (!(part instanceof AbstractJacksonHttpMessageConverter<?> writes)) continue;
                    jackson++;
                    assertTrue(
                            writes.getMapper().registeredModules().stream()
                                    .anyMatch(module -> MaskJackson2.NAME.equals(module.getModuleName())),
                            part.getClass().getName());
                }
            }
            assertTrue(jackson > 1, "converters on Jackson among the parts: " + jackson);
        });
    }

    private static List<?> parts(HttpMessageConverter<?> converter) throws ReflectiveOperationException {
        for (Method method : converter.getClass().getMethods()) {
            if (method.getName().equals("getPartConverters")) return (List<?>) method.invoke(converter);
        }
        return List.of();
    }

    @Configuration
    static class OnJackson2 implements WebMvcConfigurer {
        @Override
        public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
            builder.withJsonConverter(new MappingJackson2HttpMessageConverter())
                    .withXmlConverter(new MappingJackson2XmlHttpMessageConverter());
        }
    }

    @Test
    @DisplayName("a web layer switched back to Jackson 2")
    void onJackson2() {
        runner.withUserConfiguration(OnJackson2.class).run(context -> {
            assertShown(context, "application/json", JSON::readTree);
            assertShown(context, "application/xml", FORMATS.get("application/xml"));
        });
    }
}
