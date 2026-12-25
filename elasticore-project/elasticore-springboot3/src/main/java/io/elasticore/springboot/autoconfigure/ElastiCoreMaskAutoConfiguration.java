package io.elasticore.springboot.autoconfigure;

import io.elasticore.springboot3.mask.ConverterModules;
import io.elasticore.springboot3.mask.MaskJackson;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * The Jackson module that writes a {@code @Mask} response field masked (Jackson 2 on Spring Boot 3, Jackson 3 on
 * Spring Boot 4: each runtime brings its own MaskJackson), for the application's mapper and for every Jackson converter
 * of Spring MVC, whatever format it writes and whoever configured it. It acts only on fields that carry {@code @Mask}:
 * an application without one writes the same answers as before.
 */
@AutoConfiguration
@Import(MaskJackson.class)
public class ElastiCoreMaskAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter")
    static class Converters {

        @Bean
        static ConverterModules elastiCoreConverterModules() {
            return new ConverterModules();
        }
    }
}
