package io.elasticore.springboot3.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.annotation.JsonView;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** An update's entries: checked for what they send in a list matched by key, whole in any other. */
@DisplayName("BeanValidation.validatePresent: the entries of a list matched by key are partial updates too")
class MembersByKeyValidationTest {

    static class Split {
        @NotNull
        String name;

        @Min(1)
        Integer amount;
    }

    static class Line {
        @NotNull
        Integer quantity;

        @Min(1)
        Integer pack;

        @MembersByKey
        List<Split> splits;
    }

    static class Order {
        @NotNull
        String no;

        @MembersByKey
        List<Line> lines;

        List<Line> copies;
    }

    interface Views {
        interface Create {}

        interface Update {}
    }

    /** One a create gives its pin, and no update reads it. */
    static class Gate {
        @NotNull
        String name;

        @NotNull
        @Size(max = 3)
        @JsonView(Views.Create.class)
        String pin;

        @Valid
        List<Gate> inner;
    }

    private static Gate gate(String name, String pin) {
        Gate gate = new Gate();
        gate.name = name;
        gate.pin = pin;
        return gate;
    }

    private static List<String> refused(Gate gate, Class<?> view) {
        try {
            BeanValidation.validate(gate, view);
            return List.of();
        } catch (ConstraintViolationException e) {
            return e.getConstraintViolations().stream()
                    .map(v -> v.getPropertyPath().toString())
                    .sorted()
                    .toList();
        }
    }

    @Test
    void aFullUpdateIsNotRefusedForWhatItsViewLeavesOut() {
        Gate gate = gate("n", null);
        gate.inner = List.of(gate("i", null));
        assertThat(refused(gate, Views.Update.class)).isEmpty();
        assertThat(refused(gate, Views.Create.class)).containsExactly("inner[0].pin", "pin");
        // The rest is asked for as ever, and so is a value that is there.
        gate.inner = List.of(gate(null, "long"));
        assertThat(refused(gate, Views.Update.class)).containsExactly("inner[0].name", "inner[0].pin");
        assertThat(refused(gate(null, null), Views.Update.class)).containsExactly("name");
        BeanValidation.validate(null, Views.Update.class);
    }

    private static Line line(Integer quantity, Integer pack) {
        Line line = new Line();
        line.quantity = quantity;
        line.pack = pack;
        return line;
    }

    @Test
    void aRequiredValueLeftOutIsNotAskedOfAnEntryMatchedByKey() {
        Order order = new Order();
        order.lines = Arrays.asList(line(null, 2), null);
        BeanValidation.validatePresent(order);
    }

    @Test
    void whatSuchAnEntrySendsIsChecked() {
        Order order = new Order();
        order.lines = List.of(line(null, 0));
        assertThatThrownBy(() -> BeanValidation.validatePresent(order))
                .isInstanceOfSatisfying(
                        ConstraintViolationException.class, refused -> assertThat(refused.getConstraintViolations())
                                .extracting(v -> v.getPropertyPath().toString())
                                .containsExactly("pack"));
    }

    @Test
    void soIsAMemberOfAMember() {
        Order order = new Order();
        Line line = line(null, null);
        Split split = new Split();
        line.splits = List.of(split);
        order.lines = List.of(line);
        BeanValidation.validatePresent(order);
        split.amount = 0;
        assertThatThrownBy(() -> BeanValidation.validatePresent(order))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void anEntryOfAnyOtherListIsCheckedWhole() {
        Order order = new Order();
        order.copies = List.of(line(null, 2));
        assertThatThrownBy(() -> BeanValidation.validatePresent(order))
                .isInstanceOfSatisfying(
                        ConstraintViolationException.class, refused -> assertThat(refused.getConstraintViolations())
                                .extracting(v -> v.getPropertyPath().toString())
                                .containsExactly("quantity"));
    }
}
