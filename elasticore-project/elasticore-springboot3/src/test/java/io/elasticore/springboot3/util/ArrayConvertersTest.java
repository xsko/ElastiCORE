package io.elasticore.springboot3.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.validation.InvariantViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What the array converters read back of what they store, and of what is stored already. */
@DisplayName("The array converters")
class ArrayConvertersTest {

    private final StringArrayConverter texts = new StringArrayConverter();
    private final IntegerArrayConverter numbers = new IntegerArrayConverter();

    private void kept(String stored, String... array) {
        assertThat(texts.convertToDatabaseColumn(array)).isEqualTo(stored);
        assertThat(texts.convertToEntityAttribute(stored)).containsExactly(array);
    }

    private void kept(String stored, Integer... array) {
        assertThat(numbers.convertToDatabaseColumn(array)).isEqualTo(stored);
        assertThat(numbers.convertToEntityAttribute(stored)).containsExactly(array);
    }

    @Test
    @DisplayName("keep empty texts, and an array without any")
    void textsAreKept() {
        kept("a|b", "a", "b");
        kept("a|", "a", "");
        kept("|", "", "");
        kept("||b", "", "", "b");
        kept("", new String[0]);
        assertThat(texts.convertToDatabaseColumn(null)).isNull();
        assertThat(texts.convertToEntityAttribute(null)).isNull();
    }

    @Test
    @DisplayName("keep the separator in a text, and tell the text null from none in the column")
    void theTextsWithAMeaningOfTheirOwnAreKept() {
        kept("a\u001Fb|c", "a|b", "c");
        kept("\u001F", "|");
        kept("\u001Enull|x", "null", "x");
        kept("nullable|Null", "nullable", "Null");
        assertThat(texts.convertToDatabaseColumn(new String[] {"a", null})).isEqualTo("a|null");
    }

    @Test
    @DisplayName("read what is stored already as they did")
    void theRowsStoredBefore() {
        assertThat(texts.convertToEntityAttribute("a|b")).containsExactly("a", "b");
        assertThat(texts.convertToEntityAttribute("a|null|")).containsExactly("a", "null", "");
        assertThat(texts.convertToEntityAttribute("a\u001Eb")).containsExactly("a\u001Eb");
    }

    @Test
    @DisplayName("refuse a text that holds one of the two marks, and name it")
    void theMarksAreRefused() {
        assertThatThrownBy(() -> texts.convertToDatabaseColumn(new String[] {"ok", "x\u001Fy"}))
                .isInstanceOf(InvariantViolationException.class)
                .hasMessageContaining("U+001F")
                .hasMessageContaining("element 1");
        assertThatThrownBy(() -> texts.convertToDatabaseColumn(new String[] {"\u001Enull"}))
                .isInstanceOf(InvariantViolationException.class)
                .hasMessageContaining("U+001E");
    }

    @Test
    @DisplayName("read a row that holds a number nobody gave")
    void numbersAreKept() {
        kept("1|2", 1, 2);
        kept("1|null", 1, null);
        kept("null|-3", null, -3);
        assertThat(numbers.convertToEntityAttribute("1|| ")).containsExactly(1, null, null);
        kept("", new Integer[0]);
        assertThat(numbers.convertToEntityAttribute(null)).isNull();
        assertThat(numbers.convertToDatabaseColumn(null)).isNull();
    }
}
