package io.elasticore.springboot3.http;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamWriteFeature;
import com.fasterxml.jackson.core.exc.StreamWriteException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.introspect.Annotated;
import com.fasterxml.jackson.databind.introspect.JacksonAnnotationIntrospector;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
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
import java.util.Iterator;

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
            .setAnnotationIntrospector(new WriteOnlyAsReadWrite());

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

    /** Adds a form field for each property the JSON of an object holds, under the property's JSON name. */
    static void addFormFields(MultiValueMap<String, String> form, Object source) {
        JsonNode tree = FORM.valueToTree(source);
        for (Iterator<String> names = tree.fieldNames(); names.hasNext(); ) {
            String name = names.next();
            add(form, name, tree.get(name));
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
            form.add(name, value.isTextual() ? value.textValue() : content(json(value)));
        }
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
