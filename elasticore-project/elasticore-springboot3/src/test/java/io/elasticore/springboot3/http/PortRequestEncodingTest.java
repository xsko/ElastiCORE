package io.elasticore.springboot3.http;

import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

    @ExternalService(protocol = "http", id = "shop.EchoPort", url = "http://localhost:1")
    public interface EchoPort {
        @HttpEndpoint(method = "GET", url = "/find", paramNames = "q")
        String find(String q);

        @HttpEndpoint(method = "GET", url = "/find?fixed=a+b%2Bc", paramNames = "q")
        String findFixed(String q);

        @HttpEndpoint(method = "GET", url = "/find", paramNames = "form")
        String search(TokenForm form);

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
