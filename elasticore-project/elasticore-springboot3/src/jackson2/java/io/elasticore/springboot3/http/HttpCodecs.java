package io.elasticore.springboot3.http;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamWriteFeature;
import com.fasterxml.jackson.core.exc.StreamWriteException;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.introspect.Annotated;
import com.fasterxml.jackson.databind.introspect.BeanPropertyDefinition;
import com.fasterxml.jackson.databind.introspect.JacksonAnnotationIntrospector;
import com.fasterxml.jackson.databind.jsontype.TypeSerializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.node.BinaryNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.POJONode;
import com.fasterxml.jackson.databind.ser.BeanPropertyWriter;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ClientCodecConfigurer;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.http.codec.json.Jackson2JsonEncoder;
import org.springframework.util.MultiValueMap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The JSON and XML codecs a port's WebClient reads and writes with, on
 * Jackson 2 (Spring Boot 3). elasticore-springboot4 has the same class on
 * Jackson 3: the client calls one name and each runtime brings its own.
 */
final class HttpCodecs {

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static final XmlMapper XML = new XmlMapper();

    /**
     * What a form's fields are read from: the JSON mapper with the Java time and JDK 8 modules, which Jackson 3 has
     * built in, and WRITE_ONLY read as read-write (WriteOnlyAsReadWrite). The JSON mapper itself refuses a date, and
     * a form has always sent one. A date and a duration are written as text, an object without a property is an empty
     * form, and a decimal keeps its digits (a tree otherwise reads 1200.00 as 1.2E+3).
     */
    private static final ObjectMapper FORM = JSON.copy()
            .registerModule(new JavaTimeModule())
            .registerModule(new Jdk8Module())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(SerializationFeature.WRITE_DURATIONS_AS_TIMESTAMPS)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .setNodeFactory(new JsonNodeFactory(true))
            .setAnnotationIntrospector(new WriteOnlyAsReadWrite())
            .registerModule(new SimpleModule("elasticore-own-fields").setSerializerModifier(new OwnFields()));

    /** What the parts of a multipart body are read from: the form's mapper, which keeps a file as it is. */
    private static final ObjectMapper PARTS = FORM.copy().registerModule(filesKept());

    /**
     * What a GET's query is read from: the JSON's names and values, a date as text. A WRITE_ONLY property stays out,
     * as the JSON leaves it out: an address is logged where a body is not, and a password has no place in it.
     */
    private static final ObjectMapper QUERY = JSON.copy()
            .registerModule(new JavaTimeModule())
            .registerModule(new Jdk8Module())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(SerializationFeature.WRITE_DURATIONS_AS_TIMESTAMPS)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .setNodeFactory(new JsonNodeFactory(true));

    /** Writes a form value's JSON text, a decimal in plain digits: a money of 12350 is 12350, not 1.235E+4. */
    private static final ObjectWriter FORM_TEXT = FORM.writer().with(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN);

    private HttpCodecs() {
    }

    /**
     * Reads WRITE_ONLY as read-write. The JSON leaves a WRITE_ONLY property out when it writes; a form is a request,
     * and a client secret is what a token form sends, so the form writes it as the JSON writes the rest: under the
     * name the JSON gives it, in its @JsonFormat. The form mapper only writes.
     */
    private static final class WriteOnlyAsReadWrite extends JacksonAnnotationIntrospector {
        private static final long serialVersionUID = 1L;

        @Override
        public JsonProperty.Access findPropertyAccess(Annotated annotated) {
            JsonProperty.Access access = super.findPropertyAccess(annotated);
            return access == JsonProperty.Access.WRITE_ONLY ? JsonProperty.Access.READ_WRITE : access;
        }
    }

    /**
     * A WRITE_ONLY property in a request: written where it is the request's own object's, and not in an object inside
     * that one, which is its JSON.
     */
    private static final class OwnField extends BeanPropertyWriter {
        private static final long serialVersionUID = 1L;

        OwnField(BeanPropertyWriter property) {
            super(property);
        }

