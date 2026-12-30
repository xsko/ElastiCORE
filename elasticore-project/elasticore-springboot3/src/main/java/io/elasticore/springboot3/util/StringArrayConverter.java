package io.elasticore.springboot3.util;

import io.elasticore.springboot3.validation.InvariantViolationException;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * JPA AttributeConverter for mapping {@code String[]} arrays to a single {@code String} column and vice versa.
 * <p>
 * Strings are joined or split using the {@code |} (pipe) character as the separator. A {@code |} inside a text is
 * stored as U+001F, and the text {@code null} with a U+001E before it, since a null element is stored as {@code null}.
 * Every other text is stored as it is.
 * </p>
 */
@Converter
public class StringArrayConverter implements AttributeConverter<String[], String> {

    /** What a separator inside a text is stored as. */
    private static final char PIPE = '\u001F';

    /** What stands before a text that is the word null. */
    private static final char TEXT = '\u001E';

    private static final String NULL_TEXT = TEXT + "null";

    /**
     * Converts a {@code String[]} to a single {@code String} for database storage.
     *
     * @param attribute the array to convert
     * @return a {@code String} with array elements joined by {@code |}, or {@code null} if the attribute is {@code null}
     * @throws InvariantViolationException when a text holds U+001E or U+001F, which could not be read back
     */
    @Override
    public String convertToDatabaseColumn(String[] attribute) {
        if (attribute == null) {
            return null;
        }
        String[] stored = new String[attribute.length];
        for (int i = 0; i < attribute.length; i++) {
            stored[i] = stored(attribute[i], i);
        }
        return String.join("|", stored);
    }

    /**
     * Converts a {@code String} from the database back to a {@code String[]} array.
     *
     * @param dbData the database value
     * @return a {@code String[]} split by {@code |}, empty elements kept; an empty array for an empty text, or
     *     {@code null} if the database value is {@code null}
     */
    @Override
    public String[] convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        if (dbData.isEmpty()) {
            return new String[0];
        }
        String[] read = dbData.split("\\|", -1);
        for (int i = 0; i < read.length; i++) {
            read[i] = read[i].equals(NULL_TEXT) ? "null" : read[i].replace(PIPE, '|');
        }
        return read;
    }

    private static String stored(String text, int index) {
        if (text == null) {
            return null;
        }
        for (char mark : new char[] {TEXT, PIPE}) {
            if (text.indexOf(mark) >= 0) {
                throw new InvariantViolationException(String.format(
                        "element %d of the array holds the control character U+%04X, which its column keeps for itself",
                        index, (int) mark));
            }
        }
        return text.equals("null") ? NULL_TEXT : text.replace('|', PIPE);
    }
}