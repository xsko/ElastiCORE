package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.SourceCode;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A name of the model that hides a package: where a class has a field, or a method a parameter, called io, java, or as the
 * first part of the project's own package, Java reads io.elasticore.springboot3.validation.Label.of(...) as a member of
 * that variable, and the class does not compile.
 *
 * A file with such a variable imports the classes it takes a member of; every other file is written as it was. The class
 * alone (a type, X.class, an annotation) is never read as a variable, and stays as it is.
 */
final class HiddenPackages {

    private static final String NO_CODE = "(?s)/\\*.*?\\*/|//[^\\n]*|\"(?:[^\"\\\\]|\\\\.)*+\"|'(?:[^'\\\\]|\\\\.)++'";

    /** What is no code, or a class written in full whose member is taken: 1 its package, 2 the first part, 3 the class. */
    private static final Pattern MEMBER = Pattern.compile(NO_CODE
            + "|(?<![\\w.$@])(([a-z]\\w*)(?:\\.[a-z]\\w*)*)\\.([A-Z]\\w*)(?=\\s*(?:\\.\\s*(?!class\\b)\\w|::))");

    private static final Pattern IMPORTS = Pattern.compile("(?m)^(?:package|import) [^;\\n]*;");

    private HiddenPackages() {}

    /** The same of a file that is written: what no import can help is said, by the file's name. */
    static String shown(String java, String file) {
        Set<String> left = new LinkedHashSet<String>();
        String text = shown(java, left);
        for (String type : left) {
            SourceCode.dslWarnOnce(String.format(
                    "%s has a field or a parameter called %s, which hides the package of %s, and another %s beside it: it"
                            + " does not compile where it needs both - give the field, or your type %s, another name",
                    file,
                    type.substring(0, type.indexOf('.')),
                    type,
                    type.substring(type.lastIndexOf('.') + 1),
                    type.substring(type.lastIndexOf('.') + 1)));
        }
        return text;
    }

    static String shown(String java) {
        return shown(java, new LinkedHashSet<String>());
    }

    /**
     * The text of a Java file with the packages it names in full where nothing of its own hides them.
     *
     * @param left takes the classes the file has another name of already: Java imports none under a second name
     */
    private static String shown(String java, Set<String> left) {
        int body = 0;
        Matcher line = IMPORTS.matcher(java);
        while (line.find()) body = line.end();
        String code = java.substring(body).replaceAll(NO_CODE, " ");
        Set<String> hidden = new HashSet<String>();
        Matcher member = MEMBER.matcher(code);
        while (member.find()) if (isVariable(member.group(2), code)) hidden.add(member.group(2));
        if (hidden.isEmpty()) return java;

        Set<String> imports = new LinkedHashSet<String>();
        StringBuffer out = new StringBuffer(java.substring(0, body));
        String rest = java.substring(body);
        StringBuffer written = new StringBuffer();
        member = MEMBER.matcher(rest);
        while (member.find()) {
            if (member.group(2) == null || !hidden.contains(member.group(2))) continue;
            String type = member.group(1) + "." + member.group(3);
            if (!importable(type, member.group(3), java.substring(0, body), code, imports)) {
                left.add(type);
                continue;
            }
            member.appendReplacement(written, member.group(3));
        }
        member.appendTail(written);
        for (String type : imports) out.append("\nimport ").append(type).append(";");
        return out.append(written).toString();
    }

    /** Whether the code declares a field, a parameter or a local of this name. */
    private static boolean isVariable(String name, String code) {
        return Pattern.compile("[\\w>\\].]\\s+" + name + "\\s*[;,=):]|\\b" + name + "\\s*->")
                .matcher(code)
                .find();
    }

    /** Whether the file can say the class by its own name: it does not mean another by it. Then it is imported. */
    private static boolean importable(String type, String name, String head, String code, Set<String> imports) {
        String all = type.substring(0, type.length() - name.length());
        if (imports.contains(type) || head.contains("import " + type + ";") || head.contains("import " + all + "*;"))
            return true;
        for (String other : imports) if (other.endsWith("." + name)) return false;
        if (Pattern.compile("(?m)^import [^;\\n]*\\." + name + ";")
                .matcher(head)
                .find()) return false;
        if (Pattern.compile("(?<![\\w.$])" + name + "\\b").matcher(code).find()) return false;
        return imports.add(type);
    }
}
