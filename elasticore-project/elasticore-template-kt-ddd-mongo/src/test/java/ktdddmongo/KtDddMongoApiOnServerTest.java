package ktdddmongo;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The same tests on the MongoDB server ELASTICORE_IT_MONGODB_URI names
 * (mongodb://host:port, no database) - for a machine without Docker. The
 * server must be a replica set (one node started with --replSet is enough):
 * the outbox writes in MongoDB transactions. Each run keeps to a database of
 * its own.
 */
@EnabledIfEnvironmentVariable(named = "ELASTICORE_IT_MONGODB_URI", matches = ".+")
public class KtDddMongoApiOnServerTest extends KtDddMongoApi {

    @DynamicPropertySource
    static void mongo(DynamicPropertyRegistry registry) {
        String server = System.getenv("ELASTICORE_IT_MONGODB_URI");
        int query = server.indexOf('?');
        String hosts = query < 0 ? server : server.substring(0, query);
        String options = query < 0 ? "" : server.substring(query);
        String base = hosts.endsWith("/") ? hosts : hosts + "/";
        registry.add("spring.data.mongodb.uri", () -> base + database() + options);
    }
}
