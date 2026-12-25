package io.elasticore.springboot3.http;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.runtime.port.MultipartContentType;
import io.elasticore.runtime.port.SentReference;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An entity as the body of a port: its own fields go out, and its members; of a row it refers to the port sends what its
 * interface names ({@link SentReference}), in JSON, XML, a form and the parts of a multipart body.
 */
public class PortEntityBodyTest {

    @Entity(name = "SentClerk")
    @jakarta.persistence.Table(name = "sent_clerk")
    public static class Clerk {
        @Id
        private Long clerkId;

        private String name;
        private String shift = "of the entity alone";

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        private String code = "of the entity alone";

        @JsonIgnore
        private String memo = "of no JSON";

        public Clerk() {}

        Clerk(long clerkId, String name) {
            this.clerkId = clerkId;
            this.name = name;
        }

        public Long getClerkId() {
            return clerkId;
        }

        public String getName() {
            return name;
        }

        public String getShift() {
            return shift;
        }

        public String getCode() {
            return code;
        }

        public String getMemo() {
            return memo;
        }
    }

    @Entity(name = "SentLine")
    @jakarta.persistence.Table(name = "sent_line")
    public static class Line {
        @Id
        private Long lineId = 5L;

        private int amount = 3;

        @ManyToOne(fetch = FetchType.LAZY)
        private Clerk picker;

        @ManyToOne
        private Store store;

        public Long getLineId() {
            return lineId;
        }

        public int getAmount() {
            return amount;
        }

        public Clerk getPicker() {
            return picker;
        }

        public Store getStore() {
            return store;
        }
    }

    /** The class above declares a relation too, as an entity of a hierarchy has it. */
    @jakarta.persistence.MappedSuperclass
    public abstract static class Kept {
        @ManyToOne(fetch = FetchType.LAZY)
        private Clerk keeper;

        public Clerk getKeeper() {
            return keeper;
        }
    }

    @Entity(name = "SentStore")
    @jakarta.persistence.Table(name = "sent_store")
    public static class Store extends Kept {
        @Id
        private Long storeId = 9L;

        private String title = "Main";

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        private String own = "sent in a form";

        @ManyToOne(fetch = FetchType.LAZY)
        private Clerk clerk;

        @ManyToMany
        private List<Clerk> helpers;

        @OneToMany(mappedBy = "store", cascade = CascadeType.ALL)
        private List<Line> lines;

        static Store of(Clerk clerk, Clerk keeper) {
            Store store = new Store();
            ((Kept) store).keeper = keeper;
            store.clerk = clerk;
            store.helpers = Collections.singletonList(clerk);
            Line line = new Line();
            line.picker = clerk;
            line.store = store;
            store.lines = Collections.singletonList(line);
            return store;
        }

        public Long getStoreId() {
            return storeId;
        }

        public String getTitle() {
            return title;
        }

        public String getOwn() {
            return own;
        }

        public Clerk getClerk() {
            return clerk;
        }

        public List<Clerk> getHelpers() {
            return helpers;
        }

        public List<Line> getLines() {
            return lines;
        }
    }

    @ExternalService(protocol = "http", id = "shop.StorePort", url = "http://localhost:1")
    @SentReference(
            of = Store.class,
            field = "keeper",
            key = {"clerkId"},
            sends = {"clerkId", "name"})
    @SentReference(
            of = Store.class,
            field = "clerk",
            key = {"clerkId"},
            sends = {"clerkId", "name"})
    @SentReference(
            of = Store.class,
            field = "helpers",
            key = {"clerkId"},
            sends = {"clerkId", "name"})
    @SentReference(
            of = Line.class,
            field = "picker",
            key = {"clerkId"},
            sends = {"clerkId", "name"})
    @SentReference(
            of = Line.class,
            field = "store",
            key = {"storeId"},
            sends = {"storeId", "title"})
    public interface StorePort {
        @HttpEndpoint(url = "/json", method = "POST", contentType = "application/json", paramNames = "body")
        String json(Store body);

        @HttpEndpoint(url = "/several", method = "POST", contentType = "application/json", paramNames = "body")
        String several(List<Store> body);

