package io.elasticore.springboot3.graphql;

import graphql.GraphQLError;
import graphql.schema.DataFetchingEnvironment;
import io.elasticore.springboot3.http.PortCallException;
import io.elasticore.springboot3.security.ForbiddenException;
import io.elasticore.springboot3.security.NotSignedInException;
import io.elasticore.springboot3.validation.BadRequestException;
import io.elasticore.springboot3.validation.ConflictException;
import io.elasticore.springboot3.validation.InvariantViolationException;
import io.elasticore.springboot3.validation.NotFoundException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.constraints.NotNull;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Each refusal of the generated services, as the GraphQL error the REST status stands for. */
class GraphQlErrorsTest {

    private final GraphQlErrors errors = new GraphQlErrors();
    private final DataFetchingEnvironment env = Mockito.mock(DataFetchingEnvironment.class, Mockito.RETURNS_DEEP_STUBS);

    private GraphQLError resolve(Throwable ex) {
        return errors.resolveToSingleError(ex, env);
    }

    @Test
    void eachRefusalHasItsStatus() {
        assertThat(resolve(new ForbiddenException("member.read", "not yours")).getExtensions())
                .containsEntry("status", 403)
                .containsEntry("code", "member.read");
        assertThat(resolve(new NotSignedInException("sign in")).getErrorType().toString())
                .isEqualTo("UNAUTHORIZED");
        assertThat(resolve(new BadRequestException("bad")).getExtensions()).containsEntry("status", 400);
        assertThat(resolve(new DuplicateKeyException("taken")).getErrorType().toString())
                .isEqualTo("CONFLICT");
        assertThat(resolve(new PortCallException("down")).getExtensions()).containsEntry("status", 502);
    }

    @Test
    void anInvariantIsAConflictANotFoundOrUnprocessable() {
        assertThat(resolve(new InvariantViolationException("state.ship", "cannot ship"))
                        .getExtensions())
                .containsEntry("status", 409);
        assertThat(resolve(new InvariantViolationException("reference.customer", "no customer"))
                        .getExtensions())
                .containsEntry("status", 404);
        assertThat(resolve(new InvariantViolationException("price.positive", "a price"))
                        .getExtensions())
                .containsEntry("status", 422);
        assertThat(resolve(new InvariantViolationException("no code"))
                        .getErrorType()
                        .toString())
                .isEqualTo("UNPROCESSABLE");
    }

    static class Form {
        @NotNull
        String name;
    }

    @Test
    void aBrokenConstraintSaysWhichProperty() {
        var violations =
                Validation.buildDefaultValidatorFactory().getValidator().validate(new Form());
        GraphQLError e = resolve(new ConstraintViolationException("invalid", violations));

        assertThat(e.getErrorType().toString()).isEqualTo("BAD_REQUEST");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list =
                (List<Map<String, Object>>) e.getExtensions().get("errors");
        assertThat(list).hasSize(1);
        assertThat(list.get(0)).containsEntry("field", "name");
    }

