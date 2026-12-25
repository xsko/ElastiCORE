package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.AttributeConverter;
import java.math.BigDecimal;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

/** A column's value as the code of a constant: a driver answers a number in its own width, and Oracle 1 for true. */
class EnumCodesTest {

    enum Rate {
        LOW(new BigDecimal("1.5")),
        HIGH(new BigDecimal("2.25"));

        final BigDecimal code;

        Rate(BigDecimal code) {
            this.code = code;
        }

        static class EntityConverter implements AttributeConverter<Rate, BigDecimal> {
            @Override
            public BigDecimal convertToDatabaseColumn(Rate e) {
                return e == null ? null : e.code;
            }

            @Override
            public Rate convertToEntityAttribute(BigDecimal val) {
                for (Rate r : values()) if (r.code.compareTo(val) == 0) return r;
                throw new IllegalArgumentException("Unknown Rate code: " + val);
            }
        }
    }

    enum Plain {
        A
    }

    @Test
    void theConstantOfAColumnsValue() {
        assertThat(EnumCodes.has(Rate.class)).isTrue();
        assertThat(EnumCodes.numeric(Rate.class)).isTrue();
        assertThat(EnumCodes.stored(Rate.HIGH)).isEqualTo(new BigDecimal("2.25"));
        assertThat(EnumCodes.constant(Rate.class, new BigDecimal("1.5000"))).isEqualTo(Rate.LOW);
        assertThat(EnumCodes.constant(Rate.class, 2.25d)).isEqualTo(Rate.HIGH);
        assertThat(EnumCodes.constant(Rate.class, "1.50")).isEqualTo(Rate.LOW);
        assertThat(EnumCodes.constant(Rate.class, "LOW")).isNull();
        assertThat(EnumCodes.constant(Rate.class, null)).isNull();
        assertThatThrownBy(() -> EnumCodes.constant(Rate.class, 7)).hasMessageContaining("Unknown Rate code");
        assertThat(EnumCodes.has(Plain.class)).isFalse();
        assertThat(EnumCodes.stored(Plain.A)).isNull();
        assertThat(EnumCodes.constant(Plain.class, "A")).isNull();
    }

    @Test
    void aValueInTheTypeOfTheCode() {
        assertThat(EnumCodes.as(new BigDecimal("7"), Integer.class)).isEqualTo(7);
        assertThat(EnumCodes.as(7, Long.class)).isEqualTo(7L);
        assertThat(EnumCodes.as("7", Short.class)).isEqualTo((short) 7);
        assertThat(EnumCodes.as(7L, Byte.class)).isEqualTo((byte) 7);
        assertThat(EnumCodes.as(7, BigInteger.class)).isEqualTo(BigInteger.valueOf(7));
        assertThat(EnumCodes.as(7, Double.class)).isEqualTo(7d);
        assertThat(EnumCodes.as(7, Float.class)).isEqualTo(7f);
        assertThat(EnumCodes.as(3000000000L, Integer.class)).as("no int").isNull();
        assertThat(EnumCodes.as("x", Integer.class)).isNull();
        assertThat(EnumCodes.as(true, Integer.class)).isNull();
        assertThat(EnumCodes.as(1, Boolean.class)).isEqualTo(true);
        assertThat(EnumCodes.as(new BigDecimal("0"), Boolean.class)).isEqualTo(false);
        assertThat(EnumCodes.as("TRUE", Boolean.class)).isEqualTo(true);
        assertThat(EnumCodes.as("0", Boolean.class)).isEqualTo(false);
        assertThat(EnumCodes.as("Y", Boolean.class)).isNull();
        assertThat(EnumCodes.as("AB ", String.class))
                .as("a CHAR column's blanks")
                .isEqualTo("AB");
        assertThat(EnumCodes.as(7, String.class)).isNull();
        assertThat(EnumCodes.as(7, java.time.LocalDate.class)).isNull();
    }
}
