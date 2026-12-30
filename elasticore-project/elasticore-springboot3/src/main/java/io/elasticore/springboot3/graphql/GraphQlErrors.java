package io.elasticore.springboot3.graphql;

import graphql.ErrorClassification;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import io.elasticore.springboot3.validation.ErrorMessages;
import io.elasticore.springboot3.validation.InvariantViolationException;
import org.springframework.context.MessageSource;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What a GraphQL operation answers when the service refuses it - the same
 * refusals the generated REST API answers with a status, as a GraphQL error
 * with that status and the refusal's code in its extensions:
 *
 * <pre>
 *   NotFoundException, EntityNotFoundException   NOT_FOUND     404  not-found
 *   ForbiddenException                           FORBIDDEN     403  forbidden
 *   NotSignedInException                         UNAUTHORIZED  401  not-signed-in
 *   BadRequestException                          BAD_REQUEST   400  bad-request
 *   ConstraintViolationException                 BAD_REQUEST   400  invalid
 *   PropertyReferenceException                   BAD_REQUEST   400  no-such-property
 *   ConflictException                            CONFLICT      409  conflict
 *   DuplicateKeyException of the service         CONFLICT      409  already-exists
 *   InvariantViolationException  state.*         CONFLICT      409  state
 *                                reference.*     NOT_FOUND     404  not-found
 *                                any other       UNPROCESSABLE 422  refused
 *   PortCallException                            BAD_GATEWAY   502  upstream
 *   the store's: required, check                 BAD_REQUEST   400
 *                unique, referenced, conflict,
 *                stale                           CONFLICT      409
 * </pre>
 *
 * A refusal thrown with a code of its own has that one, and is said in the
 * request's language by it ({@link ErrorMessages}).
 *
 * A refusal of the store - a unique value taken, a row still referenced, a stale
 * version - says its kind and never the driver's text, which names the SQL, the
 * index and the value.
 *
 * Anything else is left to the next resolver, and in the end to Spring for
 * GraphQL's own INTERNAL_ERROR, which does not show the exception's message.
 * Classes an application may not have (Spring's data access exceptions, Bean
 * Validation) are recognised by name, so the resolver loads where they are
 * missing.
 */
public class GraphQlErrors extends DataFetcherExceptionResolverAdapter {

    /** The classifications GraphQL's own ErrorType has no word for. */
    public enum Classification implements ErrorClassification {
        CONFLICT,
        UNPROCESSABLE,
        BAD_GATEWAY
    }

    private final ErrorMessages messages;

    public GraphQlErrors() {
        this(null);
    }

    /** @param application the application's MessageSource, or null */
    public GraphQlErrors(MessageSource application) {
        this.messages = ErrorMessages.ofDomains(application);
        // The request's language is kept with the thread it came in on.
        setThreadLocalContextAware(true);
    }

    @Override
    protected GraphQLError resolveToSingleError(Throwable ex, DataFetchingEnvironment env) {
        String store = storeRefusalOf(ex);
        Refusal r = store != null ? storeRefusal(store) : refusalOf(ex);
        if (r == null) return null;
        Map<String, Object> extensions = new LinkedHashMap<>();
        String own = store != null ? null : codeOf(ex);
        extensions.put("code", own != null ? own : r.code);
        extensions.put("status", r.status);
        List<Map<String, Object>> violations = violationsOf(ex);
        if (!violations.isEmpty()) extensions.put("errors", violations);
        String message;
        if (store != null) {
            message = messages.text("error." + store, STORE_SAYS.get(store));
        } else if (!violations.isEmpty()) {
            message = violations.stream()
                    .map(v -> v.get("field") + ": " + v.get("message"))
                    .collect(Collectors.joining("; "));
        } else {
            message = messages.text(own, saidBy(ex), argsOf(ex));
        }
        return GraphqlErrorBuilder.newError(env)
                .errorType(r.classification)
                .message(message != null ? message : r.classification.toString())
                .extensions(extensions)
                .build();
    }

    /** What a refusal of the store says instead of its own text: the same sentences the REST API answers. */
    private static final Map<String, String> STORE_SAYS = Map.of(
            "unique", "A unique value is already taken.",
            "referenced", "The row is still referenced by another, or refers to one that does not exist.",
            "required", "A required value is missing.",
            "check", "A value is outside what the column allows.",
            "conflict", "A unique value is already taken, or the row is still referenced by another.",
            "stale", "The row was changed after it was read. Read it again and resend.");

    /**
     * The kind of a refusal the database, MongoDB or the ORM made - unique,
     * referenced, required, check, conflict or stale - or null for one the services or the application made. Its own text
     * names the SQL statement, the index, the row and the value that broke it (an
     * email, say): not the client's business, so only the kind is said. A
     * DuplicateKeyException without a cause is the service's own (a create named a
     * taken identifier) and keeps its message.
     */
    private static String storeRefusalOf(Throwable ex) {
        if (is(ex, "org.springframework.dao.OptimisticLockingFailureException")) return "stale";
        if (is(ex, "org.springframework.dao.DuplicateKeyException")) {
            if (ex.getCause() == null) return null;
            String kind = integrityKind(ex);
            return "conflict".equals(kind) ? "unique" : kind;
        }
        if (!is(ex, "org.springframework.dao.DataIntegrityViolationException")) return null;
        return integrityKind(ex);
    }

