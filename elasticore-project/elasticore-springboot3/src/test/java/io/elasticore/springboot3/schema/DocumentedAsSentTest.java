package io.elasticore.springboot3.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import io.elasticore.springboot.autoconfigure.ElastiCoreOpenApiAutoConfiguration;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.annotations.media.Schema.AccessMode;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** What the OpenAPI document says of a class, beside the JSON the API has of it. */
class DocumentedAsSentTest {

    /** An enumeration as {@code @json(code)} writes it. */
    @JsonSerialize(using = ByItsCode.class)
    enum Grade {
        GOLD("GLD"),
        IRON("IRN");

        final String code;

        Grade(String code) {
            this.code = code;
        }
    }

    static class ByItsCode extends JsonSerializer<Grade> {
        @Override
        public void serialize(Grade value, JsonGenerator out, SerializerProvider p) throws IOException {
            out.writeString(value.code);
        }
    }

    @JsonSerialize(using = ByItsNumber.class)
    enum Level {
        LOW,
        HIGH
    }

    static class ByItsNumber extends JsonSerializer<Level> {
        @Override
        public void serialize(Level value, JsonGenerator out, SerializerProvider p) throws IOException {
            out.writeNumber(value.ordinal());
        }
    }

    enum Plain {
        ONE,
        TWO
    }

    static class Item {
        public Grade grade;
        public Level level;
        public Plain plain;

        @JsonProperty(value = "user_name")
        public String userName;

        @JsonProperty(value = "pass_word", access = JsonProperty.Access.WRITE_ONLY)
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = RequiredMode.REQUIRED)
        public String password;

        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        public String made;
    }

    static class Above {
        private String hush;
        private String said;

        public String getHush() {
            return hush;
        }

        public void setHush(String hush) {
            this.hush = hush;
        }

        public String getSaid() {
            return said;
        }

        public void setSaid(String said) {
            this.said = said;
        }
    }

    /** Takes a part over and keeps it out of its answers, as a generated value object does. */
    static class Pane extends Above {
        @Override
        @JsonIgnore
        public String getHush() {
            return super.getHush();
        }

        @Override
        @JsonProperty
        public void setHush(String hush) {
            super.setHush(hush);
        }
    }

    private static Map<String, Schema> documented(Class<?> type) {
        ModelConverters converters = new ModelConverters(true);
        converters.addConverter(new DocumentedAsSent());
        return converters.resolveAsResolvedSchema(new AnnotatedType(type)).referencedSchemas;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Schema> properties(Class<?> type) {
        return documented(type).get(type.getSimpleName()).getProperties();
    }

    @Test
    @DisplayName("an enumeration is listed with the codes the JSON has; one of numbers or without a serializer stays")
    void codes() {
        Map<String, Schema> item = properties(Item.class);
        assertEquals(List.of("GLD", "IRN"), item.get("grade").getEnum());
        assertEquals(List.of("LOW", "HIGH"), item.get("level").getEnum());
        assertEquals(List.of("ONE", "TWO"), item.get("plain").getEnum());
    }

    @Test
    @DisplayName("what only a request has is write-only, under the JSON's name, required as before")
    void requestsAlone() {
        Schema<?> item = documented(Item.class).get("Item");
        assertTrue(item.getProperties().containsKey("user_name"));
        assertFalse(item.getProperties().containsKey("password"));
        Schema<?> password = (Schema<?>) item.getProperties().get("pass_word");
        assertEquals(Boolean.TRUE, password.getWriteOnly());
        assertEquals(List.of("pass_word"), item.getRequired());
        assertNull(((Schema<?>) item.getProperties().get("user_name")).getWriteOnly());
        assertEquals(Boolean.TRUE, ((Schema<?>) item.getProperties().get("made")).getReadOnly());
        assertNotEquals(Boolean.TRUE, ((Schema<?>) item.getProperties().get("made")).getWriteOnly());
    }

    @Test
    @DisplayName("a part taken over from the class above that no answer shows is write-only")
    void takenOver() {
        Map<String, Schema> pane = properties(Pane.class);
        assertEquals(Boolean.TRUE, pane.get("hush").getWriteOnly());
        assertNull(pane.get("said").getWriteOnly());
    }

    /** What the DTO of Kotlin says of its properties, each of a type that takes null. */
    static class Said {
        @io.swagger.v3.oas.annotations.media.Schema(description = "name", requiredMode = RequiredMode.REQUIRED)
        String name;

        @io.swagger.v3.oas.annotations.media.Schema(description = "made by", accessMode = AccessMode.READ_ONLY)
        String maker;

        @io.swagger.v3.oas.annotations.media.Schema(description = "kept", requiredMode = RequiredMode.REQUIRED)
        @JsonProperty(value = "kept_by", access = JsonProperty.Access.WRITE_ONLY)
        String keeper;

        @io.swagger.v3.oas.annotations.media.Schema(description = "in no document")
        String gone;

        String nothing;
    }

    private static Schema<?> orNull(String reference) {
        Schema<?> none = new Schema<>();
        none.setTypes(new LinkedHashSet<>(List.of("null")));
        Schema<Object> out = new Schema<>();
        out.setOneOf(new ArrayList<>(List.of(new Schema<>().$ref(reference), none)));
        return out;
    }

    @Test
    @DisplayName("a Kotlin property says what the model says of it, and a required one takes no null")
    void kotlin() {
        Schema<?> name = new Schema<>();
        name.setTypes(new LinkedHashSet<>(List.of("string", "null")));
        name.setNullable(true);
        Schema<?> maker = orNull("#/components/schemas/MakerDTO");
        Schema<?> keeper = orNull("#/components/schemas/MakerDTO");
        Schema<?> nothing = new StringSchema();
        Schema<?> schema = new ObjectSchema()
                .addProperty("name", name)
                .addProperty("maker", maker)
                .addProperty("kept_by", keeper)
                .addProperty("nothing", nothing);
        DocumentedAsSent.properties(Said.class, schema);

        assertEquals(new LinkedHashSet<>(List.of("string")), name.getTypes());
        assertNull(name.getNullable());
        assertEquals("made by", maker.getDescription());
        assertEquals(Boolean.TRUE, maker.getReadOnly());
        assertEquals(2, maker.getOneOf().size());
        assertEquals("kept", keeper.getDescription());
        assertEquals(Boolean.TRUE, keeper.getWriteOnly());
        assertEquals(1, keeper.getOneOf().size());
        assertNull(nothing.getDescription());
    }

    @Test
    @DisplayName("an application with springdoc has the converter; one without has nothing to say it to")
    void inAnApplication() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ElastiCoreOpenApiAutoConfiguration.class));
        runner.run(context ->
                assertEquals(1, context.getBeansOfType(DocumentedAsSent.class).size()));
        runner.withClassLoader(new FilteredClassLoader("io.swagger.v3.core"))
                .run(context -> assertFalse(context.containsBean("elastiCoreDocumentedAsSent")));
    }
}
