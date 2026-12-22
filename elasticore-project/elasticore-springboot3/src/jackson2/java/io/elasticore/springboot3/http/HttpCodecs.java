package io.elasticore.springboot3.http;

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
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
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
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Period;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import javax.xml.datatype.XMLGregorianCalendar;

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
     * built in, and a date or time value as its toString() (datesAsToString). The JSON mapper itself refuses a date,
     * and a form has always sent one. An object without a property is an empty form, and a decimal keeps its digits
     * (a tree otherwise reads 1200.00 as 1.2E+3).
     */
    private static final ObjectMapper FORM = JSON.copy()
            .registerModule(new JavaTimeModule())
            .registerModule(new Jdk8Module())
            .registerModule(datesAsToString())
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .setNodeFactory(new JsonNodeFactory(true));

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
     * On 3.0 a form sends a date or time value as its toString(), as it did before it followed the JSON: a field's
     * pattern - the generator's @JsonFormat, a @format - is not applied. 3.1 sends the JSON's text. A java.sql date
     * is a Date, and an XMLGregorianCalendar is found by its superclass.
     */
    private static SimpleModule datesAsToString() {
        SimpleModule module = new SimpleModule();
        for (Class<?> type : Arrays.asList(
                Date.class,
                Calendar.class,
                XMLGregorianCalendar.class,
                LocalDate.class,
                LocalDateTime.class,
                LocalTime.class,
                OffsetDateTime.class,
                OffsetTime.class,
                ZonedDateTime.class,
                Instant.class,
                Duration.class,
                Period.class,
                Year.class,
                YearMonth.class,
                MonthDay.class,
                Month.class,
                DayOfWeek.class)) {
            module.addSerializer(type, ToStringSerializer.instance);
        }
        return module;
    }

    /** Adds a form field for each property the JSON of an object holds, under the property's JSON name. */
    static void addFormFields(MultiValueMap<String, String> form, Object source) {
        JsonNode tree = FORM.valueToTree(source);
        for (Iterator<String> names = tree.fieldNames(); names.hasNext(); ) {
            String name = names.next();
            add(form, name, tree.get(name));
        }
    }

    /** Adds one form field, its value as the JSON writes it. */
    static void addFormField(MultiValueMap<String, String> form, String name, Object value) {
        add(form, name, FORM.valueToTree(value));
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
