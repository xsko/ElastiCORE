package io.elasticore.springboot3.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A value object an update brings: checked whole, and nothing else of what holds it. */
@DisplayName("BeanValidation.validateHeld: every constraint on the value a property holds")
class HeldValueValidationTest {

    static class Pin {
        @NotNull
        String ext;
    }

    static class Spot {
        @NotNull
        @Size(max = 3)
        String lot;

        String city;

        @Valid
        Pin pin;
    }

    static class Sale {
        @NotNull
        String name;

        @NotNull
        @Valid
        Spot home;

        @Valid
        Spot homeToo;
    }

    private static List<String> refused(Sale sale, String property) {
        try {
            BeanValidation.validateHeld(sale, property);
            return List.of();
        } catch (ConstraintViolationException e) {
            return e.getConstraintViolations().stream()
                    .map(v -> v.getPropertyPath().toString())
                    .sorted()
                    .toList();
        }
    }

    private static Spot spot(String lot, Pin pin) {
        Spot spot = new Spot();
        spot.lot = lot;
        spot.pin = pin;
        return spot;
    }

    @Test
    void aPartIsNamedFromTheHolder() {
        Sale sale = new Sale();
        sale.home = spot(null, new Pin());
        assertThat(refused(sale, "home")).containsExactly("home.lot", "home.pin.ext");
        sale.home = spot("long", null);
        assertThat(refused(sale, "home")).containsExactly("home.lot");
    }

    @Test
    void theHolderAndItsOtherValuesAreNotAsked() {
        Sale sale = new Sale();
        sale.home = spot("L1", null);
        sale.homeToo = spot(null, null);
        assertThat(refused(sale, "home")).isEmpty();
        assertThat(refused(sale, "homeToo")).containsExactly("homeToo.lot");
    }

    @Test
    void aValueThatIsNotSentIsNoneToCheck() {
        assertThat(refused(new Sale(), "home")).isEmpty();
        assertThatCode(() -> BeanValidation.validateHeld(null, "home")).doesNotThrowAnyException();
    }
}
