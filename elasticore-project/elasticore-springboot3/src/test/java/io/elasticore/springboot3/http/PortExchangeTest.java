package io.elasticore.springboot3.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpAuthProvider;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.runtime.port.HttpTransformer;
import io.elasticore.runtime.port.HttpTransformerFactory;
import io.elasticore.runtime.port.MultipartContentType;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.env.MockEnvironment;

/** What a port of the runtime's proxy sends and reads, over a real connection. */
@DisplayName("An HTTP port's call")
class PortExchangeTest {

    public enum Grade {
        @JsonProperty("gold")
        GOLD,
        SILVER
    }

    public static class Visit {
        public LocalDate day;
        public LocalDateTime at;
        public LocalTime from;
        public Instant sent;
        public Duration took;

        @JsonFormat(pattern = "yyyyMMdd")
        public LocalDate short8;

        public int count;
    }

    /** What holds no date: read and written the same before the dates were. */
    public static class Note {
        public int count;
    }

    private static final String VISIT = "{\"day\":\"2026-10-03\",\"at\":\"2026-10-03T09:30:00\",\"from\":\"09:30:00\","
            + "\"sent\":\"2026-10-03T00:30:00Z\",\"took\":\"PT1H30M\",\"short8\":\"20261003\",\"count\":1}";

    private static Visit visit() {
        Visit visit = new Visit();
        visit.day = LocalDate.of(2026, 10, 3);
        visit.at = LocalDateTime.of(2026, 10, 3, 9, 30);
        visit.from = LocalTime.of(9, 30);
        visit.sent = Instant.parse("2026-10-03T00:30:00Z");
        visit.took = Duration.ofMinutes(90);
        visit.short8 = visit.day;
        visit.count = 1;
        return visit;
    }

    @ExternalService(protocol = "http", id = "shop.VisitPort", url = "http://localhost:1")
    public interface VisitPort {
        @HttpEndpoint(method = "POST", url = "/visits", paramNames = "body")
        Visit send(Visit body);

        @HttpEndpoint(method = "POST", url = "/notes", paramNames = "body")
        Note note(Note body);

        @HttpEndpoint(method = "POST", url = "/visits", paramNames = "body")
        Note sendAll(List<Note> body);

        @HttpEndpoint(method = "POST", url = "/visits", paramNames = "body")
        Note sendMap(Map<String, String> body);

        @HttpEndpoint(
                method = "POST",
                url = "/visits",
                paramNames = "body",
                contentType = "application/x-www-form-urlencoded")
        Note sendForm(Map<String, String> body);

        @HttpEndpoint(
                method = "POST",
                url = "/visits?k=secret-in-query",
                paramNames = "data,file",
                contentType = "multipart/form-data")
        Note upload(@MultipartContentType("application/json") Visit data, ByteArrayResource file);

        @HttpEndpoint(method = "GET", url = "/days/{day}/{grade}/{id}", paramNames = "day,grade,id")
        Visit find(LocalDate day, Grade grade, UUID id);

        @HttpEndpoint(method = "GET", url = "/days", paramNames = "day,grade,at")
        Visit search(LocalDate day, Grade grade, LocalDateTime at);

        @HttpEndpoint(method = "POST", url = "/days/{day}", paramNames = "day,body,grade")
        Visit sendOn(LocalDate day, Visit body, Grade grade);

        @HttpEndpoint(method = "POST", url = "/grades", paramNames = "grade")
        Note sendGrade(Grade grade);

        @HttpEndpoint(method = "POST", url = "/grades", paramNames = "grade,memo")
        Note sendNoted(Grade grade, String memo);

        @HttpEndpoint(method = "POST", url = "/grades", paramNames = "grade,day")
        Visit sendTwo(Grade grade, LocalDate day);

        @HttpEndpoint(method = "GET", url = "/names", paramNames = "token")
        List<String> names(String token);
    }

