package io.elasticore.base.model.pub.rules.verify;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseProblemException;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.TypeDeclaration;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/**
 * A Java source of the project, read for its declarations.
 *
 * What the developer's methods do is none of the generator's business, and may be written in a Java the parser does not
 * know yet - a record pattern in a switch. So a file it refuses is read again without the bodies of its methods.
 */
final class JavaSource {

    /** The words that declare a type, whose braces hold members. */
    private static final Set<String> TYPES =
            Collections.unmodifiableSet(new HashSet<String>(Arrays.asList("class", "interface", "enum", "record")));

    private JavaSource() {}

    /** The file's declarations; ParseProblemException for one that is refused without its bodies too. */
    static CompilationUnit parse(String source) {
        ParseResult<CompilationUnit> whole = parsed(source);
        if (whole.isSuccessful() && whole.getResult().isPresent())
            return whole.getResult().get();
        ParseResult<CompilationUnit> heads = parsed(withoutBodies(source));
        if (heads.isSuccessful() && heads.getResult().isPresent())
            return heads.getResult().get();
        throw new ParseProblemException(whole.getProblems());
    }

    /**
     * Whatever Java there is, unchecked: with JAVA_17 the parser takes sealed and permits for words no field may be
     * called by, and the table of an entity that has one was missing.
     */
    private static ParseResult<CompilationUnit> parsed(String source) {
        return new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.RAW))
                .parse(source);
    }

    /** The type of that name in the file, not in another; null without one. */
    static TypeDeclaration<?> type(CompilationUnit file, String name) {
        for (TypeDeclaration<?> t : file.getTypes()) if (t.getNameAsString().equals(name)) return t;
        return null;
    }

    /**
     * The source with nothing in the braces that are neither a type's nor an array's, a blank for each character: what
     * is left stands where it stood. What a constructor hands to that of the superclass is left too.
     */
    static String withoutBodies(String source) {
        StringBuilder out = new StringBuilder(source);
        // Of each open brace whether it is an array's.
        Deque<Boolean> arrays = new ArrayDeque<Boolean>();
        boolean declares = false;
        String before = "";
        int brackets = 0;
        int body = -1;
        for (int i = 0; i < source.length(); ) {
            int end = after(source, i);
            String token = source.substring(i, end);
            char c = token.charAt(0);
            if (Character.isWhitespace(c) || token.startsWith("//") || token.startsWith("/*")) {
                i = end;
                continue;
            }
            if (c == '(' || c == '[') brackets++;
            if (c == ')' || c == ']') brackets--;
            if (c == '}' && !arrays.isEmpty()) {
                arrays.pop();
                if (arrays.size() == body) body = -1;
            }
            if (body >= 0) {
                if (c == '{') arrays.push(false);
                blank(out, i, end);
            } else if (c == '{') {
                boolean array = "(=,]".contains(before.isEmpty() ? " " : before)
                        || ("{".equals(before) && !arrays.isEmpty() && arrays.peek());
                if (!array && !(declares && brackets == 0)) {
                    body = arrays.size();
                    end = afterSuper(source, end);
                }
                arrays.push(array);
                declares = false;
            } else if (brackets == 0) {
                // record P(int a) {, and not a method of that name; not the class of Card.class.
                if (TYPES.contains(before) && Character.isJavaIdentifierStart(c)) declares = true;
                if (c == ';' || c == '}') declares = false;
            }
            before = ".".equals(before) ? "" : token;
            i = end;
        }
        return out.toString();
    }

    private static void blank(StringBuilder out, int from, int to) {
        for (int i = from; i < to; i++) if (!Character.isWhitespace(out.charAt(i))) out.setCharAt(i, ' ');
    }

    /** The place after super(...); where a body starts with it, the first place otherwise. */
    private static int afterSuper(String source, int from) {
        int depth = 0;
        int count = 0;
        for (int i = from; i < source.length(); ) {
            int end = after(source, i);
            String token = source.substring(i, end);
            i = end;
            if (Character.isWhitespace(token.charAt(0)) || token.startsWith("//") || token.startsWith("/*")) continue;
            if (count == 0 && !token.equals("super")) return from;
            if (count == 1 && !token.equals("(")) return from;
            count++;
            if (token.equals("(")) depth++;
            if (token.equals(")")) depth--;
            if (depth == 0 && token.equals(";")) return end;
        }
        return from;
    }

    /** The place after the word, the text, the comment or the sign at i. */
    private static int after(String source, int i) {
        char c = source.charAt(i);
        int n = source.length();
        int end = i + 1;
        if (Character.isJavaIdentifierStart(c)) {
            while (end < n && Character.isJavaIdentifierPart(source.charAt(end))) end++;
        } else if (source.startsWith("//", i)) {
            end = source.indexOf('\n', i);
        } else if (source.startsWith("/*", i)) {
            end = source.indexOf("*/", i + 2) + 2;
            if (end < i + 2) end = n;
        } else if (source.startsWith("\"\"\"", i)) {
            end = i + 3;
            while (end < n && !source.startsWith("\"\"\"", end)) end += source.charAt(end) == '\\' ? 2 : 1;
            end += 3;
        } else if (c == '"' || c == '\'') {
            while (end < n && source.charAt(end) != c && source.charAt(end) != '\n')
                end += source.charAt(end) == '\\' ? 2 : 1;
            end++;
        }
        return end < 0 || end > n ? n : end;
    }
}
