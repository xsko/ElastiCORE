package io.elasticore.springboot.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PersistenceException;
import java.util.Collection;
import java.util.List;
import org.hibernate.boot.registry.BootstrapServiceRegistryBuilder;
import org.hibernate.boot.registry.classloading.internal.ClassLoaderServiceImpl;
import org.hibernate.cfg.Configuration;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.integrator.spi.Integrator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationListener;

@ExtendWith(OutputCaptureExtension.class)
@DisplayName("An application says at its start that nothing keeps the keys of its hidden rows, and only then")
class ElastiCoreHiddenKeysAutoConfigurationTest {

    @Entity(name = "Card")
    static class Card {
        @Id
        Long cardId;
    }

    @Entity(name = "Ticket")
    static class Ticket {
        @Id
        Long ticketId;

        @ManyToOne
        Card card;

        @Column(name = "card_cardId", insertable = false, updatable = false)
        private Long card$cardId;
    }

    @Entity(name = "Coupon")
    static class Coupon {
        @Id
        Long couponId;

        @ManyToOne
        Card card;

        @Column(name = "card_cardId", insertable = false, updatable = false)
        private Long card$cardId;
    }

    private static EntityManagerFactory factory(String db, boolean listening, Class<?> holder) {
        BootstrapServiceRegistryBuilder built = new BootstrapServiceRegistryBuilder();
        if (!listening) {
            built.applyClassLoaderService(new ClassLoaderServiceImpl() {
                @Override
                public <S> Collection<S> loadJavaServices(Class<S> contract) {
                    return contract == Integrator.class ? List.of() : super.loadJavaServices(contract);
                }
            });
        }
        return new Configuration(built.build())
                .addAnnotatedClass(Card.class)
                .addAnnotatedClass(holder)
                .setProperty("hibernate.connection.url", "jdbc:h2:mem:" + db)
                .setProperty("hibernate.connection.username", "sa")
                .buildSessionFactory();
    }

    private static void started(EntityManagerFactory factory) {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ElastiCoreHiddenKeysAutoConfiguration.class))
                .withBean(EntityManagerFactory.class, () -> factory)
                .withBean(
                        "late",
                        EntityManagerFactory.class,
                        () -> fail("made for the check"),
                        made -> made.setLazyInit(true))
                .run(context -> {
                    @SuppressWarnings("unchecked")
                    ApplicationListener<ApplicationReadyEvent> check =
                            context.getBean("elastiCoreHiddenKeysCheck", ApplicationListener.class);
                    check.onApplicationEvent(Mockito.mock(ApplicationReadyEvent.class));
                });
    }

    @Test
    @DisplayName("without the listener it names the entities and the file that names the listener")
    void said(CapturedOutput output) {
        try (EntityManagerFactory factory = factory("hiddenkeyssaid", false, Ticket.class)) {
            started(factory);
            assertThat(output)
                    .contains(
                            "io.elasticore.springboot3.entity.HiddenKeys is not registered with the session factory of Ticket.")
                    .contains("META-INF/services/org.hibernate.integrator.spi.Integrator");
        }
    }

    @Test
    @DisplayName("with it, over another provider, or without Hibernate, nothing is said")
    void nothingSaid(CapturedOutput output) {
        try (EntityManagerFactory factory = factory("hiddenkeyskept", true, Coupon.class)) {
            started(factory);
        }
        EntityManagerFactory another = Mockito.mock(EntityManagerFactory.class);
        Mockito.when(another.unwrap(SessionFactoryImplementor.class))
                .thenThrow(new PersistenceException("another provider"));
        started(another);
        assertThat(output).doesNotContain("is not registered");
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ElastiCoreHiddenKeysAutoConfiguration.class))
                .withClassLoader(new FilteredClassLoader("org.hibernate"))
                .run(context -> assertThat(context).doesNotHaveBean("elastiCoreHiddenKeysCheck"));
    }
}
