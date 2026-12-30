package io.elasticore.springboot3.http;

import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/**
 * Turns the objects a port method sends as a query - a search DTO on a GET -
 * into query parameters, the way the ElastiCORE port runtime does: one
 * parameter per non-null property, a collection as repeated values.
 *
 * Used by ports generated as Spring HTTP service clients (httpPort: spring),
 * whose interface keeps the DTO in its signature and passes this map on.
 */
public final class HttpQuery {

    private HttpQuery() {
    }

    /** A date, an enum or a UUID as the port runtime puts it into a path or a query: its JSON text. Null stays null. */
    public static String text(Object value) {
        return value == null ? null : HttpCodecs.text(value);
    }

    public static MultiValueMap<String, String> of(Object... sources) {
        MultiValueMap<String, String> query = new LinkedMultiValueMap<String, String>();
        if (sources == null) return query;
        for (Object source : sources) {
            if (source == null) continue;
            // A nested object has no query form the runtime ever gave it: it stays out.
            HttpCodecs.addQueryParams(query, source, true);
        }
        return query;
    }
}
