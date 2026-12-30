package io.elasticore.springboot3.http;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.elasticore.runtime.port.SentReference;
import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ClientCodecConfigurer;
import org.springframework.http.codec.json.JacksonJsonDecoder;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.http.codec.xml.JacksonXmlDecoder;
import org.springframework.http.codec.xml.JacksonXmlEncoder;
import org.springframework.util.MimeType;
import org.springframework.util.MultiValueMap;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.databind.AnnotationIntrospector;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.cfg.MapperBuilder;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.Annotated;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.introspect.JacksonAnnotationIntrospector;
import tools.jackson.databind.introspect.NopAnnotationIntrospector;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.TypeSerializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.node.POJONode;
import tools.jackson.databind.ser.FilterProvider;
import tools.jackson.databind.ser.PropertyFilter;
import tools.jackson.databind.ser.std.SimpleBeanPropertyFilter;
import tools.jackson.databind.ser.std.StdSerializer;
import tools.jackson.dataformat.xml.XmlMapper;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * The JSON and XML codecs a port's WebClient reads and writes with, on
 * Jackson 3 (Spring Boot 4). Spring Framework 7 deprecates the Jackson 2
 * codecs for removal; the media types each one accepts are the ones the
 * Jackson 2 version accepts, so a port reads the same responses as before.
 */
final class HttpCodecs {

