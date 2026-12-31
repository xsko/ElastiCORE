package behavior;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.MongoDBContainer;

/** The server ELASTICORE_IT_MONGODB_URI names, in a database of this run's own; without it, one that Testcontainers starts. */
class MongoServer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static MongoDBContainer container;

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String uri = uri("behavior_" + Long.toString(System.nanoTime(), 36));
        // Spring Boot 3's name of it, and Spring Boot 4's.
        TestPropertyValues.of("spring.data.mongodb.uri=" + uri, "spring.mongodb.uri=" + uri)
                .applyTo(context);
    }

    private static synchronized String uri(String database) {
        String server = System.getenv("ELASTICORE_IT_MONGODB_URI");
        if (server == null || server.isBlank()) {
            if (container == null) {
                container = new MongoDBContainer("mongo:7.0");
                container.start();
            }
            return container.getReplicaSetUrl(database);
        }
        int query = server.indexOf('?');
        String options = query < 0 ? "" : server.substring(query);
        String host = query < 0 ? server : server.substring(0, query);
        int path = host.indexOf('/', host.indexOf("://") + 3);
        return (path < 0 ? host : host.substring(0, path)) + "/" + database + options;
    }
}
