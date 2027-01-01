package io.elasticore.springboot3.bean;


import io.elasticore.springboot3.dbms.meta.SqlQueryInfo;
import jakarta.persistence.*;
import org.hibernate.Session;
import org.hibernate.query.SelectionQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.*;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.function.IntSupplier;

/**
 * Transaction Gateway Service for executing dynamic queries with multiple data sources.
 *
 * Runs a DBMS port's SQL through JPA's EntityManager - in the transaction the
 * EntityManager is in - and reads a JPQL query as JPA does. What is done with
 * the SQL before and the rows after is {@link SqlPortGateway}'s.
 */
@Service
public class DbTransactionGateway extends SqlPortGateway {

    private final EntityManagerFactory defaultEntityManagerFactory;
    private final Map<String, EntityManagerFactory> entityManagerFactories;

    /**
     * Constructs a new DbTransactionGateway with the default EntityManagerFactory.
     * 
     * @param defaultEntityManagerFactory the default EntityManagerFactory to use for database operations
     * @throws IOException if an error occurs during initialization
     */
    @Autowired
    public DbTransactionGateway(EntityManagerFactory defaultEntityManagerFactory) throws IOException {
        this.defaultEntityManagerFactory = defaultEntityManagerFactory;
        this.entityManagerFactories = new HashMap<>();
        this.entityManagerFactories.put("primary", defaultEntityManagerFactory);
    }



    /**
     * Sets multiple EntityManagerFactories for multi-datasource support.
     * This method is called by Spring to inject additional EntityManagerFactories
     * when multiple datasources are configured.
     * 
     * @param entityManagerFactories a map of datasource names to their corresponding EntityManagerFactories
     * @throws IOException if an error occurs during configuration
     */
    @Autowired(required = false)
    public void setEntityManagerFactories(Map<String, EntityManagerFactory> entityManagerFactories) throws IOException {
        if (entityManagerFactories != null && !entityManagerFactories.isEmpty()) {
            for (Map.Entry<String, EntityManagerFactory> entry : entityManagerFactories.entrySet()) {
                String key = entry.getKey();
                EntityManagerFactory value = entry.getValue();

                this.entityManagerFactories.put(key, value);

                if (key.endsWith("EntityManagerFactory")) {
                    String simplifiedKey = key.substring(0, key.length() - "EntityManagerFactory".length());
                    if (!simplifiedKey.isEmpty()) {
                        this.entityManagerFactories.put(simplifiedKey, value);
                    }
                }
            }
        }
    }

