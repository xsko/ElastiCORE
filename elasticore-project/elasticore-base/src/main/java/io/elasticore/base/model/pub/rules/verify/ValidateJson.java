package io.elasticore.base.model.pub.rules.verify;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.base.model.loader.DslLocations;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * build/elasticore/validate.json: what elcoreValidate found, for a tool - the
 * findings validate.md lists for a person, one object each. Built from the same
 * lists as validate.md, never computed again. The format is versioned
 * (VERSION): a field may be added within a version; one renamed, removed or
 * given another meaning raises it.
 */
final class ValidateJson {

    /** The version of the format, the "version" field. */
    static final int VERSION = 1;

    private final Map<String, Object> counts = new LinkedHashMap<String, Object>();
    private final List<Map<String, Object>> findings = new ArrayList<Map<String, Object>>();

    /**
     * Files of one kind, each a finding; the count is kept under countKey.
     * fails: it fails the run; a file that fails does so with -Pstrict too.
     */
    ValidateJson files(String kind, String countKey, List<String> files, boolean fails) {
        counts.put(countKey, files.size());
        for (String f : files) findings.add(finding(kind, "file", f, fails, fails));
        return this;
    }

    /** Messages of one kind, each a finding, with the file and line it points at. strictFails: -Pstrict fails on it. */
    ValidateJson messages(String kind, String countKey, List<String> messages, boolean fails, boolean strictFails) {
        counts.put(countKey, messages.size());
        for (String m : messages) findings.add(finding(kind, "message", m.replace("\n", " "), fails, strictFails));
        return this;
    }

    ValidateJson count(String key, int value) {
        counts.put(key, value);
        return this;
    }

    private static Map<String, Object> finding(
            String kind, String key, String value, boolean fails, boolean strictFails) {
        Map<String, Object> f = new LinkedHashMap<String, Object>();
        f.put("kind", kind);
        f.put(key, DslLocations.textOf(value));
        if (DslLocations.fileOf(value) != null) {
            f.put("file", DslLocations.fileOf(value));
            f.put("line", DslLocations.lineOf(value));
        }
        f.put("fails", fails);
        f.put("strictFails", strictFails);
        return f;
    }

    /** The report's text, LF line ends on every system. */
    String text(boolean strict, boolean generated, List<String> reasons) {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("version", VERSION);
        root.put("result", reasons.isEmpty() ? "PASSED" : "FAILED");
        root.put("strict", strict);
        root.put("generationFailed", !generated);
        root.put("reasons", reasons);
        root.put("counts", counts);
        root.put("findings", findings);
        DefaultIndenter indenter = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter pretty = new DefaultPrettyPrinter();
        pretty.indentObjectsWith(indenter);
        pretty.indentArraysWith(indenter);
        try {
            return new ObjectMapper().writer(pretty).writeValueAsString(root) + "\n";
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("validate.json: " + e.getMessage(), e);
        }
    }
}
