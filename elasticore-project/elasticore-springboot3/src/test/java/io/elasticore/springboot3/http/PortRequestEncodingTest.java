package io.elasticore.springboot3.http;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.util.MultiValueMap;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the runtime proxy sends in the query (issue 517): each value as it was given, encoded
 * once and strictly - '+' as %2B, '{' as %7B - as a Spring HTTP service client sends it; and a
 * GET carries its object in the query only, with no body.
 */
public class PortRequestEncodingTest {

    public static class TokenForm {
        private String grantType;
        private String code;

        public String getGrantType() {
            return grantType;
        }

        public void setGrantType(String grantType) {
            this.grantType = grantType;
        }

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }
    }

    public enum Grade {
        GOLD("g"),
        BASIC("b");

        private final String code;

        Grade(String code) {
            this.code = code;
        }

        @JsonValue
        public String getCode() {
            return code;
        }
    }

    /** What a search form holds: lists, dates, a decimal, an enum with a JSON value, and a password. */
    public static class SearchForm {
        public List<String> tags;
        public Set<Integer> sizes;
        public List<Grade> grades;
        public Grade grade;
        public LocalDate from;

        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        public LocalDateTime at;

        public BigDecimal price;
        public String name;
        public String none;
        public int page;
        public boolean open;

        @JsonProperty("sort_code")
        public String sortCode;

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        public String password;

        public TokenForm token;
    }

    @ExternalService(protocol = "http", id = "shop.EchoPort", url = "http://localhost:1")
    public interface EchoPort {
        @HttpEndpoint(method = "GET", url = "/find", paramNames = "q")
        String find(String q);

        @HttpEndpoint(method = "GET", url = "/find?fixed=a+b%2Bc", paramNames = "q")
        String findFixed(String q);

        @HttpEndpoint(method = "GET", url = "/find", paramNames = "form")
        String search(TokenForm form);

        @HttpEndpoint(method = "GET", url = "/find", paramNames = "form")
        String searchBy(SearchForm form);

        @HttpEndpoint(method = "GET", url = "/find", paramNames = "ids")
        String findAll(List<String> ids);

        @HttpEndpoint(method = "DELETE", url = "/find", paramNames = "q")
        String remove(String q);

        @HttpEndpoint(method = "POST", url = "/find", paramNames = "q,form")
        String send(String q, TokenForm form);

        @HttpEndpoint(method = "POST", url = "/report?fmt=%Y-%m", paramNames = "q")
        String report(String q);
    }

    private static final String NASTY = "a&b=c+d e/f?g#h%i";

    private MockWebServer server;
    private EchoPort echo;

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        server.start();
        new ApplicationContextProvider().setApplicationContext(new StaticApplicationContext());
        MockEnvironment env = new MockEnvironment()
                .withProperty("shop.EchoPort.url", server.url("/").toString());
        echo = HttpServiceProxyFactory.createService(
                EchoPort.class,
                EchoPort.class.getAnnotation(ExternalService.class),
                new DefaultListableBeanFactory(),
                env);
    }

    @AfterEach
    void stop() throws IOException {
        server.shutdown();
    }

    private RecordedRequest answerAndTake() throws InterruptedException {
        return server.takeRequest(5, TimeUnit.SECONDS);
    }

    private void ok() {
        server.enqueue(
                new MockResponse().setHeader("Content-Type", "application/json").setBody("\"ok\""));
    }

    /** The server reads every value as it was given; before, '+' arrived as a space. */
    @Test
    public void aGetSendsEachValueAsItWasGiven() throws Exception {
        for (String value : new String[] {NASTY, "a+b@example.com", "+8210", "ab+/cd==", "{x}", "{\"k\":1}", "%41"}) {
            ok();
            echo.find(value);
            RecordedRequest r = answerAndTake();
            assertEquals(value, r.getRequestUrl().queryParameter("q"), r.getPath());
            assertEquals(0, r.getBodySize(), r.getPath());
        }
    }

    /** A query written in the endpoint's URL is decoded once, as it always was on a GET, and sent strictly. */
    @Test
    public void aQueryInTheUrlIsSentAsWritten() throws Exception {
        ok();
        echo.findFixed("x+y");
        RecordedRequest r = answerAndTake();
        assertEquals("a b+c", r.getRequestUrl().queryParameter("fixed"), r.getPath());
        assertEquals("x+y", r.getRequestUrl().queryParameter("q"), r.getPath());
    }

    /** Outside GET the value was encoded twice: a%2Bb%20c%25d arrived for a+b c%d. */
    @Test
    public void aDeleteSendsEachValueOnce() throws Exception {
        for (String value : new String[] {"a+b c%d", NASTY, "{x}"}) {
            ok();
            echo.remove(value);
            RecordedRequest r = answerAndTake();
            assertEquals(value, r.getRequestUrl().queryParameter("q"), r.getPath());
        }
    }

    /** A '%' in the URL that is not an encoding is sent as written, as it was before. */
    @Test
    public void aPercentThatIsNotAnEncodingIsSentAsWritten() throws Exception {
        ok();
        echo.report("a+b");
        RecordedRequest r = answerAndTake();
        assertEquals("%Y-%m", r.getRequestUrl().queryParameter("fmt"), r.getPath());
        assertEquals("a+b", r.getRequestUrl().queryParameter("q"), r.getPath());
    }

    /** A GET's object goes into the query, and no longer again as a JSON body. */
    @Test
    public void aGetSendsItsObjectOnlyInTheQuery() throws Exception {
        TokenForm form = new TokenForm();
        form.setGrantType("authorization_code");
        form.setCode("x+y&z=1");
        ok();
        echo.search(form);
        RecordedRequest r = answerAndTake();
        assertEquals("x+y&z=1", r.getRequestUrl().queryParameter("code"), r.getPath());
        assertEquals("authorization_code", r.getRequestUrl().queryParameter("grantType"), r.getPath());
        assertEquals(0, r.getBodySize());
    }

    /** A list was refused: "Cannot deserialize value of type String from Array value". */
    @Test
    public void aGetSendsAListAsOneParameterForEachElement() throws Exception {
        SearchForm form = new SearchForm();
        form.tags = Arrays.asList("a,b", null, "c+d");
        form.sizes = new LinkedHashSet<>(Arrays.asList(10, 20));
        form.grades = Arrays.asList(Grade.GOLD, Grade.BASIC);
        ok();
        echo.searchBy(form);
        HttpUrl url = answerAndTake().getRequestUrl();
        assertEquals(Arrays.asList("a,b", "c+d"), url.queryParameterValues("tags"));
        assertEquals(Arrays.asList("10", "20"), url.queryParameterValues("sizes"));
        assertEquals(Arrays.asList("g", "b"), url.queryParameterValues("grades"));
    }

    /** A java.time value was refused too; it goes as the JSON writes it. */
    @Test
    public void aGetSendsADateAsTheJsonWritesIt() throws Exception {
        SearchForm form = new SearchForm();
        form.from = LocalDate.of(2026, 12, 22);
        form.at = LocalDateTime.of(2026, 12, 22, 9, 30, 0);
        ok();
        echo.searchBy(form);
        HttpUrl url = answerAndTake().getRequestUrl();
        assertEquals("2026-12-22", url.queryParameter("from"));
        assertEquals("2026-12-22 09:30:00", url.queryParameter("at"));
    }

    /** What a GET sent before is sent as before; null and a write-only value stay out, an empty text does not. */
    @Test
    public void aGetSendsItsOtherValuesAsBefore() throws Exception {
        SearchForm form = new SearchForm();
        form.grade = Grade.GOLD;
        form.price = new BigDecimal("1200.00");
        form.name = "";
        form.page = 3;
        form.open = true;
        form.sortCode = "price-";
        form.password = "secret";
        ok();
        echo.searchBy(form);
        HttpUrl url = answerAndTake().getRequestUrl();
        assertEquals(
                new HashSet<>(Arrays.asList("grade", "price", "name", "page", "open", "sort_code")),
                url.queryParameterNames());
        assertEquals("g", url.queryParameter("grade"));
        assertEquals("1200.00", url.queryParameter("price"));
        assertEquals("", url.queryParameter("name"));
        assertEquals("3", url.queryParameter("page"));
        assertEquals("true", url.queryParameter("open"));
        assertEquals("price-", url.queryParameter("sort_code"));
    }

    /** A list on its own has no name to go under: refused as before, now with what to do. */
    @Test
    public void aGetRefusesAListWithoutAName() {
        ok(); // answered at once if it is ever sent, so the test fails instead of waiting
        IllegalArgumentException refused =
                assertThrows(IllegalArgumentException.class, () -> echo.findAll(Arrays.asList("1", "2")));
        assertTrue(refused.getMessage().contains("Put it in a DTO"), refused.getMessage());
    }

    /** An object inside the object has no query form: refused by name before anything is sent. */
    @Test
    public void aGetRefusesAnObjectInsideItsObject() {
        ok(); // as above
        SearchForm form = new SearchForm();
        form.token = new TokenForm();
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> echo.searchBy(form));
        assertTrue(refused.getMessage().contains("'token'"), refused.getMessage());
        assertEquals(0, server.getRequestCount());
    }

    /** httpPort: spring sends the same query, and leaves an object inside the object out as it always has. */
    @Test
    public void theSpringClientSendsTheSameQuery() throws Exception {
        SearchForm form = new SearchForm();
        form.tags = Arrays.asList("a", "b");
        form.from = LocalDate.of(2026, 12, 22);
        form.at = LocalDateTime.of(2026, 12, 22, 9, 30, 0);
        form.grade = Grade.BASIC;
        form.price = new BigDecimal("1200.00");
        form.password = "secret";
        ok();
        echo.searchBy(form);
        HttpUrl url = answerAndTake().getRequestUrl();
        form.token = new TokenForm();
        MultiValueMap<String, String> spring = HttpQuery.of(form);
        assertEquals(url.queryParameterNames(), spring.keySet());
        for (String name : spring.keySet()) {
            assertEquals(url.queryParameterValues(name), spring.get(name), name);
        }
    }

    /** A POST keeps its object as the body, and its simple values in the query. */
    @Test
    public void aPostKeepsItsBody() throws Exception {
        TokenForm form = new TokenForm();
        form.setCode("x+y");
        ok();
        echo.send("a+b", form);
        RecordedRequest r = answerAndTake();
        assertEquals("a+b", r.getRequestUrl().queryParameter("q"), r.getPath());
        String body = r.getBody().readUtf8();
        org.junit.jupiter.api.Assertions.assertTrue(body.contains("\"code\":\"x+y\""), body);
    }
}
