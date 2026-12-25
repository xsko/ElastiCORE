package io.elasticore.springboot3.entity;

import jakarta.persistence.AttributeConverter;
import org.hibernate.dialect.Dialect;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.type.BasicArrayType;
import org.hibernate.type.BasicType;
import org.hibernate.type.CustomType;
import org.hibernate.type.SqlTypes;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.AbstractClassJavaType;
import org.hibernate.type.descriptor.java.ArrayJavaType;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.descriptor.jdbc.JdbcType;
import org.hibernate.type.descriptor.jdbc.JdbcTypeIndicators;
import org.hibernate.type.spi.TypeConfiguration;
import org.hibernate.type.spi.TypeConfigurationAware;
import org.hibernate.usertype.DynamicParameterizedType;
import org.hibernate.usertype.EnhancedUserType;

import java.io.Serializable;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Properties;

/**
 * Keeps a key that is an enumeration as the enumeration is kept in any other column: by its code.
 *
 * <p>An enumeration declared {@code @db(code)} has an {@code EntityConverter}, and a field of it says
 * {@code @Convert(converter = Metal.EntityConverter.class)}. JPA applies no converter to an {@code @Id}, and Hibernate took
 * the constant's ordinal there without a word. The generated entity names this type on such a key instead; the converter
 * is the enumeration's own, or the class the parameter {@code converter} names.
 *
 * <p>Hibernate asks more of a key's type than of another column's, and PostgreSQL shows it where H2 does not. It loads
 * several rows by an array of their keys: without {@link EnhancedUserType} the application does not start there, and with it
 * alone the first such load fails, a constant being no text or number. So the array has a type of its own here, of codes.
 */
public class EnumKeyType implements EnhancedUserType<Enum<?>>, DynamicParameterizedType, TypeConfigurationAware {

    private Class<Enum<?>> type;
    private AttributeConverter<Object, Object> converter;
    private Class<?> columnType = String.class;
    private TypeConfiguration types;
    private Dialect dialect;

    @Override
    public TypeConfiguration getTypeConfiguration() {
        return types;
    }

