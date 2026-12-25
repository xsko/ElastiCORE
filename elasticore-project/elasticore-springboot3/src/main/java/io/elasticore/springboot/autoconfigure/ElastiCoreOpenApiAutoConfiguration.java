package io.elasticore.springboot.autoconfigure;

import io.elasticore.springboot3.schema.DocumentedAsSent;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The OpenAPI document of an application with springdoc says what the JSON has: the codes of an enumeration, and of a
 * Kotlin property what the model says of it ({@link DocumentedAsSent}). Without springdoc there is nothing to say it to.
 *
 * <p>After springdoc's own configurations: it asks its converters in the reverse of the order they are declared in, and
 * this one reads what the one for Kotlin has made of a property.
 */
@AutoConfiguration(
        afterName = {
            "org.springdoc.core.configuration.SpringDocConfiguration",
            "org.springdoc.core.configuration.SpringDocKotlinConfiguration"
        })
public class ElastiCoreOpenApiAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.swagger.v3.core.converter.ModelConverter")
    static class Documents {

        @Bean
        DocumentedAsSent elastiCoreDocumentedAsSent() {
            return new DocumentedAsSent();
        }
    }
}
