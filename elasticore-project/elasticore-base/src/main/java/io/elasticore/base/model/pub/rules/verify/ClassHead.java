package io.elasticore.base.model.pub.rules.verify;

import com.github.javaparser.ParseProblemException;
import com.github.javaparser.Position;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.comments.Comment;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinSource;
import java.util.ArrayList;
import java.util.List;

/**
 * What a class says of itself above its braces - its annotations, what it extends, what it hands to the constructor of
 * that - and where in the file it says it.
 *
 * A file of the developer's is written the way they write: the head on one line or on five, with a constructor or
 * without, an annotation beside the class or over several lines. So it is read by its declarations (JavaSource,
 * KotlinSource) and never by a line of its own.
 */
final class ClassHead {

    /** An annotation of the class. */
    static final class Annotation {
        /** As it is written, from its @ on. */
        final String text;
        /** What it says, however it is written: the same for two that say the same. */
        final String says;
        /** Where it stands, and the place after it. */
        final int at;

        final int to;
        /** Whether it is one of several in brackets, Kotlin's {@code @[A B]}. */
        final boolean grouped;

        private Annotation(String text, String says, int at, int to, boolean grouped) {
            this.text = text;
            this.says = plain(says);
            this.at = at;
            this.to = to;
            this.grouped = grouped;
        }
    }

    final List<Annotation> annotations = new ArrayList<Annotation>();
    /** Where the class starts: at its first annotation or modifier. */
    int at;
    /** The names of the parameters its constructors take. */
    final List<String> parameters = new ArrayList<String>();
    /** What it hands to a constructor of its superclass, each without a space; in Kotlin of a core service. */
    final List<String> handed = new ArrayList<String>();
    /** The places, two for each, of the parameters and of what is handed on, between their brackets, in their order. */
    final List<int[]> wiring = new ArrayList<int[]>();

    /** What it extends, as it is written there: of a Kotlin class also what it implements. */
    private final List<String> supertypes = new ArrayList<String>();

    private ClassHead() {}

    /** The head of the class of that name; null where the file has none, or is not understood. */
    static ClassHead of(String source, String name, boolean kotlin) {
        try {
            return kotlin ? kotlin(source, name) : java(source, name);
        } catch (KotlinSource.NotUnderstood | ParseProblemException e) {
            return null;
        }
    }

    /** Whether it extends the class of that name, by its simple name or by its full one. */
    boolean isBelow(String superclass) {
        for (String s : supertypes) if (s.equals(superclass) || s.endsWith("." + superclass)) return true;
        return false;
    }

    private static ClassHead kotlin(String source, String name) {
        KotlinSource file = KotlinSource.of(source);
        KotlinSource.Declared d = file.type(name);
        if (d == null) return null;
        ClassHead out = new ClassHead();
        out.at = d.startAt;
        for (KotlinSource.Annotation a : d.written) {
            String text = source.substring(a.at, a.to);
            out.annotations.add(new Annotation(a.grouped ? "@" + text : text, a.text, a.at, a.to, a.grouped));
        }
        out.parameters.addAll(d.parameterNames);
        if (d.parametersAt >= 0) out.wiring.add(new int[] {d.parametersAt, d.parametersTo});
        for (KotlinSource.Supertype s : d.supertypes) {
            out.supertypes.add(s.name);
            if (!s.called) continue;
            if (s.name.endsWith("CoreService")) out.handed.add(plain(s.arguments));
            out.wiring.add(new int[] {s.argumentsAt, s.argumentsTo});
        }
        try {
            for (KotlinSource.Member m : file.members(d)) if (m.handed != null) out.handed.add(plain(m.handed));
        } catch (KotlinSource.NotUnderstood e) {
            // The head is read all the same.
            return out;
        }
        return out;
    }

    private static ClassHead java(String source, String name) {
        TypeDeclaration<?> d = JavaSource.type(JavaSource.parse(source), name);
        if (d == null || !d.getBegin().isPresent()) return null;
        int[] lines = lines(source);
        ClassHead out = new ClassHead();
        out.at = at(lines, d.getBegin().get());
        for (AnnotationExpr a : d.getAnnotations()) {
            int at = begin(lines, a);
            int to = end(lines, a);
            out.annotations.add(new Annotation(source.substring(at, to), withoutComments(a), at, to, false));
        }
        if (d instanceof ClassOrInterfaceDeclaration) {
            for (ClassOrInterfaceType t : ((ClassOrInterfaceDeclaration) d).getExtendedTypes()) {
                out.supertypes.add(t.getNameWithScope());
            }
        }
        for (ConstructorDeclaration c : d.getConstructors()) out.constructor(source, lines, c);
        return out;
    }

    private static String withoutComments(AnnotationExpr a) {
        AnnotationExpr out = a.clone();
        out.removeComment();
        for (Comment c : out.getAllContainedComments()) c.remove();
        return out.toString();
    }

    private void constructor(String source, int[] lines, ConstructorDeclaration c) {
        int open = source.indexOf('(', end(lines, c.getName())) + 1;
        int to = open;
        for (Parameter p : c.getParameters()) {
            parameters.add(p.getNameAsString());
            to = end(lines, p);
        }
        wiring.add(new int[] {open, source.indexOf(')', to)});
        for (Statement s : c.getBody().getStatements()) {
            if (!(s instanceof ExplicitConstructorInvocationStmt) || ((ExplicitConstructorInvocationStmt) s).isThis())
                continue;
            int from = source.indexOf('(', begin(lines, s)) + 1;
            int end = source.lastIndexOf(')', end(lines, s));
            handed.add(plain(source.substring(from, end)));
            wiring.add(new int[] {from, end});
        }
    }

    /** The place each line starts at. */
    private static int[] lines(String source) {
        List<Integer> starts = new ArrayList<Integer>();
        starts.add(0);
        for (int i = 0; i < source.length(); i++) if (source.charAt(i) == '\n') starts.add(i + 1);
        int[] out = new int[starts.size()];
        for (int i = 0; i < out.length; i++) out[i] = starts.get(i);
        return out;
    }

    private static int at(int[] lines, Position p) {
        return lines[p.line - 1] + p.column - 1;
    }

    private static int begin(int[] lines, Node n) {
        return at(lines, n.getBegin().orElse(Position.HOME));
    }

    /** The place after it: the parser gives that of its last character. */
    private static int end(int[] lines, Node n) {
        return at(lines, n.getEnd().orElse(Position.HOME)) + 1;
    }

    /** Without the spaces outside its texts, and without a comma before a bracket that closes or at the end. */
    private static String plain(String text) {
        StringBuilder out = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && quoted && i + 1 < text.length()) {
                out.append(c).append(text.charAt(++i));
                continue;
            }
            if (c == '"') quoted = !quoted;
            if (!quoted && Character.isWhitespace(c)) continue;
            int last = out.length() - 1;
            if (!quoted && last >= 0 && out.charAt(last) == ',' && ")]}".indexOf(c) >= 0) out.setLength(last);
            out.append(c);
        }
        int last = out.length() - 1;
        if (last >= 0 && out.charAt(last) == ',') out.setLength(last);
        return out.toString();
    }
}