        @Override
        public void serializeAsField(Object bean, JsonGenerator tree, SerializerProvider provider) throws Exception {
            if (tree.getOutputContext().getParent().inRoot()) {
                super.serializeAsField(bean, tree, provider);
            }
        }
    }

    private static final class OwnFields extends BeanSerializerModifier {
        private static final long serialVersionUID = 1L;

        @Override
        public List<BeanPropertyWriter> changeProperties(
                SerializationConfig config, BeanDescription bean, List<BeanPropertyWriter> properties) {
            properties.replaceAll(property -> {
                JsonProperty said = property.getAnnotation(JsonProperty.class);
                return said != null && said.access() == JsonProperty.Access.WRITE_ONLY
                        ? new OwnField(property)
                        : property;
            });
            return properties;
        }
    }

    /** Keeps a file in the tree as the object it is. */
    private static final class FileKept extends StdSerializer<Object> {
        private static final long serialVersionUID = 1L;

        FileKept() {
            super(Object.class);
        }

        @Override
        public void serialize(Object file, JsonGenerator tree, SerializerProvider provider) throws IOException {
            tree.writeEmbeddedObject(file);
        }

        @Override
        public void serializeWithType(Object file, JsonGenerator tree, SerializerProvider provider, TypeSerializer type)
                throws IOException {
            serialize(file, tree, provider);
        }
    }

    private static Module filesKept() {
        SimpleModule files = new SimpleModule("elasticore-files");
        for (Class<?> file : MultipartParts.FILES) {
            files.addSerializer(file, new FileKept());
        }
        return files;
    }

    /** Adds a form field for each property the JSON of an object holds, under the property's JSON name. */
    static void addFormFields(MultiValueMap<String, String> form, Object source) {
        JsonNode tree = FORM.valueToTree(source);
        for (Iterator<String> names = tree.fieldNames(); names.hasNext(); ) {
            String name = names.next();
            add(form, name, tree.get(name));
        }
    }

    /**
     * Adds the parts of a multipart body: the fields a form of the same object has, each under the name of its Java
     * field. A file is sent as it is, a byte array as its bytes, and an object inside the object as its JSON. A value
     * that only a getter computes is no part, and a map's parts are its keys.
     */
    static void addParts(MultiValueMap<String, Object> parts, Object source) {
        JsonNode tree = PARTS.valueToTree(source);
        if (!tree.isObject()) {
            throw new IllegalArgumentException("A multipart body is an object whose fields are the parts, and "
                    + source.getClass().getName() + " has no named values. Put it in a DTO.");
        }
        Map<String, String> fields = source instanceof Map ? Collections.emptyMap() : fieldsByName(source.getClass());
        for (Iterator<String> names = tree.fieldNames(); names.hasNext(); ) {
            String name = names.next();
            String part = fields.getOrDefault(name, name);
            if (part != null) {
                addPart(parts, part, tree.get(name));
            }
        }
    }

    /** The Java field of each property, by the property's JSON name; null for a getter that reads no field. */
    private static Map<String, String> fieldsByName(Class<?> type) {
        Map<String, String> fields = new HashMap<>();
        for (BeanPropertyDefinition property : PARTS.getSerializationConfig()
                .introspect(PARTS.constructType(type))
                .findProperties()) {
            fields.put(
                    property.getName(),
                    property.getField() != null
                            ? property.getField().getName()
                            : MultipartParts.fieldRead(
                                    type, property.getAccessor().getName()));
        }
        return fields;
    }

    /** A list is one part for each element, and null is no part, as in a form. */
    private static void addPart(MultiValueMap<String, Object> parts, String name, JsonNode value) {
        Object kept = value.isPojo()
                ? ((POJONode) value).getPojo()
                : value.isBinary() ? ((BinaryNode) value).binaryValue() : null;
        if (value.isArray()) {
            for (JsonNode element : value) {
                addPart(parts, name, element);
            }
        } else if (MultipartParts.isFile(kept)) {
            parts.add(name, MultipartParts.file(kept));
        } else if (kept instanceof byte[]) {
            parts.add(name, kept);
        } else if (value.isObject()) {
            parts.add(name, MultipartParts.json(json(value)));
        } else if (!value.isNull()) {
            parts.add(name, text(value));
        }
    }

