package io.elasticore.springboot3.mask;

import java.lang.reflect.Field;
import java.util.List;
import java.util.function.UnaryOperator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.AbstractJacksonHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.AbstractJackson2HttpMessageConverter;
import org.springframework.util.ReflectionUtils;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.TokenStreamContext;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.cfg.MapperBuilder;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.BeanPropertyWriter;
import tools.jackson.databind.ser.ValueSerializerModifier;
import tools.jackson.databind.ser.std.StdSerializer;

/**
 * The Jackson 3 module (Spring Boot 4) that writes a {@link Mask} field masked, and the masked parts of a value object.
 * elasticore-springboot3 has the same class on Jackson 2. Spring Boot registers a JacksonModule bean with the application's
 * JsonMapper; a field without {@link Mask}, or one that already names its own serializer, is written as before.
 */
@Configuration(proxyBeanMethods = false)
public class MaskJackson {

    @Bean
    public JacksonModule elastiCoreMaskModule() {
        return module();
    }

    /** The module, for a JsonMapper the application builds itself. */
    public static JacksonModule module() {
        SimpleModule module = new SimpleModule(MaskJackson2.NAME);
        module.setSerializerModifier(new ValueSerializerModifier() {
            @Override
            public List<BeanPropertyWriter> changeProperties(
                    SerializationConfig config,
                    BeanDescription.Supplier beanDesc,
                    List<BeanPropertyWriter> properties) {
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

    /** The mapper with the module: itself where it has it, else one built again with it - a mapper does not change. */
    @SuppressWarnings("unchecked") // built again by its own builder, so of its own class
    public static <M extends ObjectMapper> M with(M mapper) {
        if (isIn(mapper)) return mapper;
        MapperBuilder<?, ?> again = mapper.rebuild();
        return (M) again.addModule(module()).build();
    }

    private static boolean isIn(ObjectMapper mapper) {
        return mapper.registeredModules().stream().anyMatch(has -> MaskJackson2.NAME.equals(has.getModuleName()));
    }

    /** A web converter on Jackson, 3 or 2, writes with the module from here on; any other converter is left as it is. */
    static void addTo(HttpMessageConverter<?> converter) {
        if (converter instanceof AbstractJackson2HttpMessageConverter jackson2) MaskJackson2.addTo(jackson2);
        if (!(converter instanceof AbstractJacksonHttpMessageConverter<?> jackson)) return;
        ObjectMapper mapper = jackson.getMapper();
        if (!isIn(mapper)) {
            // It takes its mapper once, in the constructor. Set there and not in a converter made anew: one of the
            // application's own class says more than its mapper.
            Field own = ConverterModules.field(AbstractJacksonHttpMessageConverter.class, "defaultMapper");
            ReflectionUtils.setField(own, converter, with(mapper));
        }
        UnaryOperator<ObjectMapper> with = MaskJackson::with;
        ConverterModules.mappersOfTypes(
                converter, AbstractJacksonHttpMessageConverter.class, "mapperRegistrations", with);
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
        public void serialize(Object value, JsonGenerator gen, SerializationContext context) {
            if (inListOnly && !inList(gen, context)) {
                context.writeValue(gen, value);
                return;
            }
            gen.writeString(mask.apply(String.valueOf(value)));
        }

        /** Written inside a JSON array at any depth, or by a writer that says it writes a list (the export). */
        static boolean inList(JsonGenerator gen, SerializationContext context) {
            if (Boolean.TRUE.equals(context.getAttribute(Masks.LIST))) return true;
            for (TokenStreamContext c = gen.streamWriteContext(); c != null; c = c.getParent()) {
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
        public void serialize(Object value, JsonGenerator gen, SerializationContext context) {
            Object shown = MaskedParts.shown(value, masks, MaskSerializer.inList(gen, context));
            context.writeValue(gen, shown);
        }
    }
}
