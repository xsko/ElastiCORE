package io.elasticore.springboot3.http;

import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import io.netty.handler.timeout.ReadTimeoutException;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where the runtime proxy sends a port's calls when the address is only in configuration (issue
 * 516): to {id}.url, and when that is not set to the annotation's url with its ${...} resolved
 * through the Environment at each call, as a Spring HTTP service client resolves its base-url.
 * When neither gives an address the call fails naming the key. Before, a ${...} reached WebClient
 * as a URI variable, so every call threw, and an empty address called port 80 of the local host.
 */
public class PortAddressTest {

    /** The issue's three ports. The first two give no address: the annotation @url("") writes. */
    @ExternalService(protocol = "http", id = "shop.NoUrlPort", url = "")
    public interface NoUrlPort {
        @HttpEndpoint(method = "GET", url = "/ping", paramNames = "")
        void ping();
    }

    @ExternalService(
            protocol = "http",
            id = "shop.TimeoutOnlyPort",
            url = "",
            connectTimeout = 20000,
            readTimeout = 500)
    public interface TimeoutOnlyPort {
        @HttpEndpoint(method = "GET", url = "/ping", paramNames = "")
        void ping();
    }

    @ExternalService(protocol = "http", id = "shop.PlaceholderPort", url = "${probe.base-url}")
    public interface PlaceholderPort {
        @HttpEndpoint(method = "GET", url = "/ping", paramNames = "")
        void ping();
    }

    /** The port guide's own shape (2.7): a counterpart inside the same server. */
    @ExternalService(protocol = "http", id = "shop.CourierPort", url = "http://localhost:${server.port}/fake-courier")
    public interface CourierPort {
        @HttpEndpoint(method = "GET", url = "/ping", paramNames = "")
        void ping();
    }

    /** A placeholder with a default, which holds the "://" and the ":" of an address. */
    @ExternalService(
            protocol = "http",
            id = "shop.DefaultPort",
            url = "${probe.missing:http://localhost:${probe.port}/by-default}")
    public interface DefaultPort {
        @HttpEndpoint(method = "GET", url = "/ping", paramNames = "")
        void ping();
    }

    private MockWebServer server;
    private String base;
    private MockEnvironment env;

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        server.start();
        base = "http://localhost:" + server.getPort();
        env = new MockEnvironment();
        new ApplicationContextProvider().setApplicationContext(new StaticApplicationContext());
    }

    @AfterEach
    void stop() throws IOException {
        server.shutdown();
    }

    private <T> T port(Class<T> type) {
        return HttpServiceProxyFactory.createService(
                type, type.getAnnotation(ExternalService.class), new DefaultListableBeanFactory(), env);
    }

    /** The path of the one request the server got, after answering it 200. */
    private String pathOf(Runnable call) throws InterruptedException {
        server.enqueue(new MockResponse());
        call.run();
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request, "no request reached the server");
        return request.getPath();
    }

    /** No address in the model: {id}.url is the address. */
    @Test
    public void aPortWithoutAnAddressCallsItsProperty() throws Exception {
        env.setProperty("shop.NoUrlPort.url", base + "/configured");
        assertEquals("/configured/ping", pathOf(port(NoUrlPort.class)::ping));
    }

    /** The timeouts beside an empty url are the port's: a server that never answers ends the call after 500 ms. */
    @Test
    public void aPortWithOnlyTimeoutsCallsItsPropertyWithThem() throws Exception {
        env.setProperty("shop.TimeoutOnlyPort.url", base);
        TimeoutOnlyPort port = port(TimeoutOnlyPort.class);
        // One call that is never answered says both. One that is answered has 500 ms for it, which a busy machine
        // may not give. Without the port's own timeout this one would end after the runtime's 90 seconds.
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        RuntimeException thrown = assertTimeoutPreemptively(
                Duration.ofSeconds(60), () -> assertThrows(RuntimeException.class, port::ping));
        assertInstanceOf(ReadTimeoutException.class, thrown.getCause(), String.valueOf(thrown));
        assertEquals("/ping", server.takeRequest(20, TimeUnit.SECONDS).getPath());
    }

    /** @url("${probe.base-url}") means the property, as on a Spring client; it threw "Map has no value for". */
    @Test
    public void aPlaceholderIsResolvedThroughTheEnvironment() throws Exception {
        env.setProperty("probe.base-url", base + "/resolved");
        assertEquals("/resolved/ping", pathOf(port(PlaceholderPort.class)::ping));
    }

    /** Resolved at the call, not when the proxy is made: the next call sees the new value. */
    @Test
    public void aPlaceholderIsResolvedAtEachCall() throws Exception {
        PlaceholderPort port = port(PlaceholderPort.class);
        env.setProperty("probe.base-url", base + "/first");
        assertEquals("/first/ping", pathOf(port::ping));
        env.setProperty("probe.base-url", base + "/second");
        assertEquals("/second/ping", pathOf(port::ping));
    }

    /** {id}.url still wins, and the annotation's placeholder is then not looked at - it may have no value. */
    @Test
    public void thePropertyWinsOverThePlaceholder() throws Exception {
        env.setProperty("shop.PlaceholderPort.url", base + "/property");
        assertEquals("/property/ping", pathOf(port(PlaceholderPort.class)::ping));
    }

    /** http://localhost:${server.port}/fake-courier with server.port set; it threw "Bad authority". */
    @Test
    public void theGuidesOwnShapeIsResolved() throws Exception {
        env.setProperty("server.port", String.valueOf(server.getPort()));
        assertEquals("/fake-courier/ping", pathOf(port(CourierPort.class)::ping));
    }

    /** ${probe.missing:http://...}: the default; it threw "Illegal character in scheme name at index 0". */
    @Test
    public void aDefaultIsUsedWhenThePropertyIsMissing() throws Exception {
        env.setProperty("probe.port", String.valueOf(server.getPort()));
        DefaultPort port = port(DefaultPort.class);
        assertEquals("/by-default/ping", pathOf(port::ping));

        env.setProperty("probe.missing", base + "/by-property");
        assertEquals("/by-property/ping", pathOf(port::ping));
    }

    /** No address from either: the call names the key to set. It called port 80 of the local host. */
    @Test
    public void withoutAnAddressTheCallFailsNamingTheKey() {
        IllegalStateException noUrl = assertThrows(IllegalStateException.class, port(NoUrlPort.class)::ping);
        assertEquals("shop.NoUrlPort.url is not set", noUrl.getMessage());

        // A placeholder that resolves to nothing gives no address either.
        env.setProperty("probe.base-url", "");
        IllegalStateException empty = assertThrows(IllegalStateException.class, port(PlaceholderPort.class)::ping);
        assertEquals("shop.PlaceholderPort.url is not set", empty.getMessage());

        // A blank {id}.url is what the property says: it does not fall back to the annotation.
        env.setProperty("shop.CourierPort.url", " ");
        env.setProperty("server.port", String.valueOf(server.getPort()));
        IllegalStateException blank = assertThrows(IllegalStateException.class, port(CourierPort.class)::ping);
        assertEquals("shop.CourierPort.url is not set", blank.getMessage());

        assertEquals(0, server.getRequestCount());
    }

    /** A placeholder with no value and no default is the Environment's failure, naming the placeholder. */
    @Test
    public void aPlaceholderWithoutAValueFailsNamingIt() {
        IllegalArgumentException thrown =
                assertThrows(IllegalArgumentException.class, port(PlaceholderPort.class)::ping);
        assertTrue(thrown.getMessage().contains("Could not resolve placeholder 'probe.base-url'"), thrown.getMessage());
    }
}
