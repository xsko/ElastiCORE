package io.elasticore.springboot3.http;

import io.elasticore.runtime.port.HttpAuthProvider;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A port's request settings for a port generated as a Spring HTTP service
 * client (httpPort: spring), by the rules the ElastiCORE port runtime has
 * always applied - so a project changing how its ports are built keeps its
 * configuration and the answers its callers get:
 *
 *   {id}.apiKey              Authorization: Bearer {apiKey}   (wins)
 *   {id}.authKey             Authorization: {authKey}, default @auth(...)
 *   bean {id}.httpAuthProvider  edits the header list, as with the runtime
 *
 * The provider gets the list the runtime gave it - one map, holding the
 * Authorization the keys produced - and a null body: rewriting the body, which
 * the runtime also allowed, has no place in a client interceptor.
 */
public final class PortAuth {

    private PortAuth() {
    }

    /**
     * @param id          the port id, domain.PortName, as the property keys use it
     * @param declaredKey the @auth value of the DSL, or null
     */
    public static ClientHttpRequestInterceptor interceptor(Environment env, ApplicationContext context,
                                                           String id, String declaredKey) {
        return (request, body, execution) -> {
            requirePathValues(id, request);
            Map<String, String> header = new HashMap<String, String>();
            String apiKey = PortSettings.get(env, id, "apiKey");
            String authKey = PortSettings.get(env, id, "authKey");
            if (authKey == null) authKey = declaredKey;
            if (apiKey != null && !apiKey.isEmpty()) {
                header.put("Authorization", "Bearer " + apiKey);
            } else if (authKey != null && !authKey.isEmpty()) {
                header.put("Authorization", authKey);
            }
            List<Map<String, String>> headers = new ArrayList<Map<String, String>>();
            headers.add(header);

            HttpAuthProvider provider = provider(context, id);
            if (provider != null) provider.process(null, headers);

            // Added, as the runtime adds them, after the provider has had its say.
            for (Map<String, String> map : headers) {
                if (map == null) continue;
                for (Map.Entry<String, String> h : map.entrySet()) {
                    if (h.getValue() != null) request.getHeaders().add(h.getKey(), h.getValue());
                }
            }
            return execution.execute(request, body);
        };
    }

    /** Where RestClient keeps the address of a request as it was before the values were put in. */
    private static final String URI_TEMPLATE = RestClient.class.getName() + ".uriTemplate";

    private static final Pattern NAME = Pattern.compile("\\{([^/}]+)}");

    /**
     * Refuses a path value that changes the path although Spring encodes it, as the port runtime does: an
     * empty one, whose segment is gone, and "." or "..", read as the path above it. (Null is refused by
     * Spring.) The message does not repeat the value, which may come from a request.
     */
    private static void requirePathValues(String id, HttpRequest request) {
        Object template = request.getAttributes().get(URI_TEMPLATE);
        if (template == null) return;
        // The values hold no '/', so the two have the same segments.
        String[] segments = beforeQuery(template.toString()).split("/", -1);
        String[] sent = beforeQuery(request.getURI().toString()).split("/", -1);
        for (int i = 0; i < Math.min(segments.length, sent.length); i++) {
            Matcher name = NAME.matcher(segments[i]);
            if (!name.find()) continue;
            if (sent[i].equals(".") || sent[i].equals("..") || sent[i].equals(name.replaceAll(""))) {
                throw new IllegalArgumentException(String.format(
                        "%s: a value of %s is empty, \".\" or \"..\", which is no segment of the path of %s %s."
                                + " Nothing was sent.",
                        id, segments[i], request.getMethod(), template));
            }
        }
    }

    private static String beforeQuery(String address) {
        int query = address.indexOf('?');
        return query < 0 ? address : address.substring(0, query);
    }

    /**
     * Reads an error response's body as the method's return value instead of
     * throwing - what the port runtime did, so a caller that checks the reply
     * of a 404 keeps getting one.
     */
    public static void passErrorBodies(RestClient.Builder builder) {
        builder.defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
        });
    }

    /**
     * The answer of a method that returns nothing, checked: a 4xx/5xx is an
     * HttpPortException with the status, headers and body, as the port runtime
     * throws for such a method. A method with a reply reads an error answer as
     * that reply (passErrorBodies); a void method has nothing the caller could
     * check, so its generated client calls this (issue 518).
     *
     * @param port   the port id, domain.PortName
     * @param method the port method's name
     */
    public static void requireSuccess(String port, String method, ResponseEntity<String> answer) {
        if (answer == null || !answer.getStatusCode().isError()) return;
        throw new HttpPortException(
                port,
                method,
                answer.getStatusCode().value(),
                answer.getHeaders(),
                answer.getBody() == null ? "" : answer.getBody(),
                null);
    }

    private static HttpAuthProvider provider(ApplicationContext context, String id) {
        if (context == null) return null;
        String name = id + ".httpAuthProvider";
        if (!context.containsBean(name)) return null;
        try {
            Object bean = context.getBean(name);
            return bean instanceof HttpAuthProvider ? (HttpAuthProvider) bean : null;
        } catch (BeansException e) {
            return null;
        }
    }
}
