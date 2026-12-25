package io.elasticore.base.model.loader;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.File;
import java.io.IOException;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;

/**
 * Why a .yml file of a blueprint cannot be read: the line, what the parser found there, and what to write. The
 * parser's own message is several lines of its state, which never says the last.
 */
public final class YamlProblem {

    /** What SnakeYAML says, and what it means in a blueprint; the first that fits. */
    private static final String[][] ADVICE = {
        {"could not find expected ':'", "a line is a name, a colon, a blank and its value: name: string(30)"},
        {"expected <block end>", "its indent is not that of the lines it belongs to"},
        {"mapping values are not allowed here", "the line stands under a value, or its value holds a ': ' - quote it"},
        {"found character '\\t(TAB)'", "indent with blanks, not with a tab"},
        {"found character '@'", "a type comes before its marks: long @id"},
        {"found unexpected end of stream", "a quote is not closed"},
        {"expected ',' or", "a bracket is not closed"},
    };

    private static final YAMLFactory YAML = new YAMLFactory();

    private final int line;
    private final String text;
    private final String advice;

    private YamlProblem(int line, String text, String advice) {
        this.line = line;
        this.text = text;
        this.advice = advice;
    }

    /** What stopped the parser, or - for a file that is YAML and no map - what the file holds. */
    public static YamlProblem of(File file, Throwable e) {
        MarkedYAMLException yaml = null;
        // A cause chain is short; the bound only keeps a cycle from running forever.
        Throwable t = e;
        for (int depth = 0; t != null && yaml == null && depth < 16; depth++, t = t.getCause()) {
            if (t instanceof MarkedYAMLException) yaml = (MarkedYAMLException) t;
        }
        if (yaml != null) return of(yaml);
        int line = e instanceof JsonProcessingException && ((JsonProcessingException) e).getLocation() != null
                ? ((JsonProcessingException) e).getLocation().getLineNr()
                : 0;
        try {
            Object whole = new ObjectMapper(YAML).readValue(file, Object.class);
            return new YamlProblem(line, "the file is " + DslShape.kind(whole), "write its sections by name");
        } catch (IOException | RuntimeException notRead) {
            return new YamlProblem(
                    line, String.valueOf(e.getMessage()).replaceAll("\\s+", " ").trim(), null);
        }
    }

    private static YamlProblem of(MarkedYAMLException yaml) {
        String problem = String.valueOf(yaml.getProblem()).trim();
        // The parser gives up on a name without a colon at the line after it, on an open quote or bracket at the end
        // of the file: what is wrong is where it began.
        boolean late = problem.equals("could not find expected ':'")
                || problem.contains("end of stream")
                || problem.contains("<stream end>");
        Mark mark = late && yaml.getContextMark() != null ? yaml.getContextMark() : yaml.getProblemMark();
        String advice = null;
        for (String[] a : ADVICE) if (advice == null && problem.startsWith(a[0])) advice = a[1];
        // "(Do not use @ for indentation)" is said of any character no value starts with.
        int remark = problem.indexOf(" (Do not use ");
        if (remark > 0) problem = problem.substring(0, remark);
        return new YamlProblem(mark == null ? 0 : mark.getLine() + 1, problem.replaceAll("\\.$", ""), advice);
    }

    /** Whether a file holds no document content at all - no token, only comments and blank lines. */
    public static boolean holdsNothing(File file) {
        try (JsonParser parser = YAML.createParser(file)) {
            return parser.nextToken() == null;
        } catch (IOException | RuntimeException notReadable) {
            return false;
        }
    }

    /** The line, from 1, or 0 when it is not known. */
    public int line() {
        return line;
    }

    /** What is wrong there, and - unless the caller knows better - what to write. */
    public String text(String better) {
        String write = better != null ? better : advice;
        return write == null ? text : text + " - " + write;
    }
}
