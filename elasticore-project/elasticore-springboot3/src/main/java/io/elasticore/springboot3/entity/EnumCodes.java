package io.elasticore.springboot3.entity;

import jakarta.persistence.AttributeConverter;

import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a column holds for a constant of a generated enumeration: the code of the field {@code @db} names, as the
 * EntityConverter nested in it writes and reads it, or nothing of its own where there is no {@code @db}. The SQL of a
 * port and of a MyBatis mapper is no field of an entity, so nobody applies the converter there: they ask here.
 */
public final class EnumCodes {

    private EnumCodes() {}

    private static final class Code {
        final AttributeConverter<Object, Object> converter;
        final Class<?> column;

        Code(AttributeConverter<Object, Object> converter, Class<?> column) {
            this.converter = converter;
            this.column = column;
        }
    }

    private static final Code NONE = new Code(null, null);

    private static final Map<Class<?>, Code> CODES = new ConcurrentHashMap<Class<?>, Code>();

    /** Whether the enumeration is kept by a code. */
    public static boolean has(Class<?> type) {
        return of(type) != NONE;
    }

    /** Whether the code is a number. */
    public static boolean numeric(Class<?> type) {
        Code code = of(type);
        return code != NONE && Number.class.isAssignableFrom(code.column);
    }

    /** The code of a constant, or null when the enumeration has none. */
    public static Object stored(Enum<?> constant) {
        Code code = of(constant.getDeclaringClass());
        return code == NONE ? null : code.converter.convertToDatabaseColumn(constant);
    }

    /** A code as a column of text holds it: 10, 0.0125, true. */
    public static String text(Object code) {
        if (!(code instanceof BigDecimal number)) return String.valueOf(code);
        return number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
    }

    /**
     * Binds a code as text, which is how a column without JPA keeps it. PostgreSQL compares a text with a text alone: to a
     * column a project made a number itself it says {@code integer = character varying}. A value sent there without a
     * type is taken in the column's; the others convert a text by themselves.
     */
    public static void bind(PreparedStatement ps, int index, Object code) throws SQLException {
        if (!(code instanceof String) && postgreSql(ps)) {
            ps.setObject(index, text(code), Types.OTHER);
        } else {
            ps.setString(index, text(code));
        }
    }

    /** Binds null in place of a code of this type, in the same way: as a text, PostgreSQL refuses it for a number column. */
    public static void bindNull(PreparedStatement ps, int index, Class<?> column) throws SQLException {
        ps.setNull(index, column != String.class && postgreSql(ps) ? Types.OTHER : Types.VARCHAR);
    }

    private static boolean postgreSql(PreparedStatement ps) throws SQLException {
        return "PostgreSQL".equals(ps.getConnection().getMetaData().getDatabaseProductName());
    }

    /**
     * The constant a column's value is the code of; a driver answers a number in whatever width it likes, and a
     * boolean as a number where the database has none. Null when the value cannot be a code of the enumeration's type.
     */
    public static Object constant(Class<?> type, Object value) {
        Code code = of(type);
        if (code == NONE || value == null) return null;
        Object read = as(value, code.column);
        return read == null ? null : code.converter.convertToEntityAttribute(read);
    }

    /** A column's value as the type of the code; null when it is none of that type. */
    public static Object as(Object value, Class<?> column) {
        if (column.isInstance(value)) return value instanceof String text ? text.trim() : value;
        if (column == String.class)
            return value instanceof Number ? null : String.valueOf(value).trim();
        if (column == Boolean.class) {
            if (value instanceof Number number) return number.intValue() != 0;
            String text = String.valueOf(value).trim();
            if ("true".equalsIgnoreCase(text) || "1".equals(text)) return true;
            boolean no = "false".equalsIgnoreCase(text) || "0".equals(text);
            return no ? false : null;
        }
        if (!Number.class.isAssignableFrom(column) || value instanceof Boolean) return null;
        BigDecimal number;
        try {
            number = new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException none) {
            return null;
        }
        if (column == BigDecimal.class) return number;
        if (column == Double.class) return number.doubleValue();
        if (column == Float.class) return number.floatValue();
        try {
            if (column == Integer.class) return number.intValueExact();
            if (column == Long.class) return number.longValueExact();
            if (column == Short.class) return number.shortValueExact();
            if (column == Byte.class) return number.byteValueExact();
            if (column == java.math.BigInteger.class) return number.toBigIntegerExact();
        } catch (ArithmeticException tooLarge) {
            return null;
        }
        return null;
    }

    private static Code of(Class<?> type) {
        Code known = CODES.get(type);
        if (known != null) return known;
        Code found = find(type);
        CODES.put(type, found);
        return found;
    }

    @SuppressWarnings("unchecked")
    private static Code find(Class<?> type) {
        for (Class<?> nested : type.getDeclaredClasses()) {
            if (!AttributeConverter.class.isAssignableFrom(nested)) continue;
            try {
                Constructor<?> made = nested.getDeclaredConstructor();
                made.setAccessible(true);
                return new Code((AttributeConverter<Object, Object>) made.newInstance(), column(nested));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Cannot create " + nested.getName() + " for " + type.getName(), e);
            }
        }
        return NONE;
    }

    /** The database side of the converter: the second type argument of AttributeConverter. */
    private static Class<?> column(Class<?> converter) {
        for (Type t : converter.getGenericInterfaces()) {
            if (t instanceof ParameterizedType made
                    && made.getRawType() == AttributeConverter.class
                    && made.getActualTypeArguments()[1] instanceof Class<?> column) return column;
        }
        return String.class;
    }
}
