package io.elasticore.springboot3.mask;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonStreamContext;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.BeanPropertyWriter;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import java.io.IOException;
import java.util.List;
import java.util.function.UnaryOperator;
import org.springframework.http.converter.json.AbstractJackson2HttpMessageConverter;

/**
 * The Jackson 2 module that writes a {@link Mask} field masked, and the masked parts of a value object. On Spring Boot 3
 * it is the module of {@code MaskJackson}; Spring Boot 4 has web converters on Jackson 2 beside those on Jackson 3.
 */
public final class MaskJackson2 {

    static final String NAME = "elasticore-mask";

    private MaskJackson2() {}

    /** The module, for an ObjectMapper the application builds itself. */
    public static Module module() {
        SimpleModule module = new SimpleModule(NAME);
        module.setSerializerModifier(new BeanSerializerModifier() {
            @Override
            public List<BeanPropertyWriter> changeProperties(
                    SerializationConfig config, BeanDescription beanDesc, List<BeanPropertyWriter> properties) {
                for (BeanPropertyWriter property : properties) {
                    List<Mask> masks = MaskedParts.masks(
                            property.getAnnotation(Mask.class), property.getAnnotation(Mask.List.class));
                    if (masks.isEmpty() || property.hasSerializer()) continue;
                    Mask whole = MaskedParts.whole(masks);
                    property.assignSerializer(whole != null ? new MaskSerializer(whole) : new PartsSerializer(masks));
                }
                return properties;
            }
        });
        return module;
    }

    /** The mapper with the module: itself where it has it, else a copy - whatever else uses the mapper keeps it as it is. */
    public static ObjectMapper with(ObjectMapper mapper) {
        if (mapper.getRegisteredModuleIds().contains(NAME)) return mapper;
        ObjectMapper copy;
        try {
            copy = mapper.copy();
        } catch (IllegalStateException notCopied) {
            // A class of the application's that says no copy(): the mapper itself takes the module.
            copy = mapper;
        }
        return copy.registerModule(module());
    }

    /** The converter writes with the module from here on, and so do the mappers it has for some types alone. */
    static void addTo(AbstractJackson2HttpMessageConverter converter) {
        converter.setObjectMapper(with(converter.getObjectMapper()));
        UnaryOperator<ObjectMapper> with = MaskJackson2::with;
        ConverterModules.mappersOfTypes(
                converter, AbstractJackson2HttpMessageConverter.class, "objectMapperRegistrations", with);
    }

    static final class MaskSerializer extends StdSerializer<Object> {

        private final UnaryOperator<String> mask;

        /** {@link MaskScope#LIST}: masked only inside a list. */
        private final boolean inListOnly;

        MaskSerializer(Mask mask) {
            super(Object.class);
            this.mask = Masks.of(mask);
            this.inListOnly = mask.scope() == MaskScope.LIST;
        }

        @Override
        public void serialize(Object value, JsonGenerator gen, SerializerProvider provider) throws IOException {
            if (inListOnly && !inList(gen, provider)) {
                provider.defaultSerializeValue(value, gen);
                return;
            }
            gen.writeString(mask.apply(String.valueOf(value)));
        }

        /** Written inside a JSON array at any depth, or by a writer that says it writes a list (the export). */
        static boolean inList(JsonGenerator gen, SerializerProvider provider) {
            if (Boolean.TRUE.equals(provider.getAttribute(Masks.LIST))) return true;
            for (JsonStreamContext c = gen.getOutputContext(); c != null; c = c.getParent()) {
                if (c.inArray()) return true;
            }
            return false;
        }
    }

    /** A value object written as ever, but for its masked parts ({@link Mask#part()}). */
    static final class PartsSerializer extends StdSerializer<Object> {

        private final transient List<Mask> masks;

        PartsSerializer(List<Mask> masks) {
            super(Object.class);
            this.masks = masks;
        }

        @Override
        public void serialize(Object value, JsonGenerator gen, SerializerProvider provider) throws IOException {
            Object shown = MaskedParts.shown(value, masks, MaskSerializer.inList(gen, provider));
            provider.defaultSerializeValue(shown, gen);
        }
    }
}
