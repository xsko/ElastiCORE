package io.elasticore.springboot3.http;

import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpAuthProvider;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.runtime.port.MultipartContentType;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.Dispatcher;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A null argument of a port method is a value that was not given: it stays out of the request, and the object
 * beside it is still sent - as the body, or as the query of a GET - wherever the null stands.
 */
public class PortNullArgumentTest {

    public static class Review {
        public String text = "hello";
        public Integer stars = 5;
    }

    @ExternalService(protocol = "http", id = "shop.ReviewPort", url = "http://localhost:1")
    public interface ReviewPort {
        @HttpEndpoint(method = "POST", url = "/reviews", paramNames = "body,memo,count")
        String send(Review body, String memo, Integer count);

        @HttpEndpoint(method = "POST", url = "/reviews", paramNames = "memo,body,count")
        String sendBetween(String memo, Review body, Integer count);

        @HttpEndpoint(method = "PUT", url = "/reviews/{id}", paramNames = "id,body,auth")
        String sendAs(long id, Review body, HttpAuthProvider auth);

        @HttpEndpoint(method = "POST", url = "/reviews", paramNames = "first,second")
        String sendTwo(Review first, Review second);

        @HttpEndpoint(method = "GET", url = "/reviews", paramNames = "filter,memo")
        String find(Review filter, String memo);

        @HttpEndpoint(method = "GET", url = "/reviews", paramNames = "memo,filter")
        String findBy(String memo, Review filter);

        @HttpEndpoint(
                method = "POST",
                url = "/reviews",
                contentType = "multipart/form-data",
                paramNames = "data,memo,more")
        String upload(@MultipartContentType("application/json") Review data, String memo, Review more);
    }

    private static final String BODY = "{\"text\":\"hello\",\"stars\":5}";

    private MockWebServer server;
    private ReviewPort port;

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        // Every request is answered: no test waits for a time-out.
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
        port = HttpServiceProxyFactory.createService(
                ReviewPort.class,
                ReviewPort.class.getAnnotation(ExternalService.class),
                new DefaultListableBeanFactory(),
                new MockEnvironment()
                        .withProperty("shop.ReviewPort.url", server.url("/").toString()));
    }

    @AfterEach
    void stop() throws IOException {
        server.shutdown();
    }

    private RecordedRequest sent() throws InterruptedException {
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request, "nothing was sent");
        return request;
    }

    private void sentWith(String path, String body) throws InterruptedException {
        RecordedRequest request = sent();
        assertEquals(path, request.getPath());
        String text = request.getBody().readUtf8();
        // The two lines write the names in their own order (Jackson 2, Jackson 3).
        assertEquals(sorted(body), sorted(text));
    }

    private static HashSet<String> sorted(String json) {
        return new HashSet<>(
                Arrays.asList(json.replace("{", "").replace("}", "").split(",", -1)));
    }

    /** Before, the null after the object took its place: POST /reviews without a body. */
    @Test
    public void theObjectStaysTheBody() throws Exception {
        port.send(new Review(), null, null);
        sentWith("/reviews", BODY);
        port.send(new Review(), "m", null);
        sentWith("/reviews?memo=m", BODY);
        port.send(new Review(), null, 3);
        sentWith("/reviews?count=3", BODY);
        port.sendBetween(null, new Review(), null);
        sentWith("/reviews", BODY);
        port.sendBetween("m", new Review(), 3);
        sentWith("/reviews?memo=m&count=3", BODY);
        // A null provider is no object either; of two objects the one given is sent.
        port.sendAs(7, new Review(), null);
        sentWith("/reviews/7", BODY);
        port.sendTwo(new Review(), null);
        sentWith("/reviews", BODY);
        port.sendTwo(null, new Review());
        sentWith("/reviews", BODY);
    }

    /** No object at all is still no body. */
    @Test
    public void aNullObjectIsNoBody() throws Exception {
        port.send(null, "m", null);
        sentWith("/reviews?memo=m", "");
        port.sendTwo(null, null);
        sentWith("/reviews", "");
    }

    /** Before, the filter was gone and the other side answered everything. */
    @Test
    public void theObjectStaysTheQueryOfAGet() throws Exception {
        port.find(new Review(), null);
        filtered();
        port.findBy(null, new Review());
        filtered();
        port.find(new Review(), "m");
        assertEquals("m", sent().getRequestUrl().queryParameter("memo"));
        port.find(null, null);
        assertEquals("/reviews", sent().getPath());
    }

    private void filtered() throws InterruptedException {
        RecordedRequest request = sent();
        HttpUrl url = request.getRequestUrl();
        assertEquals(new HashSet<>(Arrays.asList("text", "stars")), url.queryParameterNames(), request.getPath());
        assertEquals(Collections.singletonList("hello"), url.queryParameterValues("text"));
        assertEquals(Collections.singletonList("5"), url.queryParameterValues("stars"));
    }

    /** A multipart call leaves the part out, as before. */
    @Test
    public void aNullPartIsLeftOut() throws Exception {
        port.upload(new Review(), null, null);
        RecordedRequest request = sent();
        assertEquals("/reviews", request.getPath());
        String body = request.getBody().readUtf8();
        assertTrue(body.contains("name=\"data\"") && body.contains("\"hello\""), body);
        assertFalse(body.contains("memo") || body.contains("more"), body);
    }
}