    @Override
    protected List<Map<String, Object>> rows(SqlQueryInfo entry, String sql, Object input, String dataSource,
                                             int first, int max) {
        EntityManager entityManager = getEntityManager(dataSource);
        Query query = entry.getNativeQuery()
                ? entityManager.createNativeQuery(sql, Tuple.class)
                : entityManager.createQuery(sql, Tuple.class);
        bindQueryParameters(query, sql, input, entry.getNativeQuery());
        if (first > 0) query.setFirstResult(first);
        if (max >= 0) query.setMaxResults(max);
        @SuppressWarnings("unchecked")
        List<Tuple> resultList = query.getResultList();
        List<Map<String, Object>> rows = new ArrayList<>(resultList.size());
        for (Tuple tuple : resultList) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (TupleElement<?> e : tuple.getElements()) row.put(e.getAlias(), moment(tuple.get(e), entityManager));
            rows.add(row);
        }
        return rows;
    }

    /**
     * A moment of Oracle's (TIMESTAMP WITH TIME ZONE, WITH LOCAL TIME ZONE) as a Timestamp: Hibernate hands it on as the
     * driver's class, which the library does not compile against and only the driver's own connection reads. Any other
     * value as it is.
     */
    static Object moment(Object value, EntityManager entityManager) {
        String name = value == null ? "" : value.getClass().getName();
        if (!name.equals("oracle.sql.TIMESTAMPTZ") && !name.equals("oracle.sql.TIMESTAMPLTZ")) return value;
        Class<?> type = value.getClass();
        return entityManager.unwrap(Session.class).doReturningWork(connection -> {
            try {
                Class<?> own = Class.forName("oracle.jdbc.OracleConnection", false, type.getClassLoader());
                return type.getMethod("timestampValue", Connection.class).invoke(value, connection.unwrap(own));
            } catch (ReflectiveOperationException e) {
                throw new SQLException("Reading a " + name + " failed", e);
            }
        });
    }

    @Override
    protected long count(String sql, Object input, String dataSource) {
        Query countQuery = getEntityManager(dataSource).createNativeQuery(sql);
        bindQueryParameters(countQuery, sql, input, true);
        return ((Number) countQuery.getSingleResult()).longValue();
    }

    /** JPQL has no derived table: Hibernate counts the query's rows itself. */
    @Override
    protected long count(SqlQueryInfo entry, String sql, Object input, String dataSource) {
        if (entry.getNativeQuery()) return super.count(entry, sql, input, dataSource);
        Query query = getEntityManager(dataSource).createQuery(sql, Tuple.class);
        bindQueryParameters(query, sql, input, false);
        return query.unwrap(SelectionQuery.class).getResultCount();
    }

    @Override
    protected int update(String sql, Object input, String dataSource) {
        return update(sql, true, input, dataSource);
    }

    @Override
    protected int update(SqlQueryInfo entry, String sql, Object input, String dataSource) {
        return update(sql, entry.getNativeQuery(), input, dataSource);
    }

    private int update(String sql, boolean nativeQuery, Object input, String dataSource) {
        EntityManager entityManager = getEntityManager(dataSource);
        Query query = nativeQuery ? entityManager.createNativeQuery(sql) : entityManager.createQuery(sql);
        bindQueryParameters(query, sql, input, nativeQuery);
        return query.executeUpdate();
    }

    /**
     * For static SQL (no inline substitution or conditional blocks), the Query object
     * is created once and only the parameters are rebound for each element. For dynamic
     * SQL, the query is processed and created per element because the resulting SQL
     * may differ depending on the element values.
     */
    @Override
    protected int updateEach(SqlQueryInfo entry, List<?> inputList, String dataSource) {
        String rawSql = entry.getSql();
        if (!entry.getNativeQuery() || rawSql.indexOf("${") >= 0 || rawSql.indexOf("/* if") >= 0) {
            return super.updateEach(entry, inputList, dataSource);
        }
        int total = 0;
        Query query = getEntityManager(dataSource).createNativeQuery(rawSql);
        for (Object item : inputList) {
            if (item == null) continue;
            bindQueryParameters(query, rawSql, item, true);
            total += query.executeUpdate();
        }
        return total;
    }

    /** An EntityManager of another factory is in no transaction the application's own one opened. */
    @Override
    protected int inTransaction(String dataSource, IntSupplier writes) {
        EntityManager entityManager = getEntityManager(dataSource);
        if (entityManager != null && entityManager.isJoinedToTransaction()) return writes.getAsInt();
        Integer changed = new TransactionTemplate(new JpaTransactionManager(factory(dataSource)))
                .execute(status -> writes.getAsInt());
        return changed == null ? 0 : changed;
    }

    private EntityManagerFactory factory(String dataSource) {
        if (dataSource == null || dataSource.isEmpty()) return defaultEntityManagerFactory;
        EntityManagerFactory named = entityManagerFactories.get(dataSource);
        return named != null ? named : unknown(dataSource, entityManagerFactories, defaultEntityManagerFactory);
    }

    private EntityManager getEntityManager(String dataSource) {
        return EntityManagerFactoryUtils.getTransactionalEntityManager(factory(dataSource));
    }

    /**
     * Binds parameters to a JPA Query based on named parameters found in the SQL.
     * Parameters are extracted from the input object using reflection or Map access.
     *
     * @param query the JPA Query object to bind parameters to
     * @param sql the SQL string containing named parameters
     * @param input the input object containing parameter values
     * @param sqlOfTheDatabase whether the statement is SQL, which knows an enum by its code, and not JPQL
     */
    private void bindQueryParameters(Query query, String sql, Object input, boolean sqlOfTheDatabase) {
        for (Map.Entry<String, Object> p : parameters(sql, input).entrySet()) {
            query.setParameter(p.getKey(), sqlOfTheDatabase ? bound(p.getValue()) : p.getValue());
        }
    }
}
