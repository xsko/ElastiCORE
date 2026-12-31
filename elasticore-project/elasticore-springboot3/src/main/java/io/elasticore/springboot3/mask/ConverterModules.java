package io.elasticore.springboot3.mask;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/**
 * Every Jackson converter Spring MVC answers with has the runtime's module ({@link MaskJackson}), so an answer says the
 * same in each format: JSON, XML, YAML, CBOR, Smile, by Spring's converters and by an application's own.
 *
 * <p>It goes over the converters Spring MVC ended up with, whoever configured them, and takes none away. The error
 * answers and the functional endpoints use the same converters.
 */
public class ConverterModules implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RequestMappingHandlerAdapter adapter)
            adapter.getMessageConverters().forEach(this::addTo);
        return bean;
    }

    private void addTo(HttpMessageConverter<?> converter) {
        for (Object part : parts(converter)) {
            if (part instanceof HttpMessageConverter<?> inside) addTo(inside);
        }
        MaskJackson.addTo(converter);
    }

    /**
     * The converters a multipart converter writes its parts with; none for another. Asked by the method's name: up to
     * Spring Framework 7.0 FormHttpMessageConverter has it, from 7.1 MultipartHttpMessageConverter, and a call written
     * for the one does not run with the other.
     */
    private static List<?> parts(HttpMessageConverter<?> converter) {
        Method method = ReflectionUtils.findMethod(converter.getClass(), "getPartConverters");
        if (method == null) return List.of();
        ReflectionUtils.makeAccessible(method);
        return ReflectionUtils.invokeMethod(method, converter) instanceof List<?> parts ? parts : List.of();
    }

    /**
     * Changes the mappers a converter has for some types alone ({@code registerObjectMappersForType}): it answers them
     * type by type only, and does not say which types it has.
     */
    static <M> void mappersOfTypes(
            HttpMessageConverter<?> converter, Class<?> declaring, String field, UnaryOperator<M> change) {
        @SuppressWarnings("unchecked") // what the field is declared as
        Map<Class<?>, Map<MediaType, M>> mappers =
                (Map<Class<?>, Map<MediaType, M>>) ReflectionUtils.getField(field(declaring, field), converter);
        if (mappers == null) return;
        for (Map<MediaType, M> ofType : mappers.values()) ofType.replaceAll((format, mapper) -> change.apply(mapper));
    }

    /** A field of Spring's that no method reads or writes. */
    static Field field(Class<?> declaring, String name) {
        Field field = ReflectionUtils.findField(declaring, name);
        if (field == null) {
            throw new IllegalStateException(declaring.getName() + " has no field " + name
                    + ": this ElastiCORE runtime does not know this Spring Framework yet - take a newer runtime");
        }
        ReflectionUtils.makeAccessible(field);
        return field;
    }
}
