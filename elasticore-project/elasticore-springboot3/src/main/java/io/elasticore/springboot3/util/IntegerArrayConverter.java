package io.elasticore.springboot3.util;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Arrays;

/**
 * JPA AttributeConverter for mapping {@code Integer[]} arrays to a single {@code String} column and vice versa.
 * <p>
 * Integers are joined or split using the {@code |} (pipe) character as the separator.
 * </p>
 */
@Converter
public class IntegerArrayConverter implements AttributeConverter<Integer[], String> {

    /**
     * Converts an {@code Integer[]} to a single {@code String} for database storage.
     *
     * @param attribute the array to convert
     * @return a {@code String} with array elements joined by {@code |}, an empty one for an empty array, or
     *     {@code null} if the attribute is {@code null}
     */
    @Override
    public String convertToDatabaseColumn(Integer[] attribute) {
        if (attribute == null) {
            return null;
        }
        return Arrays.stream(attribute)
                .map(String::valueOf)
                .reduce((a, b) -> a + "|" + b)
                .orElse("");
    }

    /**
     * Converts a {@code String} from the database back to an {@code Integer[]} array.
     *
     * @param dbData the database value
     * @return an {@code Integer[]} split by {@code |}, a null element for one stored as {@code null}; an empty array for
     *     an empty text, or {@code null} if the database value is {@code null}
     */
    @Override
    public Integer[] convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        if (dbData.isEmpty()) {
            return new Integer[0];
        }
        return Arrays.stream(dbData.split("\\|", -1))
                .map(IntegerArrayConverter::number)
                .toArray(Integer[]::new);
    }

    /** [1, null] is stored as 1|null: a row that holds it can be read. */
    private static Integer number(String element) {
        return element.isBlank() || "null".equals(element) ? null : Integer.valueOf(element);
    }
}
