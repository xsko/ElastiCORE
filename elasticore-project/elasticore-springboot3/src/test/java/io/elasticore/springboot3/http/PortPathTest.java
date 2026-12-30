package io.elasticore.springboot3.http;

import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.runtime.port.MultipartContentType;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.annotation.DeleteExchange;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.annotation.PutExchange;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The value of a {name} in a port's path is one segment of it, whatever the value holds: the runtime proxy sends
 * what a port generated with httpPort: spring sends, and a value that cannot be a segment is refused by both.
 */
public class PortPathTest {

    private static final Map<String, String> BODY = Collections.singletonMap("text", "hello");

    /** The port as the generator writes it. */
    @ExternalService(protocol = "http", id = "shop.PartnerPort", url = "http://localhost:1")
    public interface RuntimePort {
        @HttpEndpoint(method = "GET", url = "/partners/{bizNo}", paramNames = "bizNo")
        String partner(String bizNo);

        @HttpEndpoint(method = "GET", url = "/partners/{bizNo}/credit?type={type}", paramNames = "bizNo,type,memo")
        String credit(String bizNo, String type, String memo);

        @HttpEndpoint(method = "DELETE", url = "/partners/{bizNo}", paramNames = "bizNo")
        String remove(String bizNo);

        @HttpEndpoint(
                method = "PUT",
                url = "/partners/{bizNo}/files/{name}.json?type={type}",
                paramNames = "bizNo,name,type,body")
        String change(String bizNo, String name, String type, Map<String, String> body);

        @HttpEndpoint(method = "POST", url = "/partners/{bizNo}/review", paramNames = "bizNo,body,memo")
        String review(String bizNo, Map<String, String> body, String memo);

        @HttpEndpoint(
                method = "POST",
                url = "/partners/{bizNo}/files?type={type}",
                contentType = "multipart/form-data",
                paramNames = "bizNo,type,memo,data")
        String upload(
                String bizNo,
                String type,
                String memo,
                @MultipartContentType("application/json") Map<String, String> data);

        @HttpEndpoint(method = "GET", url = "/letters/{first}{second}/{gone}/x", paramNames = "first,second")
        String letters(String first, String second);

        @HttpEndpoint(method = "GET", url = "/v1/a%20b:search/{id}/{more}", paramNames = "id,more")
        String literal(long id, String[] more);

        @HttpEndpoint(method = "GET", url = "/sum?of={of}&and={and}", paramNames = "of,and")
        String sum(Integer of, Integer and);

        @HttpEndpoint(method = "GET", url = "/days/{day}?at={at}", paramNames = "day,at,unit,id")
        String day(LocalDate day, LocalDateTime at, TimeUnit unit, UUID id);

        @HttpEndpoint(method = "POST", url = "/days/{day}", paramNames = "day,body,unit")
        String sendOn(LocalDate day, Map<String, String> body, TimeUnit unit);

        @HttpEndpoint(method = "POST", url = "/units", paramNames = "unit")
        String unit(TimeUnit unit);
    }

    /** The same port with httpPort: spring. */
    public interface SpringPort {
        @GetExchange(url = "/partners/{bizNo}")
        String partner(@PathVariable("bizNo") String bizNo);

        @GetExchange(url = "/partners/{bizNo}/credit?type={type}")
        String credit(
                @PathVariable("bizNo") String bizNo,
                @PathVariable("type") String type,
                @RequestParam(name = "memo", required = false) String memo);

        @DeleteExchange(url = "/partners/{bizNo}")
        String remove(@PathVariable("bizNo") String bizNo);

        @PutExchange(url = "/partners/{bizNo}/files/{name}.json?type={type}")
        String change(
                @PathVariable("bizNo") String bizNo,
                @PathVariable("name") String name,
                @PathVariable("type") String type,
                @RequestBody(required = false) Map<String, String> body);

        @PostExchange(url = "/partners/{bizNo}/review")
        String review(
                @PathVariable("bizNo") String bizNo,
                @RequestBody(required = false) Map<String, String> body,
                @RequestParam(name = "memo", required = false) String memo);

        @PostExchange(url = "/partners/{bizNo}/files?type={type}", contentType = "multipart/form-data")
        String upload(
                @PathVariable("bizNo") String bizNo,
                @PathVariable("type") String type,
                @RequestParam(name = "memo", required = false) String memo,
                @RequestPart(name = "data", required = false) Map<String, String> data);