    /**
     * The kind of integrity rule, as the generated REST errors read it: from the
     * SQLSTATE every database reports (23502 not null, 23505 unique, 23503 foreign
     * key; H2 23506) - or, where a database says only 23000, from its own error
     * code. "conflict" where it says neither (MongoDB, a driver without a state).
     */
    // Identity on purpose: a cause that is its own cause ends the walk.
    @SuppressWarnings("ReferenceEquality")
    private static String integrityKind(Throwable ex) {
        for (Throwable t = ex; t != null && t.getCause() != t; t = t.getCause()) {
            if (!(t instanceof java.sql.SQLException sql)) continue;
            String state = sql.getSQLState();
            int code = sql.getErrorCode();
            if ("23502".equals(state)) return "required";
            if ("23505".equals(state)) return "unique";
            if ("23503".equals(state) || "23506".equals(state)) return "referenced";
            if ("23513".equals(state) || "23514".equals(state) || code == 3819) return "check";
            if ("23000".equals(state)) {
                if (code == 1048 || code == 1400 || code == 515) return "required";
                if (code == 1062 || code == 1 || code == 2627 || code == 2601) return "unique";
                if (code == 2290 || (code == 547 && isCheck(sql.getMessage()))) return "check";
                if (code == 1451 || code == 1452 || code == 2291 || code == 2292 || code == 547) return "referenced";
            }
        }
        return "conflict";
    }

    /** SQL Server says 547 for a FOREIGN KEY and a CHECK alike; its message names which (in any language). */
    private static boolean isCheck(String message) {
        return message != null
                && java.util.regex.Pattern.compile("(^|\\s)CHECK\\s")
                        .matcher(message)
                        .find();
    }

    /** What a refusal is answered with; the code where the exception carries none of its own. */
    private record Refusal(ErrorClassification classification, int status, String code) {}

    /** A value missing or outside what the column allows is the request's fault; the rest conflicts with what is stored. */
    private static Refusal storeRefusal(String kind) {
        return "required".equals(kind) || "check".equals(kind)
                ? new Refusal(ErrorType.BAD_REQUEST, 400, kind)
                : new Refusal(Classification.CONFLICT, 409, kind);
    }

    /** The refusal an exception is, or null for one the generated services do not raise. */
    private static Refusal refusalOf(Throwable ex) {
        if (ex instanceof InvariantViolationException invariant) {
            String code = invariant.getCode();
            if (code != null && code.startsWith("state.")) return new Refusal(Classification.CONFLICT, 409, "state");
            if (code != null && code.startsWith("reference."))
                return new Refusal(ErrorType.NOT_FOUND, 404, "not-found");
            return new Refusal(Classification.UNPROCESSABLE, 422, "refused");
        }
        if (is(ex, "jakarta.persistence.EntityNotFoundException"))
            return new Refusal(ErrorType.NOT_FOUND, 404, "not-found");
        if (is(ex, "io.elasticore.springboot3.security.ForbiddenException"))
            return new Refusal(ErrorType.FORBIDDEN, 403, "forbidden");
        if (is(ex, "io.elasticore.springboot3.security.NotSignedInException"))
            return new Refusal(ErrorType.UNAUTHORIZED, 401, "not-signed-in");
        if (is(ex, "io.elasticore.springboot3.validation.BadRequestException"))
            return new Refusal(ErrorType.BAD_REQUEST, 400, "bad-request");
        if (is(ex, "jakarta.validation.ConstraintViolationException"))
            return new Refusal(ErrorType.BAD_REQUEST, 400, "invalid");
        // A sort on a property the entity does not have: Spring Data 3's, and 4's.
        if (is(ex, "org.springframework.data.mapping.PropertyReferenceException")
                || is(ex, "org.springframework.data.core.PropertyReferenceException"))
            return new Refusal(ErrorType.BAD_REQUEST, 400, "no-such-property");
        if (is(ex, "io.elasticore.springboot3.validation.ConflictException"))
            return new Refusal(Classification.CONFLICT, 409, "conflict");
        if (is(ex, "org.springframework.dao.DuplicateKeyException"))
            return new Refusal(Classification.CONFLICT, 409, "already-exists");
        if (is(ex, "io.elasticore.springboot3.http.PortCallException"))
            return new Refusal(Classification.BAD_GATEWAY, 502, "upstream");
        return null;
    }

    private static boolean is(Throwable ex, String className) {
        for (Class<?> c = ex.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals(className)) return true;
        }
        return false;
    }

    /** The code a refusal of this library carries (getCode()), or null. */
    private static String codeOf(Throwable ex) {
        Object code = asked(ex, "getCode");
        return code == null ? null : code.toString();
    }

    /** The values its message is about (getArgs()). */
    private static Object[] argsOf(Throwable ex) {
        return asked(ex, "getArgs") instanceof Object[] args ? args : new Object[0];
    }

    /** What the refusal says: a PortCallException its reason, whose message puts the status before it. */
    private static String saidBy(Throwable ex) {
        if (!is(ex, "io.elasticore.springboot3.http.PortCallException")) return ex.getMessage();
        Object reason = asked(ex, "getReason");
        return reason == null ? null : reason.toString();
    }

    private static Object asked(Throwable ex, String getter) {
        try {
            return ex.getClass().getMethod(getter).invoke(ex);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Each broken constraint of a ConstraintViolationException, as the REST API's fieldErrors say it. */
    private List<Map<String, Object>> violationsOf(Throwable ex) {
        if (!is(ex, "jakarta.validation.ConstraintViolationException")) return List.of();
        return Violations.of(ex, messages);
    }

    /** What names a jakarta.validation type: loaded where one was thrown. */
    private static final class Violations {

        static List<Map<String, Object>> of(Throwable ex, ErrorMessages messages) {
            List<Map<String, Object>> out = new ArrayList<>();
            var broken = ((jakarta.validation.ConstraintViolationException) ex).getConstraintViolations();
            if (broken == null) return out;
            for (jakarta.validation.ConstraintViolation<?> v : broken) out.add(messages.fieldError(v));
            return out;
        }
    }
}