        @HttpEndpoint(url = "/xml", method = "POST", contentType = "application/xml", paramNames = "body")
        String xml(Store body);

        @HttpEndpoint(
                url = "/form",
                method = "POST",
                contentType = "application/x-www-form-urlencoded",
                paramNames = "body")
        String form(Store body);

        @HttpEndpoint(url = "/parts", method = "POST", contentType = "multipart/form-data", paramNames = "body")
        String parts(Store body);

        @HttpEndpoint(
                url = "/typed",
                method = "POST",
                contentType = "multipart/form-data",
                paramNames = "data,text,other,file")
        String typed(
                @MultipartContentType("application/json") Store data,
                @MultipartContentType("application/xml") Store text,
                Store other,
                Resource file);
    }

    /** A port that names no relation, as one generated before had it. */
    @ExternalService(protocol = "http", id = "shop.StorePort", url = "http://localhost:1")
    public interface PlainPort {
        @HttpEndpoint(url = "/json", method = "POST", contentType = "application/json", paramNames = "body")
        String json(Line body);
    }

    private static final String KIM = "{\"clerkId\":1,\"name\":\"Kim\"}";
    private static final String LEE = "{\"clerkId\":2,\"name\":\"Lee\"}";
    private static final String LINES =
            "[{\"lineId\":5,\"amount\":3,\"picker\":" + KIM + ",\"store\":{\"storeId\":9,\"title\":\"Main\"}}]";
    private static final String STORE = "{\"storeId\":9,\"title\":\"Main\",\"keeper\":" + LEE + ",\"clerk\":" + KIM
            + ",\"helpers\":[" + KIM + "],\"lines\":" + LINES + "}";

    private static final ObjectMapper JSON = new ObjectMapper();

