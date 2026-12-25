package io.elasticore.springboot3.entity;

import jakarta.persistence.AttributeConverter;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.usertype.DynamicParameterizedType;
import org.hibernate.usertype.UserType;

import java.io.Serializable;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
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
 */
public class EnumKeyType implements UserType<Enum<?>>, DynamicParameterizedType {

    private Class<Enum<?>> type;
    private AttributeConverter<Object, Object> converter;
    private Class<?> columnType = String.class;

    @Override
    @SuppressWarnings("unchecked")
    public void setParameterValues(Properties parameters) {
        Object field = parameters.get(PARAMETER_TYPE);
        if (!(field instanceof ParameterType)) return;
        type = (Class<Enum<?>>) (Class<?>) ((ParameterType) field).getReturnedClass();
        Class<?> found = converterOf(type, parameters.getProperty("converter"));
        try {
            converter = (AttributeConverter<Object, Object>)
                    found.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create " + found.getName() + " for the key " + type.getName(), e);
        }
        for (Type t : found.getGenericInterfaces()) {
            if (!(t instanceof ParameterizedType) || ((ParameterizedType) t).getRawType() != AttributeConverter.class)
                continue;
            Type column = ((ParameterizedType) t).getActualTypeArguments()[1];
            if (column instanceof Class) columnType = (Class<?>) column;
        }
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

    @Override
    public int getSqlType() {
        if (columnType == Integer.class) return Types.INTEGER;
        if (columnType == Long.class) return Types.BIGINT;
        if (columnType == Short.class) return Types.SMALLINT;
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

    @Override
    public int hashCode(Enum<?> value) {
        return value.hashCode();
    }

    @Override
    public Enum<?> nullSafeGet(ResultSet rs, int position, SharedSessionContractImplementor session, Object owner)
            throws SQLException {
        Object raw = rs.getObject(position);
        return raw == null ? null : (Enum<?>) converter.convertToEntityAttribute(read(raw));
    }

    /** A column value as the converter's own type: a driver hands a number as whatever width it likes. */
    private Object read(Object raw) {
        if (columnType.isInstance(raw)) return raw;
        if (raw instanceof Number) {
            Number n = (Number) raw;
            if (columnType == Integer.class) return n.intValue();
            if (columnType == Long.class) return n.longValue();
            if (columnType == Short.class) return n.shortValue();
        }
        return String.valueOf(raw);
    }

    @Override
    public void nullSafeSet(
            PreparedStatement statement, Enum<?> value, int index, SharedSessionContractImplementor session)
            throws SQLException {
        Object column = value == null ? null : converter.convertToDatabaseColumn(value);
        if (column == null) statement.setNull(index, getSqlType());
        else statement.setObject(index, column);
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