    private MockWebServer server;
    private MockResponse answer;
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final MockEnvironment environment = new MockEnvironment();

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        answer = json(VISIT);
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                return answer.clone();
            }
        });
        new ApplicationContextProvider().setApplicationContext(new StaticApplicationContext());
    }

    @AfterEach
    void stop() throws IOException {
        server.shutdown();
    }

    private static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    private VisitPort port() {
        environment.setProperty("shop.VisitPort.url", server.url("/").toString());
        return HttpServiceProxyFactory.createService(
                VisitPort.class, VisitPort.class.getAnnotation(ExternalService.class), beans, environment);
    }

    private RecordedRequest sent() throws InterruptedException {
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertThat(request).as("a request").isNotNull();
        return request;
    }

    private String body() throws InterruptedException {
        return sent().getBody().readUtf8();
    }

    private static final String[] MEMBERS = {
        "\"day\":\"2026-10-03\"",
        "\"at\":\"2026-10-03T09:30:00\"",
        "\"from\":\"09:30:00\"",
        "\"sent\":\"2026-10-03T00:30:00Z\"",
        "\"took\":\"PT1H30M\"",
        "\"short8\":\"20261003\""
    };

    @Test
    @DisplayName("sends the dates and times of a DTO as JSON text, and reads them")
    void datesInJson() throws Exception {
        Visit read = port().send(visit());
        assertThat(body()).contains(MEMBERS);
        assertThat(read).usingRecursiveComparison().isEqualTo(visit());
    }

    @Test
    @DisplayName("sends them so in a JSON part of a multipart body too")
    void datesInAPart() throws Exception {
        port().upload(visit(), new ByteArrayResource("bytes".getBytes()));
        assertThat(body()).contains(MEMBERS).contains("bytes");
    }

    @Test
    @DisplayName("puts a date, an enum and a UUID into the path, as the JSON writes them")
    void valuesInThePath() throws Exception {
        UUID id = UUID.fromString("9f1c1f0e-3f0b-4b9e-8a43-0c7a5b3f7d11");
        port().find(LocalDate.of(2026, 10, 3), Grade.GOLD, id);
        assertThat(sent().getPath()).isEqualTo("/days/2026-10-03/gold/" + id);
        port().sendOn(LocalDate.of(2026, 10, 3), visit(), Grade.SILVER);
        RecordedRequest request = sent();
        assertThat(request.getPath()).isEqualTo("/days/2026-10-03?grade=SILVER");
        assertThat(request.getBody().readUtf8()).contains(MEMBERS);
        assertThatThrownBy(() -> port().find(null, Grade.GOLD, id))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'day'");
    }

    @Test
    @DisplayName("puts them into the query where the URL does not name them")
    void valuesInTheQuery() throws Exception {
        port().search(LocalDate.of(2026, 10, 3), Grade.GOLD, LocalDateTime.of(2026, 10, 3, 9, 30));
        RecordedRequest request = sent();
        assertThat(request.getRequestUrl().queryParameter("day")).isEqualTo("2026-10-03");
        assertThat(request.getRequestUrl().queryParameter("grade")).isEqualTo("gold");
        assertThat(request.getRequestUrl().queryParameter("at")).isEqualTo("2026-10-03T09:30:00");
        port().search(null, null, null);
        assertThat(sent().getPath()).isEqualTo("/days");
        port().sendTwo(Grade.GOLD, LocalDate.of(2026, 10, 3));
        assertThat(sent().getPath()).isEqualTo("/grades?grade=gold&day=2026-10-03");
        // Where a value goes is the method's, not what a call leaves out.
        port().sendTwo(Grade.GOLD, null);
        request = sent();
        assertThat(request.getPath()).isEqualTo("/grades?grade=gold");
        assertThat(request.getBody().readUtf8()).isEmpty();
        port().sendOn(LocalDate.of(2026, 10, 3), null, Grade.GOLD);
        request = sent();
        assertThat(request.getPath()).isEqualTo("/days/2026-10-03?grade=gold");
        assertThat(request.getBody().readUtf8()).isEmpty();
    }

    @Test
    @DisplayName("sends the one value a POST has as its body, as it always did")
    void oneValueIsTheBody() throws Exception {
        port().sendGrade(Grade.GOLD);
        RecordedRequest request = sent();
        assertThat(request.getPath()).isEqualTo("/grades");
        assertThat(request.getBody().readUtf8()).isEqualTo("\"gold\"");
        port().sendNoted(Grade.GOLD, "x");
        request = sent();
        assertThat(request.getPath()).isEqualTo("/grades?memo=x");
        assertThat(request.getBody().readUtf8()).isEqualTo("\"gold\"");
        port().sendNoted(Grade.GOLD, null);
        request = sent();
        assertThat(request.getPath()).isEqualTo("/grades");
        assertThat(request.getBody().readUtf8()).isEqualTo("\"gold\"");
        port().sendGrade(null);
        request = sent();
        assertThat(request.getPath()).isEqualTo("/grades");
        assertThat(request.getBody().readUtf8()).isEmpty();
    }

    @Test
    @DisplayName("sends an empty list and an empty map, and nothing for null or an empty form")
    void emptyBodies() throws Exception {
        port().sendAll(List.of());
        assertThat(body()).isEqualTo("[]");
        port().sendMap(Map.of());
        assertThat(body()).isEqualTo("{}");
        port().sendAll(null);
        assertThat(body()).isEmpty();
        port().sendForm(Map.of());
        assertThat(body()).isEmpty();
    }

    @Test
    @DisplayName("reads a reply that says null for a number, and an XML one that holds more than the DTO")
    void repliesOfOthers() throws Exception {
        answer = json("{\"count\":null,\"other\":1}");
        assertThat(port().note(new Note()).count).isZero();
        answer = new MockResponse()
                .setHeader("Content-Type", "application/xml")
                .setBody("<Visit><count>2</count><other>1</other><day>2026-10-03</day></Visit>");
        assertThat(port().note(new Note()).count).isEqualTo(2);
        assertThat(port().send(visit()).day).isEqualTo(LocalDate.of(2026, 10, 3));
    }

    private static String names(int kilobytes) {
        String name = "\"" + "n".repeat(1021) + "\"";
        return "[" + String.join(",", java.util.Collections.nCopies(kilobytes, name)) + "]";
    }

    @Test
    @DisplayName("reads an answer of more than 256 KB, up to what the settings say")
    void aLargeAnswer() {
        answer = json(names(1024));
        assertThat(port().names("t")).hasSize(1024);

        environment.setProperty("elasticore.http.max-in-memory-size", "100KB");
        assertThatThrownBy(() -> port().names("t"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("shop.VisitPort.names")
                .hasMessageContaining("elasticore.http.max-in-memory-size");
        environment.setProperty("shop.VisitPort.max-in-memory-size", "2MB");
        assertThat(port().names("t")).hasSize(1024);
        // What is no size is passed over, as a timeout is that is no number.
        environment.setProperty("shop.VisitPort.max-in-memory-size", "much");
        assertThatThrownBy(() -> port().names("t")).isInstanceOf(IllegalStateException.class);
        environment.setProperty("shop.VisitPort.max-in-memory-size", "-1");
        assertThat(port().names("t")).hasSize(1024);
    }

    /** Answers its own name for the reply. */
    private static final class Named implements HttpTransformerFactory {
        private final List<String> asked = new ArrayList<>();

        @Override
        public HttpTransformer getHttpTransformer(
                Object proxy, Method method, Object[] args, HttpAuthProvider authProvider) {
            asked.add(method.getName());
            return new HttpTransformer() {
                @Override
                public Object process(Object body, List<Map<String, String>> headers) {
                    headers.get(0).put("X-Signed", "yes");
                    return body;
                }

                @Override
                public Type getReturnType() {
                    return method.getGenericReturnType();
                }

                @Override
                public Object transformResponse(Object body, List<Map<String, String>> headers) {
                    return body;
                }
            };
        }
    }

    @Test
    @DisplayName("asks a transformer factory under either bean name, the runtime's own first")
    void theTransformersBeanName() throws Exception {
        Named documented = new Named();
        beans.registerSingleton("shop.VisitPort.httpTransformFactory", documented);
        port().note(new Note());
        assertThat(sent().getHeader("X-Signed")).isEqualTo("yes");
        assertThat(documented.asked).containsExactly("note");

        Named own = new Named();
        beans.registerSingleton("shop.VisitPort.httpTransformerFactory", own);
        port().note(new Note());
        assertThat(own.asked).containsExactly("note");
        assertThat(documented.asked).hasSize(1);
    }

    @Test
    @DisplayName("reads its settings in kebab case too")
    void kebabCase() throws Exception {
        environment.setProperty("shop.VisitPort.auth-key", "Basic abc");
        port().note(new Note());
        assertThat(sent().getHeader("Authorization")).isEqualTo("Basic abc");
        environment.setProperty("shop.VisitPort.api-key", "k1");
        port().note(new Note());
        assertThat(sent().getHeader("Authorization")).isEqualTo("Bearer k1");
        // As it was always written, it wins.
        environment.setProperty("shop.VisitPort.apiKey", "k2");
        port().note(new Note());
        assertThat(sent().getHeader("Authorization")).isEqualTo("Bearer k2");

        answer = json(VISIT).setHeadersDelay(3, TimeUnit.SECONDS);
        environment.setProperty("elasticore.http.response-timeout", "200");
        long began = System.nanoTime();
        assertThatThrownBy(() -> port().note(new Note())).isInstanceOf(RuntimeException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofMillis(2500));
        environment.setProperty("shop.VisitPort.response-timeout", "20000");
        assertThat(port().note(new Note()).count).isEqualTo(1);
    }

    @Test
    @DisplayName("uses its connection again with ignoreSSL")
    void oneConnection() throws Exception {
        HeldCertificate selfSigned = new HeldCertificate.Builder()
                .addSubjectAlternativeName("localhost")
                .build();
        server.useHttps(
                new HandshakeCertificates.Builder()
                        .heldCertificate(selfSigned)
                        .build()
                        .sslSocketFactory(),
                false);
        environment.setProperty("shop.VisitPort.ignoreSSL", "true");
        VisitPort port = port();
        // An answer is there a moment before its connection is back in the pool: a call in between opens another.
        // With a TLS context for each call none is ever used again, however often it is called.
        int onOneConnection = 0;
        for (int call = 0; call < 20 && onOneConnection == 0; call++) {
            if (call > 0) Thread.sleep(50);
            port.note(new Note());
            onOneConnection = sent().getSequenceNumber();
        }
        assertThat(onOneConnection).as("calls before it on the same connection").isPositive();
    }

    @Test
    @DisplayName("shows no query and no credential in its DEBUG lines")
    void theDebugLines() {
        Logger logger = (Logger) LoggerFactory.getLogger("io.elasticore.springboot3.http");
        Level before = logger.getLevel();
        ListAppender<ILoggingEvent> lines = new ListAppender<>();
        lines.start();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(lines);
        try {
            answer = json("[]")
                    .setHeader("Set-Cookie", "JSESSIONID=secret-in-cookie")
                    .setHeader("X-Page", "3 of 4");
            port().names("secret-in-query");
            answer = json(VISIT).setHeader("Set-Cookie", "JSESSIONID=secret-in-cookie");
            port().note(new Note());
            port().upload(visit(), new ByteArrayResource("bytes".getBytes()));
            HttpApiClient.exchange(
                            org.springframework.http.HttpMethod.GET,
                            server.url("/").toString(),
                            "/names?token=secret-in-query",
                            null,
                            new org.springframework.core.ParameterizedTypeReference<Note>() {})
                    .block();
        } finally {
            logger.detachAppender(lines);
            logger.setLevel(before);
        }
        String shown =
                lines.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.joining("\n"));
        assertThat(shown).contains("/names?****").contains("3 of 4").contains("Set-Cookie");
        assertThat(shown).doesNotContain("secret-in-query").doesNotContain("secret-in-cookie");
    }
}
