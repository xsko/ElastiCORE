package io.elasticore.springboot3.schema;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.introspect.BeanPropertyDefinition;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the OpenAPI document (springdoc) reads off the generated classes otherwise than the JSON has it:
 * <ul>
 *   <li>an enumeration that writes itself by a code ({@code @json}) is listed with the codes, not with the constants'
 *       names, which the API refuses;</li>
 *   <li>a property a request has and no answer ({@code @writeonly}) is called what the JSON calls it ({@code @json}), and
 *       write-only also where a class takes it over from the one above;</li>
 *   <li>a Kotlin property is of a type that takes null whatever the model says. One the document calls required is
 *       not null, and one that holds a DTO keeps the description and the readOnly its {@code @Schema} gives it: they
 *       were lost where the null was added.</li>
 * </ul>
 * Everything else is what springdoc says.
 */
public final class DocumentedAsSent implements ModelConverter {

    private static final String REFERENCE = "#/components/schemas/";
    private static final String NULL = "null";

    @Override
    public Schema<?> resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        Schema<?> resolved = chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
        if (resolved == null || type.getType() == null) return resolved;
        JavaType java = Json.mapper().constructType(type.getType());
        Class<?> declared = java.getRawClass();
        String ref = resolved.get$ref();
        // One to another document (@Schema(ref = "pet.yaml")) is the application's own.
        if (ref != null && !ref.startsWith(REFERENCE)) return resolved;
        Schema<?> schema = ref == null ? resolved : context.getDefinedModels().get(ref.substring(REFERENCE.length()));
        if (schema == null) return resolved;
        if (declared.isEnum()) codes(declared, schema);
        if (schema.getProperties() == null) return resolved;
        requestsAlone(java, schema);
        if (isKotlin(declared)) properties(declared, schema);
        return resolved;
    }

    /** The values of an enumeration with a serializer of its own, as that writes them. */
    @SuppressWarnings("unchecked")
    private static void codes(Class<?> declared, Schema<?> schema) {
        if (!declared.isAnnotationPresent(JsonSerialize.class) || schema.getEnum() == null) return;
        ObjectMapper json = Json.mapper();
        Set<Object> sent = new LinkedHashSet<>();
        for (Object constant : declared.getEnumConstants()) {
            JsonNode value = json.valueToTree(constant);
            // Another kind than the document's strings: left as it is.
            if (!value.isTextual()) return;
            sent.add(value.textValue());
        }
        ((Schema<Object>) schema).setEnum(new ArrayList<>(sent));
    }

    /** The properties Jackson reads and does not write. */
    static void requestsAlone(JavaType type, Schema<?> schema) {
        BeanDescription written = Json.mapper().getSerializationConfig().introspect(type);
        Set<String> answered = new HashSet<>();
        for (BeanPropertyDefinition p : written.findProperties()) if (p.couldSerialize()) answered.add(p.getName());
        BeanDescription read = Json.mapper().getDeserializationConfig().introspect(type);
        for (BeanPropertyDefinition p : read.findProperties()) {
            if (answered.contains(p.getName()) || !p.couldDeserialize()) continue;
            if (!p.getName().equals(p.getInternalName()) && !answered.contains(p.getInternalName())) {
                rename(schema, p.getInternalName(), p.getName());
            }
            Schema<?> property = (Schema<?>) schema.getProperties().get(p.getName());
            if (property != null) property.setWriteOnly(true);
        }
    }

    private static void rename(Schema<?> schema, String from, String to) {
        if (!schema.getProperties().containsKey(from) || schema.getProperties().containsKey(to)) return;
        Map<String, Schema> renamed = new LinkedHashMap<>();
        schema.getProperties().forEach((name, property) -> renamed.put(name.equals(from) ? to : name, property));
        schema.setProperties(renamed);
        if (schema.getRequired() == null) return;
        List<String> required = new ArrayList<>(schema.getRequired());
        required.replaceAll(name -> name.equals(from) ? to : name);
        schema.setRequired(required);
    }

    private static boolean isKotlin(Class<?> type) {
        for (Annotation a : type.getDeclaredAnnotations()) {
            if (a.annotationType().getName().equals("kotlin.Metadata")) return true;
        }
        return false;
    }

    static void properties(Class<?> declared, Schema<?> schema) {
        for (Class<?> c = declared; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                io.swagger.v3.oas.annotations.media.Schema said =
                        f.getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
                if (said == null) continue;
                JsonProperty json = f.getAnnotation(JsonProperty.class);
                String name = json == null || json.value().isEmpty() ? f.getName() : json.value();
                Schema<?> property = (Schema<?>) schema.getProperties().get(name);
                if (property != null) asSaid(property, said, json);
            }
        }
    }

    /** What the property's own annotations say, which the null a Kotlin type takes has covered. */
    private static void asSaid(Schema<?> property, io.swagger.v3.oas.annotations.media.Schema said, JsonProperty json) {
        if (said.requiredMode() == io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED) notNull(property);
        if (!wrapsAReference(property)) return;
        if (property.getDescription() == null && !said.description().isEmpty())
            property.setDescription(said.description());
        if (said.accessMode() == io.swagger.v3.oas.annotations.media.Schema.AccessMode.READ_ONLY)
            property.setReadOnly(true);
        if (json != null && json.access() == JsonProperty.Access.WRITE_ONLY && property.getReadOnly() == null)
            property.setWriteOnly(true);
    }

    private static void notNull(Schema<?> property) {
        property.setNullable(null);
        if (property.getTypes() != null && property.getTypes().size() > 1) {
            Set<String> types = new LinkedHashSet<>(property.getTypes());
            types.remove(NULL);
            property.setTypes(types);
        }
        if (property.getOneOf() == null) return;
        List<Schema> kinds = new ArrayList<>(property.getOneOf());
        kinds.removeIf(kind -> kind.getTypes() != null && kind.getTypes().equals(Set.of(NULL)));
        if (!kinds.isEmpty()) property.setOneOf(kinds);
    }

    /** One the DTO of a row or of a value is held in: oneOf (OpenAPI 3.1) or allOf (3.0) around its reference. */
    private static boolean wrapsAReference(Schema<?> property) {
        List<Schema> around = property.getOneOf() != null ? property.getOneOf() : property.getAllOf();
        return around != null && !around.isEmpty() && around.get(0).get$ref() != null;
    }
}
