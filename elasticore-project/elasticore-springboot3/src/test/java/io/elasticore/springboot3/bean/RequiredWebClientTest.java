package io.elasticore.springboot3.bean;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.web.reactive.function.client.WebClient;

/** An HTTP port in an application whose build left WebFlux out (issue 621). */
class RequiredWebClientTest {

    interface RatePort {}

    private final Set<Class<?>> ports = Collections.<Class<?>>singleton(RatePort.class);

    @Test
    @DisplayName("the application says at the start what to add, and not at the first call")
    void withoutWebFlux() {
        assertThatThrownBy(() -> PortServiceRegistrar.requireWebClient(ports, new FilteredClassLoader(WebClient.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(RatePort.class.getName())
                .hasMessageContaining("spring-boot-starter-webflux")
                .hasMessageContaining("jackson-dataformat-xml");
    }

    @Test
    @DisplayName("with WebFlux, or without an HTTP port, nothing is said")
    void otherwise() {
        assertThatCode(() ->
                        PortServiceRegistrar.requireWebClient(ports, getClass().getClassLoader()))
                .doesNotThrowAnyException();
        assertThatCode(() -> PortServiceRegistrar.requireWebClient(
                        Collections.<Class<?>>emptySet(), new FilteredClassLoader(WebClient.class)))
                .doesNotThrowAnyException();
    }
}
