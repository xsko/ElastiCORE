package io.elasticore.springboot3.bean.portscan;

import io.elasticore.runtime.port.ExternalService;
import io.elasticore.springboot3.bean.PortServiceRegistrar;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.reactive.function.client.WebClient;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where the port registrar looks: the package of the class that imports it
 * (the @EnableElastiCore class, which a @SpringBootTest starts too) - so a
 * test context gets its ports without a hand-written @Bean - once per
 * interface, and never in place of a bean the application declared itself.
 */
public class PortServiceRegistrarTest {

    @ExternalService(protocol = "http", id = "test.CourierPort", url = "http://localhost:1")
    public interface CourierPort {
        String ship(String parcel);
    }

    /** What @EnableElastiCore does for the registrar, in this package. */
    @Configuration
    @Import(PortServiceRegistrar.class)
    public static class App {
    }

    /** A second configuration class importing it too, as two @EnableElastiCore classes would. */
    @Configuration
    @Import(PortServiceRegistrar.class)
    public static class SecondApp {
    }

    /** The bean a test used to declare because the registrar found nothing in a test context. */
    @Configuration
    @Import(PortServiceRegistrar.class)
    public static class AppWithItsOwnBean {
        static final CourierPort HAND = parcel -> "hand:" + parcel;

        @Bean
        CourierPort courierPort() {
            return HAND;
        }
    }

    /** The port proxy wrapped in a bean of the application's own (retries, metrics), marked @Primary. */
    @Configuration
    @Import(PortServiceRegistrar.class)
    public static class AppThatWrapsThePort {
        static final class Retrying implements CourierPort {
            final CourierPort raw;

            Retrying(CourierPort raw) {
                this.raw = raw;
            }

            @Override
            public String ship(String parcel) {
                return raw.ship(parcel);
            }
        }

        @Bean
        @org.springframework.context.annotation.Primary
        CourierPort retrying(@org.springframework.beans.factory.annotation.Qualifier("CourierPort") CourierPort raw) {
            return new Retrying(raw);
        }
    }

    /** Injected by type: the application's @Primary wrapper; by its name: the proxy. */
    @Configuration
    public static class Client {
        @org.springframework.beans.factory.annotation.Autowired
        CourierPort byType;
    }

    private static AnnotationConfigApplicationContext start(Class<?>... classes) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        // As Spring Boot runs: a second definition under a taken name fails the start.
        context.setAllowBeanDefinitionOverriding(false);
        context.register(classes);
        context.refresh();
        return context;
    }

    @Test
    public void theImportingClassesPackageIsScanned() {
        try (AnnotationConfigApplicationContext context = start(App.class)) {
            CourierPort port = context.getBean(CourierPort.class);
            assertTrue(Proxy.isProxyClass(port.getClass()), "the port runtime's proxy");
        }
    }

    @Test
    public void anInterfaceFoundTwiceIsRegisteredOnce() {
        try (AnnotationConfigApplicationContext context = start(App.class, SecondApp.class)) {
            assertEquals(1, context.getBeanNamesForType(CourierPort.class).length);
        }
    }

    @Test
    public void aBeanTheApplicationDeclaredIsTheOneUsed() {
        try (AnnotationConfigApplicationContext context = start(AppWithItsOwnBean.class)) {
            assertEquals(1, context.getBeanNamesForType(CourierPort.class).length);
            assertSame(AppWithItsOwnBean.HAND, context.getBean(CourierPort.class));
        }
    }

    /** The build left WebFlux out: the start says what to add, unless the application answers the port itself. */
    @Test
    public void withoutWebFluxTheStartSaysWhatToAdd() {
        Thread thread = Thread.currentThread();
        ClassLoader before = thread.getContextClassLoader();
        thread.setContextClassLoader(new FilteredClassLoader(WebClient.class));
        try {
            BeansException refused = assertThrows(BeansException.class, () -> start(App.class));
            String said = String.valueOf(refused.getMostSpecificCause().getMessage());
            assertTrue(said.contains(CourierPort.class.getName()), said);
            assertTrue(said.contains("spring-boot-starter-webflux"), said);
            assertTrue(said.contains("jackson-dataformat-xml"), said);
            try (AnnotationConfigApplicationContext context = start(AppWithItsOwnBean.class)) {
                assertSame(AppWithItsOwnBean.HAND, context.getBean(CourierPort.class));
            }
        } finally {
            thread.setContextClassLoader(before);
        }
    }

    /**
     * AppThatWrapsThePort.Retrying, a class implementing the port, sits in
     * the scanned package: Reflections answers it with the interface, and it
     * used to be registered as a proxy, which failed the start.
     */
    @Test
    public void aClassImplementingAPortIsNotMadeAProxy() {
        try (AnnotationConfigApplicationContext context = start(App.class)) {
            assertEquals(1, context.getBeanNamesForType(CourierPort.class).length);
            assertTrue(!context.containsBeanDefinition("Retrying"), "no proxy for the implementing class");
        }
    }

    /** A @Primary bean that wraps the proxy: the proxy stays, so the wrapper gets it. */
    @Test
    public void aPrimaryBeanThatWrapsTheProxyKeepsIt() {
        try (AnnotationConfigApplicationContext context = start(AppThatWrapsThePort.class, Client.class)) {
            assertEquals(2, context.getBeanNamesForType(CourierPort.class).length);
            CourierPort primary = context.getBean(CourierPort.class);
            assertTrue(primary instanceof AppThatWrapsThePort.Retrying, primary.getClass().getName());
            assertSame(primary, context.getBean(Client.class).byType);
            Object proxy = context.getBean("CourierPort");
            assertTrue(Proxy.isProxyClass(proxy.getClass()), "the port runtime's proxy, by its name");
            assertSame(proxy, ((AppThatWrapsThePort.Retrying) primary).raw);
        }
    }
}
