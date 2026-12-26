package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.elasticore.springboot3.mybatis.ConvertedEnumTypeHandler;
import jakarta.persistence.AttributeConverter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import org.apache.ibatis.type.JdbcType;
import org.junit.jupiter.api.Test;

/** A column's value as the code of a constant: a driver answers a number in its own width, and Oracle 1 for true. */
class EnumCodesTest {

    public enum Rate {
        LOW(new BigDecimal("1.5")),
        HIGH(new BigDecimal("2.25"));

        final BigDecimal code;

        Rate(BigDecimal code) {
            this.code = code;
        }

        public static class EntityConverter implements AttributeConverter<Rate, BigDecimal> {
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

    private static PreparedStatement on(String database) throws SQLException {
        PreparedStatement ps = mock(PreparedStatement.class, RETURNS_DEEP_STUBS);
        when(ps.getConnection().getMetaData().getDatabaseProductName()).thenReturn(database);
        return ps;
    }

    /** PostgreSQL takes a value without a type as the column's, whether that is a text or a number. */
    @Test
    void aCodeAndNoneFitATextAndANumberColumn() throws SQLException {
        PreparedStatement postgres = on("PostgreSQL");
        new ConvertedEnumTypeHandler<>(Rate.class).setParameter(postgres, 1, Rate.HIGH, JdbcType.VARCHAR);
        new ConvertedEnumTypeHandler<>(Rate.class).setParameter(postgres, 2, null, JdbcType.VARCHAR);
        new ConvertedEnumTypeHandler<>(Plain.class).setParameter(postgres, 3, Plain.A, JdbcType.VARCHAR);
        new ConvertedEnumTypeHandler<>(Plain.class).setParameter(postgres, 4, null, JdbcType.VARCHAR);
        verify(postgres).setObject(1, "2.25", Types.OTHER);
        verify(postgres).setNull(2, Types.OTHER);
        verify(postgres).setString(3, "A");
        verify(postgres).setNull(4, Types.VARCHAR);

        PreparedStatement oracle = on("Oracle");
        new ConvertedEnumTypeHandler<>(Rate.class).setParameter(oracle, 1, Rate.HIGH, JdbcType.VARCHAR);
        new ConvertedEnumTypeHandler<>(Rate.class).setParameter(oracle, 2, null, JdbcType.VARCHAR);
        verify(oracle).setString(1, "2.25");
        verify(oracle).setNull(2, Types.VARCHAR);
    }
}
