package io.elasticore.springboot.autoconfigure;

import io.elasticore.springboot3.entity.HiddenKeys;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;
import java.util.Set;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;

/**
 * Says once, when the application has started, that it has entities whose key of a hidden row nothing keeps
 * ({@link HiddenKeys}). Hibernate finds that listener by itself; an application that builds its session factory without
 * Hibernate's service loader, or that has its own copy of this library without the file that names it, does not.
 */
@AutoConfiguration
@ConditionalOnClass(
        name = {"org.hibernate.engine.spi.SessionFactoryImplementor", "org.springframework.orm.jpa.JpaVendorAdapter"})
public class ElastiCoreHiddenKeysAutoConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(HiddenKeys.class);

    @Bean
    ApplicationListener<ApplicationReadyEvent> elastiCoreHiddenKeysCheck(ConfigurableListableBeanFactory beans) {
        return event -> {
            // One that is not made yet (spring.main.lazy-initialization) is not made for this.
            for (String name : beans.getBeanNamesForType(EntityManagerFactory.class, true, false)) {
                if (beans.containsSingleton(name)) check(beans.getBean(name, EntityManagerFactory.class));
            }
        };
    }

    static void check(EntityManagerFactory factory) {
        Set<String> without;
        try {
            without = HiddenKeys.notKept(factory.unwrap(SessionFactoryImplementor.class));
        } catch (PersistenceException notHibernate) {
            return;
        }
        if (without.isEmpty()) return;
        LOG.warn(
                "{} is not registered with the session factory of {}. A row that refers to one its row filter hides is"
                        + " answered without the key, and an update that writes every column writes NULL in its place. Name the"
                        + " class in META-INF/services/org.hibernate.integrator.spi.Integrator (elasticore-env-guide.md).",
                HiddenKeys.class.getName(),
                String.join(", ", without));
    }
}
