package io.elasticore.springboot3.entity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

/** An H2 database of a package's entities, and the statements Hibernate sent to it. */
final class EntityDatabase implements AutoCloseable {

    /** What was sent since the last clear. */
    final List<String> statements = Collections.synchronizedList(new ArrayList<>());

    private final SingleConnectionDataSource dataSource;
    private final LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
    private final EntityManagerFactory emf;

    EntityDatabase(String name, String entities) {
        // One connection, kept open: see JoinSpecGroupByTest.
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1", "sa", "", true);
        factory.setDataSource(dataSource);
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan(entities);
        StatementInspector inspector = sql -> {
            statements.add(sql);
            return sql;
        };
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "create-drop", "hibernate.session_factory.statement_inspector", inspector));
        factory.afterPropertiesSet();
        emf = factory.getObject();
    }

    <R> R read(Function<EntityManager, R> work) {
        EntityManager em = emf.createEntityManager();
        try {
            return work.apply(em);
        } finally {
            em.close();
        }
    }

    /** The work in a transaction, rolled back when it fails. */
    <R> R write(Function<EntityManager, R> work) {
        EntityManager em = emf.createEntityManager();
        em.getTransaction().begin();
        try {
            R answer = work.apply(em);
            em.getTransaction().commit();
            return answer;
        } finally {
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            em.close();
        }
    }

    /** Stores the entities. */
    void persist(Object... entities) {
        write(em -> {
            for (Object entity : entities) em.persist(entity);
            return null;
        });
    }

    @Override
    public void close() {
        factory.destroy();
        dataSource.destroy();
    }
}
