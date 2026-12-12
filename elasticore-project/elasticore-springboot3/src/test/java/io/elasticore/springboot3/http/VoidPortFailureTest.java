package io.elasticore.springboot3.http;

import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A method that returns nothing has no reply its caller could check, so an error status is an
 * HttpPortException on both clients, whatever the body; a 2xx body is not read (issue 518).
 * Before, the Spring client returned on every status, and the runtime threw only when the error
 * body was not JSON - and threw on a 200 with a text body.
 */
public class VoidPortFailureTest {

    @ExternalService(protocol = "http", id = "shop.EchoPort", url = "http://localhost:1")
    public interface EchoPort {
        @HttpEndpoint(method = "GET", url = "/ping")
        void ping();

        @HttpEndpoint(method = "DELETE", url = "/ping")
        void remove();
    }

    /** What the generator writes for a void method under httpPort: spring (SpringHttpPorts.operations). */
    @HttpExchange
    public interface SpringEchoPort {
        default void ping() {
            io.elasticore.springboot3.http.PortAuth.requireSuccess("shop.EchoPort", "ping", pingExchange());
        }

        @GetExchange(url = "/ping")
        org.springframework.http.ResponseEntity<String> pingExchange();
    }

    private MockWebServer server;

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        server.start();
        new ApplicationContextProvider().setApplicationContext(new StaticApplicationContext());
    }

    @AfterEach
    void stop() throws IOException {
        server.shutdown();
    }

    private EchoPort runtime() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("shop.EchoPort.url", server.url("/").toString());
        return HttpServiceProxyFactory.createService(
                EchoPort.class,
                EchoPort.class.getAnnotation(ExternalService.class),
                new DefaultListableBeanFactory(),
                env);
    }

    private SpringEchoPort spring() {
        RestClient.Builder builder =
                RestClient.builder().baseUrl(server.url("/").toString());
        PortAuth.passErrorBodies(builder);
        return org.springframework.web.service.invoker.HttpServiceProxyFactory.builderFor(
                        RestClientAdapter.create(builder.build()))
                .build()
                .createClient(SpringEchoPort.class);
    }

    private static MockResponse answer(int status, String contentType, String body) {
        MockResponse r = new MockResponse().setResponseCode(status).setBody(body);
        return contentType == null ? r : r.setHeader("Content-Type", contentType);
    }

    private void enqueueRefusals() {
        server.enqueue(answer(403, null, ""));
        server.enqueue(answer(403, "text/plain", "key not valid"));
        server.enqueue(answer(403, "application/json", "{\"message\":\"key not valid\"}"));
        server.enqueue(answer(500, "application/json", ""));
    }

    @Test
    public void theRuntimeThrowsOnEveryErrorStatus() {
        EchoPort echo = runtime();
        enqueueRefusals();
        String[] bodies = {"", "key not valid", "{\"message\":\"key not valid\"}", ""};
        int[] statuses = {403, 403, 403, 500};
        for (int i = 0; i < bodies.length; i++) {
            HttpPortException e = assertThrows(HttpPortException.class, echo::ping, "answer " + i);
            assertEquals(statuses[i], e.getStatusCode());
            assertEquals(bodies[i], e.getResponseBody());
            assertEquals("shop.EchoPort", e.getPort());
            assertEquals("ping", e.getMethod());
        }
        server.enqueue(answer(422, "application/json", "{\"message\":\"x\"}"));
        assertThrows(HttpPortException.class, echo::remove);
    }

    @Test
    public void theRuntimeDoesNotReadA2xxBody() {
        EchoPort echo = runtime();
        server.enqueue(answer(200, null, ""));
        server.enqueue(answer(200, "text/plain", "ok"));
        server.enqueue(answer(200, "application/json", "{\"ok\":true}"));
        assertDoesNotThrow(echo::ping);
        assertDoesNotThrow(echo::ping);
        assertDoesNotThrow(echo::ping);
    }

    @Test
    public void theSpringClientThrowsOnEveryErrorStatus() {
        SpringEchoPort echo = spring();
        enqueueRefusals();
        String[] bodies = {"", "key not valid", "{\"message\":\"key not valid\"}", ""};
        for (int i = 0; i < bodies.length; i++) {
            HttpPortException e = assertThrows(HttpPortException.class, echo::ping, "answer " + i);
            assertEquals(bodies[i], e.getResponseBody());
            assertTrue(e.getMessage().startsWith("shop.EchoPort.ping: HTTP "), e.getMessage());
        }
        server.enqueue(answer(200, "text/plain", "ok"));
        assertDoesNotThrow(echo::ping);
    }

    @Test
    public void requireSuccessPassesA2xxAndNothing() {
        assertDoesNotThrow(() -> PortAuth.requireSuccess("p", "m", ResponseEntity.ok("x")));
        assertDoesNotThrow(() ->
                PortAuth.requireSuccess("p", "m", ResponseEntity.status(204).body((String) null)));
        assertDoesNotThrow(() -> PortAuth.requireSuccess("p", "m", null));
        HttpPortException e = assertThrows(
                HttpPortException.class,
                () -> PortAuth.requireSuccess(
                        "p", "m", ResponseEntity.status(409).body((String) null)));
        assertEquals(409, e.getStatusCode());
        assertEquals("", e.getResponseBody());
    }
}