        @GetExchange(url = "/letters/{first}{second}/x")
        String letters(@PathVariable("first") String first, @PathVariable("second") String second);

        default String day(LocalDate day, LocalDateTime at, TimeUnit unit, UUID id) {
            return dayExchange(HttpQuery.text(day), HttpQuery.text(at), HttpQuery.text(unit), HttpQuery.text(id));
        }

        @GetExchange(url = "/days/{day}?at={at}")
        String dayExchange(
                @PathVariable("day") String day,
                @PathVariable("at") String at,
                @RequestParam(name = "unit", required = false) String unit,
                @RequestParam(name = "id", required = false) String id);

        default String sendOn(LocalDate day, Map<String, String> body, TimeUnit unit) {
            return sendOnExchange(HttpQuery.text(day), body, HttpQuery.text(unit));
        }

        @PostExchange(url = "/days/{day}")
        String sendOnExchange(
                @PathVariable("day") String day,
                @RequestBody(required = false) Map<String, String> body,
                @RequestParam(name = "unit", required = false) String unit);

        // Said here, for Spring 6 writes XML where Jackson's is on the class path; httpPort: spring is Spring 7's.
        @PostExchange(url = "/units", contentType = "application/json")
        String unit(@RequestBody(required = false) TimeUnit unit);
    }

    private static final String[] VALUES = {
        "42",
        "a/b",
        "../admin/keys",
        "..",
        "42?role=admin",
        "C#",
        "blue shirt",
        "50%",
        "%2F",
        "%2e%2e",
        "서울",
        "a+b",
        "a&b=c",
        "{x}",
        "{bizNo}",
        "a;v=1",
        "back\\slash",
        "one\r\ntwo",
        ":@!$'()*,",
        "..x",
        "...",
        " ",
    };

