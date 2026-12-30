package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.entity.grouped.GbCustomer;
import java.util.Collections;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;

/**
 * An UpdateSpec or DeleteSpec without a condition is refused, and so is one whose conditions were all left out: an
 * optional search value that did not come (where(op, value, true)) is no condition, and the whole table went.
 */
@DisplayName("UpdateSpec and DeleteSpec: the whole table only by whereAll()")
class WholeTableGuardTest {

    private static final FieldInfo<GbCustomer> ID =
            new FieldInfo<>(GbCustomer.class, "id", Long.class, Long.class, null);
    private static final FieldInfo<GbCustomer> GRADE =
            new FieldInfo<>(GbCustomer.class, "grade", String.class, String.class, null);

    private static final Specification<GbCustomer> LEFT_OUT = GRADE.where(Op.EQ, null, true);
    private static final Specification<GbCustomer> VIP = GRADE.where(Op.EQ, "VIP", true);

    private EntityDatabase database;

    @BeforeEach
    void threeCustomers() {
        database = new EntityDatabase("whole-table-guard", "io.elasticore.springboot3.entity.grouped");
        database.persist(customer(1L, "VIP"), customer(2L, "STD"), customer(3L, "STD"));
    }

    @AfterEach
    void close() {
        database.close();
    }

    private static GbCustomer customer(Long id, String grade) {
        GbCustomer c = new GbCustomer();
        c.id = id;
        c.grade = grade;
        return c;
    }

    private long rows(String grade) {
        return database.read(em -> em.createQuery("select count(c) from GbCustomer c where c.grade = :g", Long.class)
                .setParameter("g", grade)
                .getSingleResult());
    }

    private static DeleteSpec<GbCustomer> delete() {
        return new DeleteSpec<>(GbCustomer.class);
    }

    private static UpdateSpec<GbCustomer> update() {
        return new UpdateSpec<>(GbCustomer.class).set(GRADE, "NEW");
    }

    private void refused(Specification<GbCustomer> condition) {
        assertThatThrownBy(() -> database.write(em -> delete().where(condition).execute(em)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("whereAll()");
        assertThatThrownBy(() -> database.write(em -> update().where(condition).execute(em)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("whereAll()");
        assertThat(rows("VIP") + rows("STD")).isEqualTo(3);
    }

    @Test
    @DisplayName("conditions that were all left out are none")
    void leftOutConditionsAreNone() {
        refused(LEFT_OUT);
        refused(GRADE.where(Op.LIKE, "  ", true));
        refused(ID.where(Op.IN, Collections.emptyList(), true));
        refused((root, query, cb) -> null);
    }

    @Test
    @DisplayName("nor are they one when they were put together before")
    void puttingThemTogetherMakesNone() {
        refused(LEFT_OUT.and(ID.where(Op.EQ, null, true)));
        refused(VIP.or(LEFT_OUT));
        refused(LEFT_OUT.or(VIP).and(LEFT_OUT));
    }

    @Test
    @DisplayName("one condition that stands is enough, beside those left out")
    void oneConditionThatStands() {
        assertThat(database.<Integer>write(em -> delete().where(LEFT_OUT, VIP).execute(em)))
                .isEqualTo(1);
        assertThat(database.<Integer>write(
                        em -> update().where(LEFT_OUT.and(ID.where(Op.EQ, 2L))).execute(em)))
                .isEqualTo(1);
        assertThat(database.<Integer>write(
                        em -> update().where(VIP.or(ID.where(Op.EQ, 2L))).execute(em)))
                .isEqualTo(1);
        assertThat(rows("STD")).isEqualTo(1);
    }

    @Test
    @DisplayName("a condition that takes no value stands without one")
    void isNullStands() {
        assertThat(database.<Integer>write(em ->
                        delete().where(GRADE.where(Op.IS_NULL, null, true)).execute(em)))
                .isZero();
        assertThat(database.<Integer>write(
                        em -> delete().where(Specification.not(VIP)).execute(em)))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("whereAll() takes every row, with a condition left out beside it")
    void whereAllTakesEveryRow() {
        assertThat(database.<Integer>write(
                        em -> update().where(LEFT_OUT).whereAll().execute(em)))
                .isEqualTo(3);
        assertThat(database.<Integer>write(em -> delete().whereAll().execute(em)))
                .isEqualTo(3);
    }

    /** What a customer DTO has of the one above it. */
    static class GradeDto {
        static final String KIND = "customer";
        String grade = "GOLD";
    }

    static class CustomerDto extends GradeDto {
        String ofNoColumn = "x";
    }

    @Test
    @DisplayName("setFromDTO sets the fields the DTO inherits")
    void theInheritedFieldsAreSet() {
        assertThat(database.<Integer>write(em -> new UpdateSpec<>(GbCustomer.class)
                        .setFromDTO(new CustomerDto())
                        .where(VIP)
                        .execute(em)))
                .isEqualTo(1);
        assertThat(rows("GOLD")).isEqualTo(1);
    }

    @Test
    @DisplayName("count(em) previews the rows without the guard")
    void countPreviews() {
        assertThat(database.<Long>read(em -> delete().where(LEFT_OUT).count(em)))
                .isEqualTo(3L);
    }
}
