package io.elasticore.base.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** A text written into a YAML file is the text a reader gets: quoted where YAML would read something else. */
public class YamlTextTest {

    private static Object read(String yaml) {
        Map<String, Object> read = new Yaml(new SafeConstructor(new LoaderOptions())).load("k: " + yaml);
        return read.get("k");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "no", "On", "YES", "off", "true", "False", "null", "~", "y", "N", "123", "1_000", "1e5", "0x1f",
                        "12:30",
                "2024-01-01", "a: b", "a #b", "#a", "- a", "[a", "{a}", "@a", "`a`", "&a", "*a", "!a", "'a'", "\"a\"",
                        "a:",
                " a", "a ", "", "a\nb", "a\tb: c", "\u0001"
            })
    public void isQuotedWhereItWouldBeReadAsSomethingElse(String text) {
        String written = YamlText.of(text);
        assertEquals('"', written.charAt(0), written);
        assertEquals(text, read(written));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "order_id",
                "note",
                "yesterday",
                "string(30) @Column(name = \"x\", length = 30) -- Name, in full",
                "a:b",
                "a#b",
                "1st",
                "N,No",
                "C:\\new"
            })
    public void isWrittenAsItIsWhereItReadsBack(String text) {
        assertEquals(text, YamlText.of(text));
        assertEquals(text, read(text));
    }

    @Test
    public void aQuotedTextIsAnyText() {
        assertEquals("\"a \\\"b\\\" \\\\ \\n \\t \\r \\x01\"", YamlText.quoted("a \"b\" \\ \n \t \r \u0001"));
    }
}