    // null for a primitive is 0 or false, as on Jackson 2: the other side's reply is not ours to refuse.
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(
                    DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();

    private static final XmlMapper XML = XmlMapper.builder()
            .disable(
                    DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();

    /**
     * What a form's fields are read from: the JSON mapper, with WRITE_ONLY read as read-write
     * (WriteOnlyAsReadWrite). The JSON mapper itself, which writes a JSON body, is left as it is.
     */
    private static final JsonMapper FORM =
            JSON.rebuild().annotationIntrospector(new WriteOnlyAsReadWrite()).build();

    /** What the parts of a multipart body are read from: the form's mapper, which keeps a file as it is. */
    private static final JsonMapper PARTS =
            FORM.rebuild().addModule(filesKept()).build();

    /**
     * What a GET's query is read from: the JSON mapper. A WRITE_ONLY property stays out, as the JSON leaves it out:
     * an address is logged where a body is not, and a password has no place in it.
     */
    private static final JsonMapper QUERY = JSON;

    /** Writes a form value's JSON text, a decimal in plain digits: a money of 12350 is 12350, not 1.235E+4. */
    private static final ObjectWriter FORM_TEXT = FORM.writer().with(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN);

    /** The codecs of a body in which nothing refers to a row: what each port wrote with before there was any other. */
    static final HttpCodecs PLAIN =
            new HttpCodecs(JSON, XML, FORM, PARTS, JSON, HttpApiClient.DEFAULT_MAX_IN_MEMORY_SIZE);

    private final JsonMapper json;
    private final XmlMapper xml;
    private final JsonMapper form;
    private final JsonMapper parts;
    private final JsonMapper part;
    private final int maxInMemorySize;

    private HttpCodecs(
            JsonMapper json, XmlMapper xml, JsonMapper form, JsonMapper parts, JsonMapper part, int maxInMemorySize) {
        this.json = json;
        this.xml = xml;
        this.form = form;
        this.parts = parts;
        this.part = part;
        this.maxInMemorySize = maxInMemorySize;
    }

    /** The same codecs for answers of so many bytes, -1 for any number. */
    HttpCodecs reading(int bytes) {
        return bytes == maxInMemorySize ? this : new HttpCodecs(json, xml, form, parts, part, bytes);
    }

    /** The codecs of a port: of a row its body refers to, they write what the port's interface says. */
    static HttpCodecs of(SentReferences references) {
        if (references.isEmpty()) {
            return PLAIN;
        }
        JsonMapper kept = keeping(references, JSON, JSON.rebuild()).build();
        return new HttpCodecs(
                kept,
                keeping(references, XML, XML.rebuild()).build(),
                keeping(references, FORM, FORM.rebuild()).build(),
                keeping(references, PARTS, PARTS.rebuild()).build(),
                kept,
                PLAIN.maxInMemorySize);
    }

    private static <B extends MapperBuilder<?, B>> B keeping(
            SentReferences references, ObjectMapper mapper, B builder) {
        return builder.annotationIntrospector(AnnotationIntrospector.pair(
                        new MarkedReferences(references),
                        mapper.serializationConfig().getAnnotationIntrospector()))
                .filterProvider(new ReferenceFilters());
    }

    /** Marks each relation of a body, so that its rows are written through ReferenceFilters. */
    private static final class MarkedReferences extends NopAnnotationIntrospector {
        private static final long serialVersionUID = 1L;

        private final SentReferences references;

        MarkedReferences(SentReferences references) {
            this.references = references;
        }

        @Override
        public Object findFilterId(MapperConfig<?> config, Annotated annotated) {
            return annotated instanceof AnnotatedMember member
                    ? references.readBy(member.getDeclaringClass(), member.getName())
                    : null;
        }
    }

    /** Lets out of a row what the relation to it names. */
    private static final class ReferenceFilters extends FilterProvider {

        @Override
        public PropertyFilter findPropertyFilter(SerializationContext context, Object relation, Object row) {
            return relation instanceof SentReference reference
                    ? SimpleBeanPropertyFilter.filterOutAllExcept(SentReferences.names(reference, row))
                    : null;
        }

        @Override
        public FilterProvider snapshot() {
            return this;
        }
    }

    /**
     * Reads WRITE_ONLY as read-write. The JSON leaves a WRITE_ONLY property out when it writes; a form is a request,
     * and a client secret is what a token form sends, so the form writes it as the JSON writes the rest: under the
     * name the JSON gives it, in its @JsonFormat. The form mapper only writes.
     */
    private static final class WriteOnlyAsReadWrite extends JacksonAnnotationIntrospector {
        private static final long serialVersionUID = 1L;

        @Override
        public JsonProperty.Access findPropertyAccess(MapperConfig<?> config, Annotated annotated) {
            JsonProperty.Access access = super.findPropertyAccess(config, annotated);
            return access == JsonProperty.Access.WRITE_ONLY ? JsonProperty.Access.READ_WRITE : access;
        }
    }

    /** Keeps a file in the tree as the object it is. */
    private static final class FileKept extends StdSerializer<Object> {

        FileKept() {
            super(Object.class);
        }

        @Override
        public void serialize(Object file, JsonGenerator tree, SerializationContext context) {
            tree.writeEmbeddedObject(file);
        }

        @Override
        public void serializeWithType(
                Object file, JsonGenerator tree, SerializationContext context, TypeSerializer type) {
            serialize(file, tree, context);
        }
    }

    private static JacksonModule filesKept() {
        SimpleModule files = new SimpleModule("elasticore-files");
        for (Class<?> file : MultipartParts.FILES) {
            files.addSerializer(file, new FileKept());
        }
        return files;
    }

    /**
     * Adds a form field for each property the JSON of an object holds, under the property's JSON name. Jackson 3
     * writes a date as text and an object without a property as an empty one.
     */
    void addFormFields(MultiValueMap<String, String> fields, Object source) {
        for (Map.Entry<String, JsonNode> property : form.valueToTree(source).properties()) {
            add(fields, property.getKey(), property.getValue());
        }
    }

    /**
     * Adds the parts of a multipart body: the fields a form of the same object has, each under the name of its Java
     * field. A file is sent as it is, a byte array as its bytes, and an object inside the object as its JSON. A value
     * that only a getter computes is no part, and a map's parts are its keys.
     */
    void addParts(MultiValueMap<String, Object> body, Object source) {
        JsonNode tree = parts.valueToTree(source);
        if (!tree.isObject()) {
            throw new IllegalArgumentException("A multipart body is an object whose fields are the parts, and "
                    + source.getClass().getName() + " has no named values. Put it in a DTO.");
        }
        Map<String, String> fields = source instanceof Map ? Map.of() : fieldsByName(source.getClass());
        for (Map.Entry<String, JsonNode> property : tree.properties()) {
            String field = fields.getOrDefault(property.getKey(), property.getKey());
            if (field != null) {
                addPart(body, field, property.getValue());
            }
        }
    }

    /** The Java field of each property, by the property's JSON name; null for a getter that reads no field. */
    private static Map<String, String> fieldsByName(Class<?> type) {
        SerializationContext context = PARTS._serializationContext();
        JavaType bean = PARTS.constructType(type);
        Map<String, String> fields = new HashMap<>();
        for (BeanPropertyDefinition property : context.introspectBeanDescription(
                        bean, context.introspectClassAnnotations(bean))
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
        Object kept = value.isPojo() ? ((POJONode) value).getPojo() : value.isBinary() ? value.binaryValue() : null;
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
            form.add(name, text(value));
        }
    }

    /** A date, an enum or a UUID as a query has it: its JSON text. */
    static String text(Object value) {
        return text(QUERY.<JsonNode>valueToTree(value));
    }

    private static String text(JsonNode value) {
        return value.isString() ? value.stringValue() : content(json(value));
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

    /** The JSON of a part with a type of its own (@contentType). */
    String partJson(Object value) {
        return part.writeValueAsString(value);
    }

    /** The XML of a part with a type of its own. */
    String partXml(Object value) {
        return xml.writeValueAsString(value);
    }

    /** Writes a request's body, which is one value. Spring Framework 7 refuses it as a stream, and sends no XML. */
    private static final class OneXmlDocument extends JacksonXmlEncoder {

        OneXmlDocument(XmlMapper xml) {
            super(xml, MediaType.APPLICATION_XML, MediaType.TEXT_XML);
        }

        @Override
        public Flux<DataBuffer> encode(
                Publisher<?> body,
                DataBufferFactory buffers,
                ResolvableType type,
                MimeType mimeType,
                Map<String, Object> hints) {
            return body instanceof Mono<?> one
                    ? one.map(value -> encodeValue(value, buffers, type, mimeType, hints))
                            .flux()
                    : super.encode(body, buffers, type, mimeType, hints);
        }
    }

    void configure(ClientCodecConfigurer configurer) {
        configurer.defaultCodecs().maxInMemorySize(maxInMemorySize);
        configurer.defaultCodecs().jacksonJsonDecoder(
                new JacksonJsonDecoder(JSON,
                        MediaType.APPLICATION_JSON,
                        MediaType.TEXT_HTML,
                        new MediaType("text", "html", StandardCharsets.UTF_8),
                        MediaType.TEXT_PLAIN,
                        new MediaType("text", "plain", StandardCharsets.UTF_8)
                ));
        configurer.defaultCodecs().jacksonJsonEncoder(new JacksonJsonEncoder(json, MediaType.APPLICATION_JSON));
        configurer.defaultCodecs().jacksonXmlDecoder(
                new JacksonXmlDecoder(XML, MediaType.APPLICATION_XML, MediaType.TEXT_XML));
        configurer.defaultCodecs().jacksonXmlEncoder(new OneXmlDocument(xml));
    }
}