    private MockWebServer server;
    private RuntimePort runtime;
    private SpringPort spring;

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        // Every request is answered, also one that should not have been sent: no test waits for a time-out.
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                return new MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody("\"ok\"");
            }
        });
        server.start();
        new ApplicationContextProvider().setApplicationContext(new StaticApplicationContext());
        MockEnvironment env = new MockEnvironment()
                .withProperty("shop.PartnerPort.url", server.url("/").toString());
        runtime = HttpServiceProxyFactory.createService(
                RuntimePort.class,
                RuntimePort.class.getAnnotation(ExternalService.class),
                new DefaultListableBeanFactory(),
                env);
        RestClient client = RestClient.builder()
                .baseUrl(server.url("/").toString())
                .requestFactory(new SimpleClientHttpRequestFactory())
                .requestInterceptor(PortAuth.interceptor(env, null, "shop.PartnerPort", null))
                .build();
        spring = org.springframework.web.service.invoker.HttpServiceProxyFactory.builderFor(
                        RestClientAdapter.create(client))
                .build()
                .createClient(SpringPort.class);
    }

    @AfterEach
    void stop() throws IOException {
        server.shutdown();
    }

    /** The request a call sends. */
    private RecordedRequest sentBy(Executable call) throws InterruptedException {
        assertDoesNotThrow(call);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request, "nothing was sent");
        return request;
    }

    /** Its method and address, as they stand in the request line. */
    private String lineOf(Executable call) throws InterruptedException {
        RecordedRequest request = sentBy(call);
        return request.getMethod() + " " + request.getPath();
    }

    private static boolean isSegment(String value) {
        return !value.equals("..");
    }

    /** Before: "../admin/keys" reached /admin/keys, "42?role=admin" added a parameter, "C#" was cut to C. */
    @Test
    public void aGetSendsTheValueAsOneSegment() throws Exception {
        for (String value : VALUES) {
            if (!isSegment(value)) continue;
            RecordedRequest r = sentBy(() -> runtime.partner(value));
            assertEquals(2, r.getRequestUrl().pathSize(), r.getPath());
            assertEquals(value, r.getRequestUrl().pathSegments().get(1), r.getPath());
            assertEquals(0, r.getRequestUrl().querySize(), r.getPath());
        }
        assertEquals("GET /partners/42", lineOf(() -> runtime.partner("42")));
        assertEquals("GET /partners/..%2Fadmin%2Fkeys", lineOf(() -> runtime.partner("../admin/keys")));
        assertEquals("GET /partners/%EC%84%9C%EC%9A%B8", lineOf(() -> runtime.partner("서울")));
    }

    /** Both ways of httpPort send the same address - path, query of the URL, query parameters - for every verb. */
    @Test
    public void theSpringClientSendsTheSameAddress() throws Exception {
        for (String v : VALUES) {
            if (isSegment(v)) {
                assertEquals(lineOf(() -> spring.partner(v)), lineOf(() -> runtime.partner(v)));
                assertEquals(lineOf(() -> spring.credit(v, v, v)), lineOf(() -> runtime.credit(v, v, v)));
                assertEquals(lineOf(() -> spring.remove(v)), lineOf(() -> runtime.remove(v)));
                assertEquals(lineOf(() -> spring.review(v, BODY, v)), lineOf(() -> runtime.review(v, BODY, v)));
                assertEquals(lineOf(() -> spring.upload(v, v, v, BODY)), lineOf(() -> runtime.upload(v, v, v, BODY)));
            }
            assertEquals(lineOf(() -> spring.change("7", v, v, BODY)), lineOf(() -> runtime.change("7", v, v, BODY)));
        }
    }

    /** A date, an enumeration and a UUID, written as the generator writes the Spring client: the same address and body. */
    @Test
    public void theSpringClientSendsTheSameDates() throws Exception {
        LocalDate day = LocalDate.of(2026, 1, 2);
        LocalDateTime at = LocalDateTime.of(2026, 1, 2, 3, 4);
        UUID id = UUID.fromString("9f1c1f0e-3f0b-4b9e-8a43-0c7a5b3f7d11");
        String line = "GET /days/2026-01-02?at=2026-01-02T03%3A04%3A00&unit=DAYS&id=" + id;
        assertEquals(line, lineOf(() -> runtime.day(day, at, TimeUnit.DAYS, id)));
        assertEquals(line, lineOf(() -> spring.day(day, at, TimeUnit.DAYS, id)));
        assertEquals(lineOf(() -> spring.day(day, at, null, null)), lineOf(() -> runtime.day(day, at, null, null)));
        assertEquals("POST /days/2026-01-02?unit=DAYS", lineOf(() -> runtime.sendOn(day, BODY, TimeUnit.DAYS)));
        assertEquals("POST /days/2026-01-02?unit=DAYS", lineOf(() -> spring.sendOn(day, BODY, TimeUnit.DAYS)));
        assertEquals(
                lineOf(() -> spring.sendOn(day, null, TimeUnit.DAYS)),
                lineOf(() -> runtime.sendOn(day, null, TimeUnit.DAYS)));
        for (Executable call : new Executable[] {() -> runtime.unit(TimeUnit.DAYS), () -> spring.unit(TimeUnit.DAYS)}) {
            RecordedRequest request = sentBy(call);
            assertEquals("/units", request.getPath());
            assertEquals("\"DAYS\"", request.getBody().readUtf8());
        }
    }

    /** The value of a {name} in the query the URL holds is that parameter's value, no more. */
    @Test
    public void theQueryOfTheUrlKeepsItsParameter() throws Exception {
        for (String value : VALUES) {
            for (Executable call : new Executable[] {
                () -> runtime.credit("7", value, value), () -> runtime.upload("7", value, value, BODY),
            }) {
                RecordedRequest r = sentBy(call);
                assertEquals(2, r.getRequestUrl().querySize(), r.getPath());
                assertEquals(value, r.getRequestUrl().queryParameter("type"), r.getPath());
                assertEquals(value, r.getRequestUrl().queryParameter("memo"), r.getPath());
            }
        }
        // A value that was not given is an empty one, beside the ones that were.
        assertEquals("GET /sum?of=&and=2", lineOf(() -> runtime.sum(null, 2)));
        assertEquals("GET /sum?of=1&and=", lineOf(() -> runtime.sum(1, null)));
        assertEquals("GET /sum?of=&and=", lineOf(() -> runtime.sum(null, null)));
    }

    /** What the URL itself says stays: its own encoding on a GET, a ':' and a name nobody gives a value for. */
    @Test
    public void theRestOfThePathIsSentAsBefore() throws Exception {
        assertEquals("GET /v1/a%20b:search/7/x", lineOf(() -> runtime.literal(7, new String[] {"x"})));
        assertEquals("GET /letters/ab/x", lineOf(() -> runtime.letters("a", "b")));
    }

    /** An array is one value, its ',' encoded with the rest of it. */
    @Test
    public void anArrayIsOneSegment() throws Exception {
        assertEquals("GET /v1/a%20b:search/7/1%2C2", lineOf(() -> runtime.literal(7, new String[] {"1", "2"})));
    }

    /** "." beside another text of the same segment changes nothing. */
    @Test
    public void aDotIsRefusedOnlyWhereItIsTheSegment() throws Exception {
        assertEquals("GET /letters/a./x", lineOf(() -> runtime.letters("a", ".")));
        assertEquals("GET /letters/a./x", lineOf(() -> spring.letters("a", ".")));
        assertEquals("PUT /partners/7/files/..json?type=t", lineOf(() -> runtime.change("7", ".", "t", BODY)));
        assertEquals("PUT /partners/7/files/..json?type=t", lineOf(() -> spring.change("7", ".", "t", BODY)));
    }

    /** A value that would change the path even encoded is refused by name, and nothing is sent. */
    @Test
    public void aValueThatIsNoSegmentIsRefusedBeforeARequestLeaves() {
        for (String value : new String[] {null, "", ".", ".."}) {
            refused(
                    "shop.PartnerPort.partner: 'bizNo' is null, empty, \".\" or \"..\", which is no segment of the path"
                            + " /partners/{bizNo}. Nothing was sent.",
                    () -> runtime.partner(value));
            refused("shop.PartnerPort.credit: 'bizNo' is", () -> runtime.credit(value, "t", "m"));
            refused("shop.PartnerPort.remove: 'bizNo' is", () -> runtime.remove(value));
            refused("shop.PartnerPort.review: 'bizNo' is", () -> runtime.review(value, BODY, "m"));
            refused("shop.PartnerPort.upload: 'bizNo' is", () -> runtime.upload(value, "t", "m", BODY));
        }
        refused("shop.PartnerPort.change: 'name' is", () -> runtime.change("7", "", "t", BODY));
        refused("shop.PartnerPort.change: 'name' is", () -> runtime.change("7", null, "t", BODY));
        // Two values of one segment make the ".." that neither is.
        refused("shop.PartnerPort.letters: 'first' is", () -> runtime.letters(".", "."));
        refused("shop.PartnerPort.letters: 'second' is", () -> runtime.letters("a", ""));
        assertEquals(0, server.getRequestCount());
    }

    /** Spring encodes neither "." nor "..", and sends an empty value: the port's interceptor refuses them. */
    @Test
    public void theSpringClientRefusesItToo() throws Exception {
        for (String value : new String[] {"", ".", ".."}) {
            refused(
                    "shop.PartnerPort: a value of {bizNo} is empty, \".\" or \"..\", which is no segment of the path of GET ",
                    () -> spring.partner(value));
            refused("shop.PartnerPort: a value of {bizNo} is", () -> spring.credit(value, "t", "m"));
            refused("shop.PartnerPort: a value of {bizNo} is", () -> spring.remove(value));
            refused("shop.PartnerPort: a value of {bizNo} is", () -> spring.review(value, BODY, "m"));
            refused("shop.PartnerPort: a value of {bizNo} is", () -> spring.upload(value, "t", "m", BODY));
        }
        refused("shop.PartnerPort: a value of {name}.json is", () -> spring.change("7", "", "t", BODY));
        refused("shop.PartnerPort: a value of {first}{second} is", () -> spring.letters(".", "."));
        // Spring's own words for null.
        refused("bizNo", () -> spring.partner(null));
        assertEquals(0, server.getRequestCount());

        // The query of the URL is no path: an empty value or ".." is one there.
        assertEquals("GET /partners/7/credit?type=", lineOf(() -> spring.credit("7", "", null)));
        assertEquals(
                "GET /partners/7/credit?type=../..",
                lineOf(() -> spring.credit("7", "../..", null)).replace("%2F", "/"));
    }

    private static void refused(String says, Executable call) {
        String message = assertThrows(IllegalArgumentException.class, call).getMessage();
        assertTrue(message.contains(says), message);
    }
}
