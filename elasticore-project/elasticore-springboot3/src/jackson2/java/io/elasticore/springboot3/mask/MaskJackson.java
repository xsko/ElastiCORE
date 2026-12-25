package io.elasticore.springboot3.mask;

import com.fasterxml.jackson.databind.Module;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.AbstractJackson2HttpMessageConverter;

/**
 * The Jackson 2 module (Spring Boot 3) that writes a {@link Mask} field masked, and the masked parts of a value object.
 * elasticore-springboot4 has the same class on Jackson 3. Spring Boot registers a Module bean with the application's
 * ObjectMapper; a field without {@link Mask}, or one that already names its own serializer, is written as before.
 */
@Configuration(proxyBeanMethods = false)
public class MaskJackson {

    @Bean
    public Module elastiCoreMaskModule() {
        return module();
    }

    /** The module, for an ObjectMapper the application builds itself. */
    public static Module module() {
        return MaskJackson2.module();
    }

    /** A web converter on Jackson writes with the module from here on; any other converter is left as it is. */
    static void addTo(HttpMessageConverter<?> converter) {
        if (converter instanceof AbstractJackson2HttpMessageConverter jackson) MaskJackson2.addTo(jackson);
    }
}