    private MockWebServer server;
    private StorePort port;

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        server.start();
        new ApplicationContextProvider().setApplicationContext(new StaticApplicationContext());
        port = service(StorePort.class);
    }

    @AfterEach
    void stop() throws IOException {
        server.shutdown();
    }

    private <T> T service(Class<T> type) {
        server.enqueue(
                new MockResponse().setHeader("Content-Type", "application/json").setBody("\"ok\""));
        return HttpServiceProxyFactory.createService(
                type,
                type.getAnnotation(ExternalService.class),
                new DefaultListableBeanFactory(),
                new MockEnvironment()
                        .withProperty("shop.StorePort.url", server.url("/").toString()));
    }

    private String received() throws InterruptedException {
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertThat(request).isNotNull();
        return request.getBody().readString(StandardCharsets.UTF_8);
    }

    private static JsonNode tree(String json) {
        try {
            return JSON.readTree(json);
        } catch (IOException e) {
            throw new IllegalStateException(json, e);
        }
    }

    private static Store store() {
        return Store.of(new Clerk(1, "Kim"), new Clerk(2, "Lee"));
    }

    @Test
    void theJsonHasTheKeyAndThePlainFieldsOfARow() throws Exception {
        port.json(store());
        assertThat(tree(received())).isEqualTo(tree(STORE));
    }

    @Test
    void eachEntityOfAListIsTheRequestsOwn() throws Exception {
        port.several(Collections.singletonList(store()));
        assertThat(tree(received())).isEqualTo(tree("[" + STORE + "]"));
    }

    @Test
    void theXmlHasThemToo() throws Exception {
        port.xml(store());
        String sent = received();
        assertThat(sent)
                .contains("<clerk><clerkId>1</clerkId><name>Kim</name></clerk>")
                .contains("<helpers><helpers><clerkId>1</clerkId><name>Kim</name></helpers></helpers>")
                .doesNotContain("alone");
    }

    @Test
    void aFormHasTheEntitysOwnFieldsAndTheSameOfARow() throws Exception {
        port.form(store());
        Map<String, String> fields = new TreeMap<>();
        for (String field : received().split("&")) {
            String[] of = field.split("=", 2);
            fields.put(of[0], URLDecoder.decode(of[1], StandardCharsets.UTF_8));
        }
        assertThat(fields).containsOnlyKeys("clerk", "helpers", "keeper", "lines", "own", "storeId", "title");
        assertThat(fields).containsEntry("own", "sent in a form");
        assertThat(tree(fields.get("clerk"))).isEqualTo(tree(KIM));
        assertThat(tree(fields.get("helpers"))).isEqualTo(tree(KIM));
        assertThat(tree("[" + fields.get("lines") + "]")).isEqualTo(tree(LINES));
    }

    private static final Pattern PART =
            Pattern.compile("; name=\"(\\w+)\"[^{<]*?Content-Length: \\d+\\s+(.*?)\\r\\n--", Pattern.DOTALL);

    private Map<String, String> parts() throws InterruptedException {
        Map<String, String> parts = new TreeMap<>();
        Matcher part = PART.matcher(received());
        while (part.find()) parts.put(part.group(1), part.group(2));
        return parts;
    }

    @Test
    void thePartsAreThoseOfTheForm() throws Exception {
        port.parts(store());
        Map<String, String> parts = parts();
        assertThat(parts).containsOnlyKeys("clerk", "helpers", "keeper", "lines", "own", "storeId", "title");
        assertThat(tree(parts.get("keeper"))).isEqualTo(tree(LEE));
        assertThat(tree("[" + parts.get("lines") + "]")).isEqualTo(tree(LINES));
    }

    @Test
    void aPartWithATypeOfItsOwnHasThemToo() throws Exception {
        Resource file = new ByteArrayResource("ONE".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "one.txt";
            }
        };
        port.typed(store(), store(), store(), file);
        Map<String, String> parts = parts();
        assertThat(tree(parts.get("data"))).isEqualTo(tree(STORE));
        assertThat(tree(parts.get("other"))).isEqualTo(tree(STORE));
        assertThat(parts.get("text"))
                .contains("<clerk><clerkId>1</clerkId><name>Kim</name></clerk>")
                .doesNotContain("alone");
        assertThat(parts).containsEntry("file", "ONE");
    }

    @Test
    void aPortThatNamesNoRelationSendsTheObjectAsItIs() throws Exception {
        Line line = new Line();
        line.picker = new Clerk(1, "Kim");
        service(PlainPort.class).json(line);
        assertThat(tree(received()).get("picker"))
                .isEqualTo(tree("{\"clerkId\":1,\"name\":\"Kim\",\"shift\":\"of the entity alone\"}"));
    }

    /** A row not read from the database yet is its key alone, in the session and after it: nothing is read for it. */
    @Test
    void aRowThatIsNotReadYetIsItsKey() throws Exception {
        LocalContainerEntityManagerFactoryBean bean = new LocalContainerEntityManagerFactoryBean();
        bean.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:sent" + System.nanoTime() + ";DB_CLOSE_DELAY=-1"));
        bean.setManagedTypes(PersistenceManagedTypes.of(
                Store.class.getName(), Line.class.getName(), Clerk.class.getName(), Kept.class.getName()));
        bean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        bean.setJpaPropertyMap(Collections.singletonMap("hibernate.hbm2ddl.auto", "create"));
        bean.afterPropertiesSet();
        try (EntityManagerFactory factory = bean.getObject()) {
            EntityManager writes = factory.createEntityManager();
            writes.getTransaction().begin();
            Store made = store();
            writes.persist(made.getClerk());
            writes.persist(made.getKeeper());
            writes.persist(made);
            writes.getTransaction().commit();
            writes.close();
            for (boolean open : new boolean[] {true, false}) {
                EntityManager reads = factory.createEntityManager();
                Store row = reads.find(Store.class, 9L);
                assertThat(row.getLines()).hasSize(1);
                assertThat(row.getHelpers().get(0).getName()).isEqualTo("Kim");
                assertThat(Hibernate.isInitialized(row.getKeeper())).isFalse();
                if (!open) reads.close();
                service(StorePort.class).json(row);
                // The clerk is read, as one of the helpers; the keeper is not.
                assertThat(tree(received())).isEqualTo(tree(STORE.replace(LEE, "{\"clerkId\":2}")));
                assertThat(Hibernate.isInitialized(row.getKeeper())).isFalse();
                if (open) reads.close();
            }
        }
    }
}
