package io.elasticore.springboot3.http;

import org.springframework.http.MediaType;
import org.springframework.http.codec.ClientCodecConfigurer;
import org.springframework.http.codec.json.JacksonJsonDecoder;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.http.codec.xml.JacksonXmlDecoder;
import org.springframework.http.codec.xml.JacksonXmlEncoder;
import org.springframework.util.MultiValueMap;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;
import tools.jackson.dataformat.xml.XmlMapper;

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
import java.util.Map;
import javax.xml.datatype.XMLGregorianCalendar;

/**
 * The JSON and XML codecs a port's WebClient reads and writes with, on
 * Jackson 3 (Spring Boot 4). Spring Framework 7 deprecates the Jackson 2
 * codecs for removal; the media types each one accepts are the ones the
 * Jackson 2 version accepts, so a port reads the same responses as before.
 */
final class HttpCodecs {

    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private static final XmlMapper XML = XmlMapper.builder().build();

    /**
     * What a form's fields are read from: the JSON mapper, with a date or time value as its toString()
     * (datesAsToString). The JSON mapper itself, which writes a JSON body, is left as it is.
     */
    private static final JsonMapper FORM =
            JSON.rebuild().addModule(datesAsToString()).build();

    /**
     * What a GET's query is read from: the JSON mapper. A WRITE_ONLY property stays out, as the JSON leaves it out:
     * an address is logged where a body is not, and a password has no place in it.
     */
    private static final JsonMapper QUERY = JSON;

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

    /**
     * Adds a form field for each property the JSON of an object holds, under the property's JSON name. Jackson 3
     * writes an object without a property as an empty one.
     */
    static void addFormFields(MultiValueMap<String, String> form, Object source) {
        for (Map.Entry<String, JsonNode> property : FORM.valueToTree(source).properties()) {
            add(form, property.getKey(), property.getValue());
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
        for (Map.Entry<String, JsonNode> property : tree.properties()) {
            addQueryParam(query, property.getKey(), property.getValue(), leaveOutObjects);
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
            form.add(name, value.isString() ? value.stringValue() : content(json(value)));
        }
    }

    /** A value's JSON text, a decimal in plain digits where Jackson writes it so. */
    private static String json(JsonNode value) {
        try {
            return FORM_TEXT.writeValueAsString(value);
        } catch (StreamWriteException notPlain) {
            // Jackson writes no decimal of a scale past 9999 in plain digits; such a value goes as the JSON writes it.
            return value.toString();
        }
    }

    /** The content of a JSON text that is a string, as the parser reads it; any other text as it is. */
    private static String content(String json) {
        try (JsonParser parser = JSON.createParser(json)) {
            if (parser.nextToken() != JsonToken.VALUE_STRING) {
                return json;
            }
            String text = parser.getString();
            return parser.nextToken() == null ? text : json;
        } catch (JacksonException notJson) {
            // Only a @JsonRawValue can hold text that is not JSON. The parser throws on it, and it goes as it is.
            return json;
        }
    }

    static void configure(ClientCodecConfigurer configurer) {
        configurer.defaultCodecs().jacksonJsonDecoder(
                new JacksonJsonDecoder(JSON,
                        MediaType.APPLICATION_JSON,
                        MediaType.TEXT_HTML,
                        new MediaType("text", "html", StandardCharsets.UTF_8),
                        MediaType.TEXT_PLAIN,
                        new MediaType("text", "plain", StandardCharsets.UTF_8)
                ));
        configurer.defaultCodecs().jacksonJsonEncoder(
                new JacksonJsonEncoder(JSON, MediaType.APPLICATION_JSON));
        configurer.defaultCodecs().jacksonXmlDecoder(
                new JacksonXmlDecoder(XML, MediaType.APPLICATION_XML, MediaType.TEXT_XML));
        configurer.defaultCodecs().jacksonXmlEncoder(
                new JacksonXmlEncoder(XML, MediaType.APPLICATION_XML, MediaType.TEXT_XML));
    }
}