    /**
     * What the database or MongoDB refused names its SQL, index and the value that broke
     * it - an email, say. The error says the kind of refusal and nothing of that.
     */
    @Test
    void aStoreRefusalNamesNoValue() {
        DataIntegrityViolationException sql = new DataIntegrityViolationException(
                "could not execute statement [Unique index or primary key violation: \"PUBLIC.UK_EMAIL ON"
                        + " PUBLIC.CUSTOMER(EMAIL) VALUES ( /* 1 */ 'kim@a.com' )\"; SQL statement: insert into"
                        + " customer (email) values (?)]",
                new java.sql.SQLIntegrityConstraintViolationException("Unique index violation 'kim@a.com'", "23505"));
        GraphQLError e = resolve(sql);
        assertThat(e.getErrorType().toString()).isEqualTo("CONFLICT");
        assertThat(e.getExtensions()).containsEntry("status", 409).containsEntry("code", "unique");
        assertThat(e.getMessage()).isEqualTo("A unique value is already taken.");

        DuplicateKeyException mongo = new DuplicateKeyException(
                "Write operation error on server localhost:27017. Write error: WriteError{code=11000, message='E11000"
                        + " duplicate key error collection: club.member index: email dup key: { email: \"kim@a.com\" }'}",
                new IllegalStateException("E11000 duplicate key error ... kim@a.com"));
        assertThat(resolve(mongo).getMessage()).isEqualTo("A unique value is already taken.");
        assertThat(resolve(mongo).getExtensions()).containsEntry("code", "unique");

        DataIntegrityViolationException referenced = new DataIntegrityViolationException(
                "could not execute statement [FK_ORDER_CUSTOMER: PUBLIC.ORDERS FOREIGN KEY(CUSTOMER_ID) (CAST(7 AS BIGINT))]",
                new java.sql.SQLIntegrityConstraintViolationException("Referential integrity 7", "23503"));
        assertThat(resolve(referenced).getMessage()).doesNotContain("FK_ORDER").doesNotContain("7");
        assertThat(resolve(referenced).getExtensions())
                .containsEntry("code", "referenced")
                .containsEntry("status", 409);

        // MyBatis: Spring's JDBC translator's DuplicateKeyException, the SQL its cause.
        DuplicateKeyException mybatis = new DuplicateKeyException(
                "### Error updating database. Cause: Duplicate entry 'kim@a.com' for key 'uk_email' ### SQL: INSERT INTO"
                        + " member (email) VALUES (?)",
                new java.sql.SQLIntegrityConstraintViolationException("Duplicate entry 'kim@a.com'", "23000", 1062));
        assertThat(resolve(mybatis).getMessage()).isEqualTo("A unique value is already taken.");
        assertThat(resolve(mybatis).getExtensions()).containsEntry("code", "unique");

        // A stale version: the ORM's text names the entity and its key.
        org.springframework.dao.OptimisticLockingFailureException stale =
                new org.springframework.dao.OptimisticLockingFailureException("Row was updated or deleted by another"
                        + " transaction (or unsaved-value mapping was incorrect): [io.acme.shop.Customer#5]");
        assertThat(resolve(stale).getMessage())
                .isEqualTo("The row was changed after it was read. Read it again and resend.");
        assertThat(resolve(stale).getExtensions())
                .containsEntry("code", "stale")
                .containsEntry("status", 409);

        // A driver without a SQL state (MongoDB's write error, say): the kind it may be, and no text.
        assertThat(resolve(new DataIntegrityViolationException("Write error ... 'kim@a.com'"))
                        .getExtensions())
                .containsEntry("code", "conflict");
    }

    private Object kindOf(String state, int code, String message) {
        return resolve(new DataIntegrityViolationException(
                        "SQL [insert ...]; " + message, new java.sql.SQLException(message, state, code)))
                .getExtensions()
                .get("code");
    }

