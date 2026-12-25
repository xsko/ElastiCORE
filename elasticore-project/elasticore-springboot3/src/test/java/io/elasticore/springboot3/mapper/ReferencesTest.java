package io.elasticore.springboot3.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.elasticore.springboot3.validation.BadRequestException;
import io.elasticore.springboot3.validation.InvariantViolationException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

class ReferencesTest {

    @Test
    void allNameARowAndNoneLeavesIt() {
        assertThat(References.named("line", "lineRoom", 0, "lineCode", "a")).isTrue();
        assertThat(References.named("line", "lineRoom", null, "lineCode", null)).isFalse();
        // A form sends an empty text for what was not filled in.
        assertThat(References.named("line", "lineRoom", null, "lineCode", "")).isFalse();
    }

    @Test
    void someAreRefusedWithThoseMissing() {
        assertThatThrownBy(() -> References.named("line", "lineRoom", null, "lineSeq", 3, "lineCode", ""))
                .isInstanceOfSatisfying(BadRequestException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("reference-incomplete");
                    assertThat(e.getMessage()).endsWith("missing: lineRoom, lineCode");
                    assertThat(e.getArgs()).containsExactly("line", "lineRoom, lineCode");
                });
    }

    @Test
    void theRowIsReadOrNotFound() {
        EntityManager em = mock(EntityManager.class);
        when(em.find(String.class, "1,2")).thenReturn("the row");
        assertThat(References.row(em, String.class, "1,2", "Note.line", 1, 2)).isEqualTo("the row");
        assertThatThrownBy(() -> References.row(em, String.class, "1,3", "Note.line", 1, 3))
                .isInstanceOfSatisfying(InvariantViolationException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("reference.Note.line");
                    assertThat(e.getMessage()).isEqualTo("String 1, 3 does not exist");
                });
    }
}
