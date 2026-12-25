package io.elasticore.base.util;

import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/** A text as YAML has to write it, so that whoever reads the file gets that text. */
public final class YamlText {

    private YamlText() {}

    /**
     * Whether the text can stand in a YAML file without quotes: read back, it is the same text. A column named no or
     * on is a boolean to a reader of YAML 1.1, null is nothing, 123 a number, 2024-01-01 a date; ": " in a text starts
     * a map and " #" a comment.
     */
    public static boolean readsAsWritten(String text) {
        // Booleans too to YAML 1.1, though SnakeYAML and PyYAML read them as text.
        if (text.equalsIgnoreCase("y") || text.equalsIgnoreCase("n")) return false;
        try {
            Object read = new Yaml(new SafeConstructor(new LoaderOptions())).load("k: " + text);
            return read instanceof Map && text.equals(((Map<?, ?>) read).get("k"));
        } catch (YAMLException e) {
            return false;
        }
    }

    /** The text as it is where that reads back, else in double quotes. */
    public static String of(String text) {
        return readsAsWritten(text) ? text : quoted(text);
    }

    /** A YAML double-quoted scalar: any text, safely. */
    public static String quoted(String text) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c == '\t') b.append("\\t");
            else if (c == '\r') b.append("\\r");
            else if (c < 0x20) b.append(String.format("\\x%02x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }
}