    /**
     * Adds a query parameter for each property the JSON of a GET's object holds, as a form field is added: a list is
     * one parameter for each element, and null is no parameter. A value with no property names is refused. An object
     * inside the object has no query form: it is refused, or left out where the caller always left it out.
     */
    static void addQueryParams(MultiValueMap<String, String> query, Object source, boolean leaveOutObjects) {
        JsonNode tree = QUERY.valueToTree(source);
        if (!tree.isObject()) {
            throw new IllegalArgumentException("A GET sends its object as query parameters, and "
                    + source.getClass().getName() + " has no named values. Put it in a DTO.");
        }
        for (Iterator<String> names = tree.fieldNames(); names.hasNext(); ) {
            String name = names.next();
            addQueryParam(query, name, tree.get(name), leaveOutObjects);
        }
    }

    private static void addQueryParam(
            MultiValueMap<String, String> query, String name, JsonNode value, boolean leaveOutObjects) {
        for (JsonNode element : value.isArray() ? value : Collections.singletonList(value)) {
            if (!element.isObject() && !element.isArray()) {
                add(query, name, element);
            } else if (!leaveOutObjects) {
                throw new IllegalArgumentException("A GET sends its object as query parameters, and '" + name
                        + "' holds an object or a nested list."
                        + " Send it with @post, or as fields of the DTO itself.");
            }
        }
    }

    /**
     * A value goes as its JSON text, and when that JSON text is a string, as the string's content. A list is one
     * field for each element, and null is no field.
     */
    private static void add(MultiValueMap<String, String> form, String name, JsonNode value) {
        if (value.isArray()) {
            for (JsonNode element : value) {
                add(form, name, element);
            }
        } else if (!value.isNull()) {
            form.add(name, text(value));
        }
    }

    private static String text(JsonNode value) {
        return value.isTextual() ? value.textValue() : content(json(value));
    }

    /** A value's JSON text, a decimal in plain digits where Jackson writes it so. */
    private static String json(JsonNode value) {
        try {
            return FORM_TEXT.writeValueAsString(value);
        } catch (StreamWriteException notPlain) {
            // Jackson writes no decimal of a scale past 9999 in plain digits; such a value goes as the JSON writes it.
            return value.toString();
        } catch (JsonProcessingException e) {
            // Jackson 2 declares that writing may fail otherwise; it fails as valueToTree does.
            throw new IllegalArgumentException(e);
        }
    }

    /** The content of a JSON text that is a string, as the parser reads it; any other text as it is. */
    private static String content(String json) {
        try (JsonParser parser = JSON.createParser(json)) {
            if (parser.nextToken() != JsonToken.VALUE_STRING) {
                return json;
            }
            String text = parser.getText();
            return parser.nextToken() == null ? text : json;
        } catch (IOException notJson) {
            // Only a @JsonRawValue can hold text that is not JSON. The parser throws on it, and it goes as it is.
            return json;
        }
    }

    static void configure(ClientCodecConfigurer configurer) {
        configurer.defaultCodecs().jackson2JsonDecoder(
                new Jackson2JsonDecoder(JSON,
                        MediaType.APPLICATION_JSON,
                        MediaType.TEXT_HTML,
                        new MediaType("text", "html", StandardCharsets.UTF_8),
                        MediaType.TEXT_PLAIN,
                        new MediaType("text", "plain", StandardCharsets.UTF_8)
                ));
        configurer.defaultCodecs().jackson2JsonEncoder(
                new Jackson2JsonEncoder(JSON, MediaType.APPLICATION_JSON));
        configurer.customCodecs().register(
                new Jackson2JsonDecoder(XML,
                        MediaType.APPLICATION_XML,
                        MediaType.TEXT_XML
                ));
        configurer.customCodecs().register(
                new Jackson2JsonEncoder(XML,
                        MediaType.APPLICATION_XML,
                        MediaType.TEXT_XML
                ));
    }
}
