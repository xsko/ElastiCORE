package io.elasticore.base.model.pub.rules;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generated code names many types by their package - java.util.Arrays.asList(...),
 * io.elasticore.springboot3.mapper.Words.match(...) - and a field may be called as a package's first word: org, com, io.
 * Where a variable of that name is in scope, Java and Kotlin read the name as the variable, and the file does not
 * compile. Such a file imports those types and names them without the package. Every other file is left as it is.
 */
final class HiddenPackages {

    /** What is no code, and a type with its package that a member, a constructor or a class literal follows. */
    private static final Pattern TOKEN = Pattern.compile(
            "\"\"\".*?\"\"\"|\"(?:[^\"\\\\\\n]++|\\\\.)*+\"|'(?:[^'\\\\\\n]|\\\\[^\\n]+?)'|//[^\\n]*|/\\*.*?\\*/"
                    + "|(?<![\\w.$@`])([a-z_]\\w*)(?:\\.[a-z_]\\w*)+\\.([A-Z]\\w*)(?=\\s*(?:\\.|::|\\())",
            Pattern.DOTALL);

    private static final Pattern HEADER =
            Pattern.compile("(?m)^(?:package|import(?: static)?)\\s+([a-z_]\\w*)\\.[^\\n]*$");

    private HiddenPackages() {}

    static String shown(String text, Syntax syntax) {
        boolean kotlin = syntax == Syntax.KOTLIN;
        String code = code(text);
        Set<String> hidden = new LinkedHashSet<String>();
        Matcher header = HEADER.matcher(text);
        while (header.find()) if (declares(code, header.group(1), kotlin)) hidden.add(header.group(1));
        // Known without an import.
        for (String root : new String[] {"java", "jakarta", "io", "org"})
            if (declares(code, root, kotlin)) hidden.add(root);
        if (hidden.isEmpty()) return text;

        Map<String, String> imported = new LinkedHashMap<String, String>();
        Matcher m = TOKEN.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String name =
                    hidden.contains(m.group(1)) ? nameOf(m.group(), m.group(2), text, code, kotlin, imported) : null;
            m.appendReplacement(out, Matcher.quoteReplacement(name == null ? m.group() : name));
        }
        m.appendTail(out);
        return withImports(out.toString(), imported, kotlin);
    }

    /** What the file calls the type once it is imported, or null where Java has no name left for it. */
    private static String nameOf(
            String type, String simple, String text, String code, boolean kotlin, Map<String, String> imported) {
        String known = imported.get(type);
        if (known != null) return known;
        if (says(text, "import " + type, kotlin)) return simple;
        String from = type.substring(0, type.length() - simple.length() - 1);
        boolean here = says(text, "package " + from, kotlin) || says(text, "import " + from + ".*", kotlin);
        if (here && !kotlin) return simple;
        String name = simple;
        // The file has the name for something else: Kotlin imports a type under another, Java cannot.
        while (mentions(code, name) || imported.containsValue(name)) {
            if (!kotlin) return null;
            name += "_";
        }
        // Kotlin forgets the own name of a type of the same package that is imported under another.
        if (here && !name.equals(simple)) imported.put(type + " ", simple);
        imported.put(type, name);
        return name;
    }

    private static boolean says(String text, String line, boolean kotlin) {
        return Pattern.compile("(?m)^" + Pattern.quote(kotlin ? line : line + ";") + "\\s*$")
                .matcher(text)
                .find();
    }

    private static String withImports(String text, Map<String, String> imported, boolean kotlin) {
        if (imported.isEmpty()) return text;
        String eol = (kotlin ? "" : ";") + (text.contains("\r\n") ? "\r\n" : "\n");
        StringBuilder lines = new StringBuilder();
        for (Map.Entry<String, String> type : imported.entrySet()) {
            String path = type.getKey().trim();
            lines.append("import ").append(path);
            if (!path.endsWith("." + type.getValue())) lines.append(" as ").append(type.getValue());
            lines.append(eol);
        }
        int at = text.indexOf("\nimport ") + 1;
        if (at == 0) at = text.indexOf('\n', text.indexOf("package ")) + 1;
        return text.substring(0, at) + lines + text.substring(at);
    }

    /** The text without strings, comments, the types named with their package and the lines above the class. */
    private static String code(String text) {
        Matcher m = TOKEN.matcher(HEADER.matcher(text).replaceAll(""));
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, m.group(1) == null ? "\"\"" : m.group(1) + ".");
        return m.appendTail(out).toString();
    }

    private static boolean mentions(String code, String name) {
        return Pattern.compile("(?<![\\w.$])" + name + "(?![\\w$])")
                .matcher(code)
                .find();
    }

    /** Whether the code has a variable, a parameter or a property of this name. */
    private static boolean declares(String code, String name, boolean kotlin) {
        if (!kotlin && !maybeDeclares(code, name)) return false;
        String declared = kotlin
                ? "\\b(?:val|var)\\s+" + name + "\\b|[(,]\\s*" + name + "\\s*:"
                : "[\\w>\\]](?<!\\breturn)\\s+" + name + "\\s*[=;,)]";
        return Pattern.compile(declared).matcher(code).find();
    }

    /** What the pattern for Java asks of the characters around the name, without a search of the whole file for each. */
    private static boolean maybeDeclares(String code, String name) {
        for (int at = code.indexOf(name); at >= 0; at = code.indexOf(name, at + 1)) {
            if (at == 0 || !isSpace(code.charAt(at - 1))) continue;
            int next = at + name.length();
            while (next < code.length() && isSpace(code.charAt(next))) next++;
            if (next < code.length() && "=;,)".indexOf(code.charAt(next)) >= 0) return true;
        }
        return false;
    }

    /** As the \\s of a pattern. */
    private static boolean isSpace(char c) {
        return c == ' ' || (c >= '\t' && c <= '\r');
    }
}