    @Override
    public void setTypeConfiguration(TypeConfiguration types) {
        this.types = types;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void setParameterValues(Properties parameters) {
        Object field = parameters.get(PARAMETER_TYPE);
        if (!(field instanceof ParameterType key)) return;
        type = (Class<Enum<?>>) (Class<?>) key.getReturnedClass();
        Class<?> found = converterOf(type, parameters.getProperty("converter"));
        try {
            converter = (AttributeConverter<Object, Object>)
                    found.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create " + found.getName() + " for the key " + type.getName(), e);
        }
        for (Type t : found.getGenericInterfaces()) {
            if (!(t instanceof ParameterizedType of) || of.getRawType() != AttributeConverter.class) continue;
            if (of.getActualTypeArguments()[1] instanceof Class<?> column) columnType = column;
        }
        if (types == null) return;
        dialect = types.getCurrentBaseSqlTypeIndicators().getDialect();
        if (dialect.useArrayForMultiValuedParameters()) arraysHoldCodes();
    }

    private static Class<?> converterOf(Class<?> type, String name) {
        if (name != null) {
            try {
                return Class.forName(name, true, type.getClassLoader());
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("No converter " + name + " for the key " + type.getName(), e);
            }
        }
        for (Class<?> nested : type.getDeclaredClasses()) {
            if (AttributeConverter.class.isAssignableFrom(nested)) return nested;
        }
        throw new IllegalStateException(type.getName() + " has no converter to keep a key by");
    }

    /** The type of the column the DDL makes for a code of this type. */
    @Override
    public int getSqlType() {
        if (columnType == Integer.class) return Types.INTEGER;
        if (columnType == Long.class) return Types.BIGINT;
        if (columnType == Short.class) return Types.SMALLINT;
        if (columnType == Byte.class) return Types.TINYINT;
        if (columnType == BigDecimal.class || columnType == BigInteger.class) return Types.NUMERIC;
        if (columnType == Double.class) return Types.DOUBLE;
        if (columnType == Float.class) return Types.REAL;
        if (columnType == Boolean.class) return Types.BOOLEAN;
        return Types.VARCHAR;
    }

    @Override
    public Class<Enum<?>> returnedClass() {
        return type;
    }

    @Override
    public boolean equals(Enum<?> a, Enum<?> b) {
        return a == b;
    }

    /** The same in every JVM, which the constant's own is not: a cache several of them share has it in its keys. */
    @Override
    public int hashCode(Enum<?> value) {
        return value.name().hashCode();
    }

    private Object code(Enum<?> value) {
        return value == null ? null : converter.convertToDatabaseColumn(value);
    }

    private Enum<?> constant(Object raw) {
        return raw == null ? null : (Enum<?>) converter.convertToEntityAttribute(read(raw));
    }

    @Override
    public Enum<?> nullSafeGet(ResultSet rs, int position, SharedSessionContractImplementor session, Object owner)
            throws SQLException {
        return constant(rs.getObject(position));
    }

    /**
     * A column value as the converter's own type: a driver hands a number as whatever width it likes, and a boolean as a
     * number where the database has none.
     */
    private Object read(Object raw) {
        if (columnType.isInstance(raw)) return raw;
        String text = String.valueOf(raw);
        if (columnType == String.class) return text;
        if (columnType == Character.class && !text.isEmpty()) return text.charAt(0);
        if (columnType == Boolean.class) return raw instanceof Number n ? n.intValue() != 0 : flag(text);
        try {
            BigDecimal number = new BigDecimal(text.trim());
            if (columnType == Integer.class) return number.intValueExact();
            if (columnType == Long.class) return number.longValueExact();
            if (columnType == Short.class) return number.shortValueExact();
            if (columnType == Byte.class) return number.byteValueExact();
            if (columnType == BigDecimal.class) return number;
            if (columnType == BigInteger.class) return number.toBigIntegerExact();
            if (columnType == Double.class) return number.doubleValue();
            if (columnType == Float.class) return number.floatValue();
        } catch (ArithmeticException | NumberFormatException none) {
            throw noCode(raw);
        }
        throw noCode(raw);
    }

    private Boolean flag(String text) {
        if ("true".equalsIgnoreCase(text) || "1".equals(text)) return true;
        if ("false".equalsIgnoreCase(text) || "0".equals(text)) return false;
        throw noCode(text);
    }

    private IllegalArgumentException noCode(Object raw) {
        return new IllegalArgumentException(
                raw + " is no " + columnType.getSimpleName() + ", the code of the key " + type.getName());
    }

    @Override
    public void nullSafeSet(
            PreparedStatement statement, Enum<?> value, int index, SharedSessionContractImplementor session)
            throws SQLException {
        Object code = code(value);
        if (code == null) statement.setNull(index, getSqlType());
        // Oracle before 23 and SQL Server have no boolean type to name: the driver sends what they have.
        else if (code instanceof Boolean flag) statement.setBoolean(index, flag);
        else if (code instanceof BigInteger whole) statement.setBigDecimal(index, new BigDecimal(whole));
        else if (code instanceof Character one) statement.setString(index, one.toString());
        else statement.setObject(index, code, getSqlType());
    }

    /**
     * Hibernate looks for a type registered for {@code Metal[]} before it makes one, and the one it makes knows the
     * enumeration alone, not this type.
     */
    private void arraysHoldCodes() {
        BasicType<?> column = types.getBasicTypeRegistry().getRegisteredType(columnType);
        JdbcType array = types.getJdbcTypeRegistry().resolveTypeConstructorDescriptor(SqlTypes.ARRAY, column, null);
        types.getBasicTypeRegistry()
                .register(
                        new BasicArrayType<>(new CustomType<>(this, types), array, new ArrayJavaType<>(new Coded())),
                        type.arrayType().getTypeName());
    }

    /** A constant as an element of such an array: its code, in the type the column takes. */
    private final class Coded extends AbstractClassJavaType<Enum<?>> {

        private static final long serialVersionUID = 1L;

        Coded() {
            super(type);
        }

        @Override
        public JdbcType getRecommendedJdbcType(JdbcTypeIndicators indicators) {
            return indicators.getTypeConfiguration().getJdbcTypeRegistry().getDescriptor(getSqlType());
        }

        @Override
        public String toString(Enum<?> value) {
            return EnumKeyType.this.toString(value);
        }

        @Override
        public Enum<?> fromString(CharSequence string) {
            return fromStringValue(string);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <X> X unwrap(Enum<?> value, Class<X> wanted, WrapperOptions options) {
            if (value == null || wanted.isInstance(value)) return (X) value;
            JavaType<Object> column = types.getJavaTypeRegistry().resolveDescriptor((Class<Object>) columnType);
            return column.unwrap(code(value), wanted, options);
        }

        @Override
        public <X> Enum<?> wrap(X value, WrapperOptions options) {
            return value instanceof Enum<?> one ? one : constant(value);
        }
    }

    /** A constant in a query, {@code where a.metal = Metal.GOLD}, as the code in the SQL. */
    @Override
    public String toSqlLiteral(Enum<?> value) {
        Object code = code(value);
        if (code == null) return "null";
        // true, or 1 where the database has no such type.
        if (code instanceof Boolean flag) return dialect == null ? flag.toString() : dialect.toBooleanValueString(flag);
        if (code instanceof BigDecimal number) return number.toPlainString();
        return code instanceof Number ? code.toString() : "'" + code.toString().replace("'", "''") + "'";
    }

    @Override
    public String toString(Enum<?> value) {
        return String.valueOf(code(value));
    }

    @Override
    public Enum<?> fromStringValue(CharSequence sequence) {
        return sequence == null ? null : constant(sequence.toString());
    }

    @Override
    public Enum<?> deepCopy(Enum<?> value) {
        return value;
    }

    @Override
    public boolean isMutable() {
        return false;
    }

    @Override
    public Serializable disassemble(Enum<?> value) {
        return value;
    }

    @Override
    public Enum<?> assemble(Serializable cached, Object owner) {
        return (Enum<?>) cached;
    }
}