    /** Read from the SQLSTATE - or, where a database says only 23000, its own code - as the REST errors read it. */
    @Test
    void eachDatabaseSaysWhichKind() {
        assertThat(kindOf("23502", 0, "NULL not allowed")).isEqualTo("required");
        assertThat(kindOf("23505", 0, "duplicate")).isEqualTo("unique");
        assertThat(kindOf("23503", 0, "fk")).isEqualTo("referenced");
        assertThat(kindOf("23506", 0, "parent missing")).isEqualTo("referenced");
        assertThat(kindOf("23513", 0, "check")).isEqualTo("check");
        assertThat(kindOf("23514", 0, "check")).isEqualTo("check");
        assertThat(kindOf("HY000", 3819, "Check constraint violated")).isEqualTo("check");
        assertThat(kindOf("23000", 1048, "Column cannot be null")).isEqualTo("required");
        assertThat(kindOf("23000", 1400, "cannot insert NULL")).isEqualTo("required");
        assertThat(kindOf("23000", 515, "Cannot insert the value NULL")).isEqualTo("required");
        assertThat(kindOf("23000", 1062, "Duplicate entry")).isEqualTo("unique");
        assertThat(kindOf("23000", 1, "unique constraint violated")).isEqualTo("unique");
        assertThat(kindOf("23000", 2627, "Violation of UNIQUE KEY")).isEqualTo("unique");
        assertThat(kindOf("23000", 2601, "Cannot insert duplicate key row")).isEqualTo("unique");
        assertThat(kindOf("23000", 2290, "check constraint violated")).isEqualTo("check");
        assertThat(kindOf("23000", 547, "The INSERT statement conflicted with the CHECK constraint"))
                .isEqualTo("check");
        assertThat(kindOf("23000", 547, "The INSERT statement conflicted with the FOREIGN KEY constraint"))
                .isEqualTo("referenced");
        assertThat(kindOf("23000", 1451, "Cannot delete a parent row")).isEqualTo("referenced");
        assertThat(kindOf("23000", 2292, "child record found")).isEqualTo("referenced");
        assertThat(kindOf("23000", 9999, "something else")).isEqualTo("conflict");
        assertThat(kindOf("42000", 0, "syntax")).isEqualTo("conflict");
        // The sentence goes with the kind.
        assertThat(resolve(new DataIntegrityViolationException(
                                "x", new java.sql.SQLException("NULL not allowed for EMAIL", "23502")))
                        .getMessage())
                .isEqualTo("A required value is missing.");
        assertThat(resolve(new DataIntegrityViolationException(
                                "x", new java.sql.SQLException("CHECK (PRICE > 0) 'x'", "23514")))
                        .getMessage())
                .isEqualTo("A value is outside what the column allows.");
    }

    /** The service's own refusal of a taken identifier says so, as it always did. */
    @Test
    void theServicesOwnDuplicateKeepsItsMessage() {
        GraphQLError e = resolve(new DuplicateKeyException("Customer 5 already exists; update it instead"));
        assertThat(e.getMessage()).isEqualTo("Customer 5 already exists; update it instead");
        assertThat(e.getExtensions()).containsEntry("code", "already-exists");
    }

    private void isAnswered(Throwable ex, String type, int status, String code) {
        GraphQLError e = resolve(ex);
        assertThat(e.getErrorType().toString()).isEqualTo(type);
        assertThat(e.getExtensions()).containsEntry("status", status).containsEntry("code", code);
    }

    /** The code the generated ApiErrors gives a refusal that names none of its own (apiErrors.tmpl). */
    @Test
    void aRefusalWithoutACodeHasTheRestApis() {
        isAnswered(new jakarta.persistence.EntityNotFoundException("no row"), "NOT_FOUND", 404, "not-found");
        isAnswered(new NotFoundException("no row"), "NOT_FOUND", 404, "not-found");
        isAnswered(new ForbiddenException("not yours"), "FORBIDDEN", 403, "forbidden");
        isAnswered(new NotSignedInException("sign in"), "UNAUTHORIZED", 401, "not-signed-in");
        isAnswered(new BadRequestException("bad"), "BAD_REQUEST", 400, "bad-request");
        isAnswered(new ConstraintViolationException("x", null), "BAD_REQUEST", 400, "invalid");
        isAnswered(new ConflictException("nothing left"), "CONFLICT", 409, "conflict");
        isAnswered(new InvariantViolationException("no code"), "UNPROCESSABLE", 422, "refused");
        isAnswered(new PortCallException("down"), "BAD_GATEWAY", 502, "upstream");
        isAnswered(new ConflictException("loan.none", "nothing left"), "CONFLICT", 409, "loan.none");
        isAnswered(new InvariantViolationException("state.x", "no"), "CONFLICT", 409, "state.x");
        isAnswered(new InvariantViolationException("reference.x", "no"), "NOT_FOUND", 404, "reference.x");
    }

    /** What is wrong with the request is 400 there and here; what the stored rows refuse is 409. */
    @Test
    void aMissingOrRefusedValueIsTheRequestsFault() {
        isAnswered(
                new DataIntegrityViolationException("x", new java.sql.SQLException("NULL not allowed", "23502")),
                "BAD_REQUEST",
                400,
                "required");
        isAnswered(
                new DataIntegrityViolationException("x", new java.sql.SQLException("CHECK (PRICE > 0)", "23514")),
                "BAD_REQUEST",
                400,
                "check");
        isAnswered(
                new DataIntegrityViolationException("x", new java.sql.SQLException("taken", "23505")),
                "CONFLICT",
                409,
                "unique");
    }

    /** The reason alone: a ResponseStatusException's message is '502 BAD_GATEWAY "..."'. */
    @Test
    void aFailedCallSaysItsReason() {
        assertThat(resolve(new PortCallException("The carrier does not answer."))
                        .getMessage())
                .isEqualTo("The carrier does not answer.");
        assertThat(resolve(new PortCallException((String) null)).getMessage()).isEqualTo("BAD_GATEWAY");
    }

    /** By the domains' bundles, as REST says it: sample-messages_ko and crm-messages_ko here. */
    @Test
    void aRefusalIsSaidInTheRequestsLanguage() {
        LocaleContextHolder.setLocale(Locale.KOREAN);
        try {
            assertThat(resolve(new ConflictException("deal.closed", "The deal is closed."))
                            .getMessage())
                    .startsWith("닫힌 거래는");
            assertThat(resolve(new InvariantViolationException(
                                    "state.Order.status.ship", "cannot ship", "PLACED", "PAID"))
                            .getMessage())
                    .isEqualTo("주문 상태가 PLACED이면 배송할 수 없습니다 (PAID)");
            var violations =
                    Validation.buildDefaultValidatorFactory().getValidator().validate(new Form());
            GraphQLError e = resolve(new ConstraintViolationException("invalid", violations));
            assertThat(e.getMessage()).isEqualTo("name: 널이어서는 안됩니다");
            assertThat(e.getExtensions().get("errors").toString()).contains("code=NotNull", "널이어서는 안됩니다");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    void anythingElseIsLeftToTheNextResolver() {
        assertThat(resolve(new IllegalStateException("boom"))).isNull();
    }

    @Test
    void aRefusalWithoutAMessageIsNamedByItsKind() {
        assertThat(resolve(new BadRequestException(null)).getMessage()).isEqualTo("BAD_REQUEST");
    }

    @Test
    void theConfigurationTurnsFieldBindingOn() throws Exception {
        org.springframework.graphql.data.method.annotation.support.AnnotatedControllerConfigurer configurer =
                new org.springframework.graphql.data.method.annotation.support.AnnotatedControllerConfigurer();
        Object same = ElastiCoreGraphQlConfiguration.elastiCoreGraphQlFieldBinding()
                .postProcessBeforeInitialization(configurer, "annotatedControllerConfigurer");
        assertThat(same).isSameAs(configurer);
        java.lang.reflect.Method read = null;
        for (Class<?> c = configurer.getClass(); c != null && read == null; c = c.getSuperclass()) {
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (m.getName().equals("isFallBackOnDirectFieldAccess")) read = m;
            }
        }
        assertThat(read).isNotNull();
        read.setAccessible(true);
        assertThat(read.invoke(configurer)).isEqualTo(true);
        // Any other bean is passed through.
        Object other = new Object();
        assertThat(ElastiCoreGraphQlConfiguration.elastiCoreGraphQlFieldBinding()
                        .postProcessBeforeInitialization(other, "other"))
                .isSameAs(other);
        // And a configurer without the switch is left as it is.
        ElastiCoreGraphQlConfiguration.fallBackOnFields(new Object());
    }
}
