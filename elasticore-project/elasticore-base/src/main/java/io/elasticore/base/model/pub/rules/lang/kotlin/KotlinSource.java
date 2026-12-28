package io.elasticore.base.model.pub.rules.lang.kotlin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A Kotlin source read as far as its classes, their supertypes and their members, with the words in each.
 *
 * Not a compiler: it knows the forms a class of an application is written in, and what it does not know it refuses
 * (NotUnderstood) rather than pass over. Who asks takes a source that is refused for one that may hold anything.
 */
public final class KotlinSource {

    /** A form this does not know. */
    public static final class NotUnderstood extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public final int line;
        public final String near;

        NotUnderstood(int line, String near) {
            super("line " + line + ", at " + near);
            this.line = line;
            this.near = near;
        }
    }

    /** A word, a sign or a text; a text is one token whatever is in it, and what a template of it names comes after it, in brackets. */
    static final class Token {
        final String text;
        final int at;
        /** The place after it. */
        int to;

        final boolean word;
        /** Whether it is the first on its line. */
        final boolean first;
        /** The bracket before what a text names: {@code "$name"}. */
        boolean template;

        Token(String text, int at, boolean word, boolean first) {
            this.text = text;
            this.at = at;
            this.to = at + text.length();
            this.word = word;
            this.first = first;
        }

        boolean is(String other) {
            return text.equals(other);
        }

        @Override
        public String toString() {
            return text;
        }
    }

    /** An annotation as it is written. */
    public static final class Annotation {
        /** What it is said of: the field of {@code @field:Size}, or nothing. */
        public String target = "";
        /** It, from its @ on and without the target, on one line and without its comments. */
        public String text = "";
        /** Where it stands, and the place after it. */
        public int at;

        public int to;
        /** Whether it is one of several in brackets: {@code @[A B]}. */
        public boolean grouped;
    }

    /** What a class extends or implements. */
    public static final class Supertype {
        public String name;
        /** Whether its constructor is called: a class, not an interface. */
        public boolean called;
        /** Whether it is implemented by another object (by). */
        boolean delegated;
        /** What is between its angles, and between the brackets of the call; and where the latter stands. */
        public String typeArguments = "";

        public String arguments = "";
        public int argumentsAt = -1;
        public int argumentsTo = -1;
    }

    /** A property of the primary constructor, or a member of a class: property, function, init, constructor or type. */
    public static final class Member {
        public String kind;
        public String name = "";
        public List<String> modifiers = new ArrayList<String>();
        List<String> annotations = new ArrayList<String>();
        public List<Annotation> written = new ArrayList<Annotation>();
        /** The type a property says, without the annotations in it, or that of the literal it is given; empty for another. */
        public String type = "";
        /** Whether it is one of another class (String.), without a place for a value. */
        public boolean extended;
        /** Whether a property keeps a value: it has one from the start, is given one, or has an accessor that is not written. */
        public boolean state;
        /** Whether another object keeps it (by). */
        public boolean delegated;
        /** The value of a val that is the same for each object of the class: a literal, or the logger of a class. */
        boolean constant;
        /** Where its val, var or fun stands, and the open or final before it, or -1. */
        int at;

        int openAt = -1;
        int finalAt = -1;
        /** Where the word stands that says who may set it (private set), or -1, and the word. */
        int setterAt = -1;

        String setter = "";
        /** What a constructor in the class's braces hands to that of the superclass; null for another member. */
        public String handed;
        /** Its words from its keyword on, the same as one text, and without the body of a function and the setter's word. */
        List<Token> tokens = Collections.emptyList();

        String text = "";
        String signature = "";

        public boolean has(String modifier) {
            return modifiers.contains(modifier);
        }
    }

    /** A class, an object or an interface. */
    public static final class Declared {
        public String kind;
        public String name = "";
        public List<String> modifiers = new ArrayList<String>();
        List<String> annotations = new ArrayList<String>();
        public List<Annotation> written = new ArrayList<Annotation>();
        /** The properties among the parameters of its constructor, the names of all of them, and where those stand. */
        public List<Member> parameters = new ArrayList<Member>();

        public List<String> parameterNames = new ArrayList<String>();
        public int parametersAt = -1;
        public int parametersTo = -1;
        public List<Supertype> supertypes = new ArrayList<Supertype>();
        /** Where the first of its annotations and modifiers stands. */
        public int startAt;
        /** Where the word class stands, and the open before it, or -1. */
        int at;

        int openAt = -1;
        private int from = -1;
        private int to = -1;
        List<Token> body = Collections.emptyList();
    }

    private static final Set<String> MODIFIERS =
            words("public private protected internal open final abstract override lateinit const inline"
                    + " noinline crossinline suspend tailrec operator infix external sealed data inner enum annotation companion"
                    + " value vararg expect actual");
    private static final Set<String> TYPES = words("class interface object");
    private static final Set<String> VISIBILITY = words("public private protected internal");

    /** After one of these a line goes on. */
    private static final Set<String> GOES_ON =
            words("= , ( [ { . ?. ?: && || + - * / % < == != === !== -> : :: ! .. & else return by"
                    + " is as in throw += -= *= /=");

    /** Before one of these, first on its line, the line before goes on. */
    private static final Set<String> CONTINUES = words(". ?. ?: && || else as = by where -> catch finally");

    private static final String[] SIGNS = {
        "===", "!==", "==", "!=", "&&", "||", "?.", "?:", "::", "->", "..", "!!", "++", "--", "+=", "-=", "*=", "/="
    };

    private final String source;
    private final List<Token> tokens = new ArrayList<Token>();
    private boolean first = true;

    private String packageName = "";
    /** The simple name, or its alias, to the full one; and the packages imported whole. */
    private final Map<String, String> imports = new HashMap<String, String>();

    private final List<String> packages = new ArrayList<String>();
    private final List<Declared> types = new ArrayList<Declared>();
    /** The place of the package line, and the one after the imports; and how many declarations come then. */
    private int head;

    private int start;
    private int declarations;

    private static Set<String> words(String text) {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(text.split(" ", -1))));
    }

    private KotlinSource(String source) {
        this.source = source;
    }

    /** Reads a file; NotUnderstood for one with a form this does not know. */
    public static KotlinSource of(String source) {
        KotlinSource out = new KotlinSource(source);
        out.words(0, false);
        out.brackets();
        out.file();
        return out;
    }

    public String packageName() {
        return packageName;
    }

    /** The full name by the simple one, or by its alias, of what is imported by name. */
    public Map<String, String> imports() {
        return Collections.unmodifiableMap(imports);
    }

    public List<Declared> types() {
        return types;
    }

    /** The classes in the file, and those in them. */
    List<Declared> allTypes() {
        List<Declared> out = new ArrayList<Declared>(types);
        for (int i = 0; i < out.size(); i++) {
            for (Member m : members(out.get(i))) if (m.kind.equals("type")) out.add(declared.get(m));
        }
        return out;
    }

    /** How many classes, functions and properties the file has, those in a class not counted. */
    int declarations() {
        return declarations;
    }

    /** What the file imports: each name, with what it is called here, and the packages imported whole. */
    Set<String> imported() {
        Set<String> out = new HashSet<String>();
        for (String each : packages) out.add(each + ".*");
        for (Map.Entry<String, String> each : imports.entrySet()) out.add(each.getValue() + " as " + each.getKey());
        return out;
    }

    /** The words of the file beside its package and its imports, whatever the layout, without the word open. */
    List<String> code() {
        List<String> out = new ArrayList<String>();
        int to = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            // What a template names stands in its text.
            if ((i >= head && i < start) || t.at < to || word(i, "open") || lastComma(i, tokens.size())) continue;
            out.add(source.substring(t.at, t.to));
            to = t.to;
        }
        return out;
    }

    /** The class, object or interface a member is; null for another member. */
    public Declared typeOf(Member m) {
        return declared.get(m);
    }

    /** The class of that name in the file, not in another; null without one. */
    public Declared type(String name) {
        for (Declared d : types) if (d.name.equals(name)) return d;
        return null;
    }

    /** The full names a name in this file may stand for, the surest first. */
    List<String> fullNames(String name) {
        int dot = name.indexOf('.');
        String head = dot < 0 ? name : name.substring(0, dot);
        List<String> out = new ArrayList<String>();
        if (imports.containsKey(head)) {
            out.add(imports.get(head) + name.substring(head.length()));
            return out;
        }
        if (dot > 0) out.add(name);
        out.add(packageName.isEmpty() ? name : packageName + "." + name);
        for (String each : packages) out.add(each + "." + name);
        // What every file imports.
        out.add("kotlin." + name);
        out.add("java.lang." + name);
        return out;
    }

    // ---- words
    // -------------------------------------------------------------------------------------------------------

    private NotUnderstood refuse(int at) {
        int line = 1;
        for (int i = 0; i < at && i < source.length(); i++) if (source.charAt(i) == '\n') line++;
        int end = source.indexOf('\n', at);
        String rest = at >= source.length()
                ? "the end"
                : source.substring(at, end < 0 ? source.length() : end).trim();
        return new NotUnderstood(line, rest.length() > 40 ? rest.substring(0, 40) + "..." : rest);
    }

    private Token add(String text, int at, boolean word) {
        Token t = new Token(text, at, word, first);
        tokens.add(t);
        first = false;
        return t;
    }

    /** Reads words from i on: to the end, or in a template to the bracket that closes it. */
    private int words(int i, boolean template) {
        int depth = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '\n') {
                first = true;
                i++;
            } else if (Character.isWhitespace(c) || c == (char) 0xFEFF) {
                i++;
            } else if (source.startsWith("//", i)) {
                while (i < n && source.charAt(i) != '\n') i++;
            } else if (source.startsWith("/*", i)) {
                i = comment(i);
            } else if (c == '"') {
                i = text(i);
            } else if (c == '\'') {
                i = character(i);
            } else if (c == '`') {
                int end = source.indexOf('`', i + 1);
                if (end < 0) throw refuse(i);
                add(source.substring(i + 1, end), i, true).to = end + 1;
                i = end + 1;
            } else if (Character.isJavaIdentifierStart(c) && c != '$') {
                int end = i;
                while (end < n && Character.isJavaIdentifierPart(source.charAt(end)) && source.charAt(end) != '$')
                    end++;
                // this@Card, return@each: one word.
                if (end + 1 < n
                        && source.charAt(end) == '@'
                        && Character.isJavaIdentifierStart(source.charAt(end + 1))) {
                    end++;
                    while (end < n && Character.isJavaIdentifierPart(source.charAt(end))) end++;
                }
                add(source.substring(i, end), i, true);
                i = end;
            } else if (Character.isDigit(c)) {
                int end = i;
                while (end < n
                        && (Character.isLetterOrDigit(source.charAt(end))
                                || source.charAt(end) == '_'
                                || (source.charAt(end) == '.'
                                        && end + 1 < n
                                        && Character.isDigit(source.charAt(end + 1))))) end++;
                add("0", i, false).to = end;
                i = end;
            } else {
                if (template && c == '{') depth++;
                if (template && c == '}' && depth-- == 0) return i + 1;
                i = sign(i);
            }
        }
        if (template) throw refuse(n);
        return i;
    }

    private int sign(int i) {
        for (String s : SIGNS) {
            if (source.startsWith(s, i)) {
                add(s, i, false);
                return i + s.length();
            }
        }
        if ("()[]{}<>.,;:=@?!+-*/%&".indexOf(source.charAt(i)) < 0) throw refuse(i);
        add(source.substring(i, i + 1), i, false);
        return i + 1;
    }

    private int comment(int i) {
        int start = i;
        int depth = 0;
        while (i < source.length()) {
            if (source.startsWith("/*", i)) {
                depth++;
                i += 2;
            } else if (source.startsWith("*/", i)) {
                i += 2;
                if (--depth == 0) return i;
            } else {
                if (source.charAt(i) == '\n') first = true;
                i++;
            }
        }
        throw refuse(start);
    }

    private int character(int i) {
        int end = i + 1;
        if (end < source.length() && source.charAt(end) == '\\') end++;
        end = source.indexOf('\'', end + 1);
        if (end < 0 || end - i > 8 || source.substring(i, end).indexOf('\n') >= 0) throw refuse(i);
        add("''", i, false).to = end + 1;
        return end + 1;
    }

    private int text(int i) {
        boolean raw = source.startsWith("\"\"\"", i);
        int start = i;
        Token text = add("\"\"", i, false);
        i += raw ? 3 : 1;
        while (i < source.length()) {
            char c = source.charAt(i);
            if (raw && source.startsWith("\"\"\"", i)) {
                i += 3;
                while (i < source.length() && source.charAt(i) == '"') i++;
                text.to = i;
                return i;
            }
            if (!raw && c == '"') {
                text.to = i + 1;
                return i + 1;
            }
            if (!raw && c == '\n') break;
            if (!raw && c == '\\') {
                i += 2;
            } else if (c == '$' && source.startsWith("${", i)) {
                add("(", i, false).template = true;
                i = words(i + 2, true);
                add(")", i - 1, false);
            } else if (c == '$' && i + 1 < source.length() && Character.isJavaIdentifierStart(source.charAt(i + 1))) {
                int end = i + 1;
                while (end < source.length()
                        && source.charAt(end) != '$'
                        && Character.isJavaIdentifierPart(source.charAt(end))) end++;
                add("(", i, false).template = true;
                add(source.substring(i + 1, end), i + 1, true);
                add(")", end, false);
                i = end;
            } else {
                i++;
            }
        }
        throw refuse(start);
    }

    /** Each bracket has its other. */
    private void brackets() {
        List<Token> open = new ArrayList<Token>();
        for (Token t : tokens) {
            if (t.word) continue;
            if (t.is("(") || t.is("[") || t.is("{")) open.add(t);
            if (!t.is(")") && !t.is("]") && !t.is("}")) continue;
            Token other = open.isEmpty() ? null : open.remove(open.size() - 1);
            if (other == null || "([{".indexOf(other.text) != ")]}".indexOf(t.text)) throw refuse(t.at);
        }
        if (!open.isEmpty()) throw refuse(open.get(0).at);
    }

    // ---- declarations
    // ------------------------------------------------------------------------------------------------

    private Token at(int i) {
        return i < tokens.size() ? tokens.get(i) : new Token("", source.length(), false, true);
    }

    private NotUnderstood refuseToken(int i) {
        return refuse(at(i).at);
    }

    private boolean sign(int i, String text) {
        return !at(i).word && at(i).is(text);
    }

    private boolean word(int i, String text) {
        return at(i).word && at(i).is(text);
    }

    /** The place after the bracket that closes the one at i. */
    private int after(int i) {
        int depth = 0;
        for (int k = i; k < tokens.size(); k++) {
            if (sign(k, "(") || sign(k, "[") || sign(k, "{")) depth++;
            if ((sign(k, ")") || sign(k, "]") || sign(k, "}")) && --depth == 0) return k + 1;
        }
        throw refuseToken(i);
    }

    /** The place after type arguments, {@code <A, B<C>>}; a sign that is none in them is refused. */
    private int afterAngles(int i) {
        int depth = 0;
        for (int k = i; k < tokens.size(); ) {
            if (sign(k, "<")) depth++;
            if (sign(k, ">") && --depth == 0) return k + 1;
            if (sign(k, "(")) {
                k = after(k);
                continue;
            }
            if (!at(k).word && "<>,.?*:->@&".indexOf(at(k).text) < 0) throw refuseToken(k);
            k++;
        }
        throw refuseToken(i);
    }

    private void file() {
        int i = 0;
        while (sign(i, "@") && word(i + 1, "file")) i = annotation(i, new Member());
        head = i;
        if (word(i, "package")) {
            StringBuilder name = new StringBuilder();
            i = dotted(i + 1, name);
            packageName = name.toString();
        }
        while (sign(i, ";") || word(i, "import")) {
            if (sign(i, ";")) {
                i++;
                continue;
            }
            StringBuilder name = new StringBuilder();
            i = dotted(i + 1, name);
            if (sign(i, ".") && sign(i + 1, "*")) {
                packages.add(name.toString());
                i += 2;
            } else if (word(i, "as")) {
                imports.put(at(i + 1).text, name.toString());
                i += 2;
            } else {
                imports.put(name.substring(name.lastIndexOf(".") + 1), name.toString());
            }
        }
        start = i;
        List<Member> all = members(i, tokens.size());
        declarations = all.size();
        for (Member m : all) if (m.kind.equals("type")) types.add(declared.get(m));
    }

    private final Map<Member, Declared> declared = new HashMap<Member, Declared>();

    private int dotted(int i, StringBuilder name) {
        if (!at(i).word) throw refuseToken(i);
        name.append(at(i++).text);
        while (sign(i, ".") && at(i + 1).word) {
            name.append('.').append(at(i + 1).text);
            i += 2;
        }
        return i;
    }

    /** An annotation, {@code @field:Size(max = 3)} or {@code @[A B]}: it goes to the member's. */
    private int annotation(int i, Member of) {
        Annotation a = new Annotation();
        a.at = at(i++).at;
        if (at(i).word && sign(i + 1, ":") && !sign(i + 1, "::")) {
            a.target = at(i).text;
            i += 2;
        }
        if (!sign(i, "[")) return named(i, a, of);
        int end = after(i);
        for (int k = i + 1; k < end - 1; ) {
            Annotation each = new Annotation();
            each.target = a.target;
            each.grouped = true;
            each.at = at(k).at;
            k = named(k, each, of);
        }
        return end;
    }

    private int named(int i, Annotation a, Member of) {
        int from = i;
        StringBuilder name = new StringBuilder();
        i = dotted(i, name);
        if (sign(i, "<")) i = afterAngles(i);
        // Its arguments stand beside it.
        if (sign(i, "(") && !at(i).first) i = after(i);
        a.text = "@" + written(from, i);
        a.to = at(i - 1).to;
        of.written.add(a);
        of.annotations.add(name.substring(name.lastIndexOf(".") + 1));
        return i;
    }

    /** What is written there, on one line: without comments, and without the comma after the last of several lines. */
    private String written(int from, int to) {
        StringBuilder out = new StringBuilder();
        int end = at(from).at;
        for (int k = from; k < to; k++) {
            Token t = at(k);
            // What a text names is in the text.
            if (t.at < end) continue;
            boolean closes = sign(k, ")") || sign(k, "]");
            if (!lastComma(k, to)) {
                if (t.at > end && !closes && !sign(k - 1, "(") && !sign(k - 1, "[")) out.append(' ');
                out.append(source, t.at, t.to);
            }
            end = t.to;
        }
        return out.toString();
    }

    /** A type without the annotations and the variance in it: {@code MutableList<Color>}. */
    private String typeText(int from, int to) {
        StringBuilder out = new StringBuilder();
        for (int k = from; k < to; ) {
            if (sign(k, "@")) {
                k = annotation(k, new Member());
            } else if ((word(k, "out") || word(k, "in")) && at(k + 1).word) {
                k++;
            } else {
                out.append(written(k, k + 1)).append(sign(k, ",") ? " " : "");
                k++;
            }
        }
        return out.toString();
    }

    /** Whether the token is the comma a formatter writes after the last of several lines. */
    private boolean lastComma(int k, int to) {
        return sign(k, ",") && k + 1 < to && (sign(k + 1, ")") || sign(k + 1, "]"));
    }

    /** The members of a class, body for its braces' inside; of an enumeration those after its values. */
    public List<Member> members(Declared of) {
        int from = of.from;
        if (from >= 0 && of.modifiers.contains("enum")) {
            while (from < of.to && !sign(from, ";")) from = sign(from, "(") || sign(from, "{") ? after(from) : from + 1;
        }
        return from < 0 ? Collections.<Member>emptyList() : members(from, of.to);
    }

    private List<Member> members(int i, int end) {
        List<Member> out = new ArrayList<Member>();
        while (i < end) {
            if (sign(i, ";")) {
                i++;
                continue;
            }
            Member m = new Member();
            int start = at(i).at;
            i = prefix(i, m);
            Token t = at(i);
            m.at = t.at;
            int from = i;
            if (word(i, "val") || word(i, "var")) {
                i = property(i, end, m);
            } else if (word(i, "fun") && word(i + 1, "interface")) {
                i = type(i + 1, end, m);
            } else if (word(i, "fun")) {
                i = function(i, end, m);
            } else if (t.word && TYPES.contains(t.text)) {
                i = type(i, end, m);
            } else if (word(i, "init") && sign(i + 1, "{")) {
                m.kind = "init";
                i = after(i + 1);
            } else if (word(i, "constructor") && sign(i + 1, "(")) {
                i = constructor(i, m);
            } else if (word(i, "typealias")) {
                m.kind = "typealias";
                i = expression(i + 1, end);
            } else {
                throw refuseToken(i);
            }
            if (i > end) throw refuseToken(from);
            if (declared.containsKey(m)) declared.get(m).startAt = start;
            m.tokens = Collections.unmodifiableList(new ArrayList<Token>(tokens.subList(from, i)));
            m.text = texts(from, i);
            // One declaration ends where another may begin: on a line of its own, after a semicolon, or after a body.
            if (i < end && !at(i).first && !sign(i, ";") && !sign(i - 1, "}")) throw refuseToken(i);
            out.add(m);
        }
        return out;
    }

    /** The annotations and modifiers of a declaration. */
    private int prefix(int i, Member m) {
        while (true) {
            if (sign(i, "@")) {
                i = annotation(i, m);
            } else if (at(i).word && MODIFIERS.contains(at(i).text)) {
                if (at(i).is("final")) m.finalAt = at(i).at;
                if (at(i).is("open")) m.openAt = at(i).at;
                m.modifiers.add(at(i++).text);
            } else {
                return i;
            }
        }
    }

    private int type(int i, int end, Member m) {
        Declared d = new Declared();
        d.kind = at(i).text;
        d.at = at(i).at;
        d.openAt = m.openAt;
        d.modifiers = m.modifiers;
        d.annotations = m.annotations;
        d.written = m.written;
        m.kind = "type";
        i++;
        if (at(i).word && !at(i).first) d.name = at(i++).text;
        else if (!d.kind.equals("object")) throw refuseToken(i);
        m.name = d.name;
        if (sign(i, "<")) i = afterAngles(i);
        int start = i;
        Member constructor = new Member();
        i = prefix(i, constructor);
        if (word(i, "constructor")) i++;
        // Those of the next declaration, of a class without a body.
        else if (i != start) return declared(m, d, start);
        if (sign(i, "(") && d.kind.equals("class")) {
            int close = after(i);
            d.parametersAt = at(i).to;
            d.parametersTo = at(close - 1).at;
            parameters(i + 1, close - 1, d);
            i = close;
        }
        if (sign(i, ":")) i = supertypes(i + 1, d);
        if (word(i, "where")) while (i < end && !sign(i, "{") && !(at(i).first && !sign(i - 1, ","))) i++;
        if (i < end && sign(i, "{")) {
            int close = after(i);
            d.from = i + 1;
            d.to = close - 1;
            d.body = Collections.unmodifiableList(new ArrayList<Token>(tokens.subList(d.from, d.to)));
            i = close;
        }
        return declared(m, d, i);
    }

    private int declared(Member m, Declared d, int i) {
        declared.put(m, d);
        return i;
    }

    /** The parameters of a primary constructor, and the properties among them. */
    private void parameters(int i, int end, Declared d) {
        while (i < end) {
            Member m = new Member();
            i = prefix(i, m);
            boolean property = word(i, "val") || word(i, "var");
            m.at = at(i).at;
            if (property) i++;
            if (!at(i).word || !sign(i + 1, ":")) throw refuseToken(i);
            m.name = at(i).text;
            m.tokens = Collections.singletonList(at(i));
            int from = i + 2;
            i = typeName(from, end);
            m.type = typeText(from, i);
            if (sign(i, "=")) while (i < end && !sign(i, ",")) i = afterPart(i);
            if (i < end && !sign(i++, ",")) throw refuseToken(i - 1);
            d.parameterNames.add(m.name);
            if (!property) continue;
            m.kind = "property";
            m.state = true;
            d.parameters.add(m);
        }
    }

    /** The place after a part of a value: a bracket with what is in it, the type arguments of a call, or a token. */
    private int afterPart(int i) {
        if (sign(i, "(") || sign(i, "[") || sign(i, "{")) return after(i);
        if (sign(i, "<") && at(i - 1).word) {
            try {
                int end = afterAngles(i);
                if (sign(end, "(")) return after(end);
            } catch (NotUnderstood e) {
                // Smaller than, then.
                return i + 1;
            }
        }
        return i + 1;
    }

    private int supertypes(int i, Declared d) {
        while (true) {
            Supertype s = new Supertype();
            while (sign(i, "@")) i = annotation(i, new Member());
            StringBuilder name = new StringBuilder();
            i = dotted(i, name);
            s.name = name.toString();
            if (sign(i, "<")) {
                int from = i + 1;
                i = afterAngles(i);
                s.typeArguments = typeText(from, i - 1);
            }
            if (sign(i, "(")) {
                int from = i + 1;
                s.called = true;
                i = after(i);
                s.arguments = written(from, i - 1);
                s.argumentsAt = at(from - 1).to;
                s.argumentsTo = at(i - 1).at;
            }
            if (word(i, "by")) {
                s.delegated = true;
                while (i < tokens.size() && !sign(i, ",") && !sign(i, "{") && !(at(i).first && !goesOn(i))) {
                    i = sign(i, "(") || sign(i, "[") ? after(i) : i + 1;
                }
            }
            d.supertypes.add(s);
            if (!sign(i, ",")) return i;
            i++;
        }
    }

    private int constructor(int i, Member m) {
        m.kind = "constructor";
        i = after(i + 1);
        if (sign(i, ":")) {
            if (!word(i + 1, "this") && !word(i + 1, "super")) throw refuseToken(i + 1);
            if (word(i + 1, "super")) m.handed = written(i + 3, after(i + 2) - 1);
            i = after(i + 2);
        }
        return sign(i, "{") ? after(i) : i;
    }

    /** The name of a property or a function, after what it extends (String.) and its type parameters. */
    private int name(int i, Member m) {
        if (sign(i, "<")) i = afterAngles(i);
        if (!at(i).word) throw refuseToken(i);
        m.name = at(i++).text;
        while (true) {
            int k = i;
            if (sign(k, "<")) k = afterAngles(k);
            if (sign(k, "?")) k++;
            if ((!sign(k, ".") && !sign(k, "?.")) || !at(k + 1).word) return i;
            m.name = at(k + 1).text;
            m.extended = true;
            i = k + 2;
        }
    }

    private int function(int i, int end, Member m) {
        int start = i;
        m.kind = "function";
        i = name(i + 1, m);
        if (!sign(i, "(")) throw refuseToken(i);
        i = after(i);
        if (sign(i, ":")) i = typeName(i + 1, end);
        if (word(i, "where")) while (i < end && !sign(i, "{") && !sign(i, "=")) i++;
        m.signature = texts(start, i);
        if (sign(i, "{")) return after(i);
        return sign(i, "=") ? expression(i + 1, end) : i;
    }

    private int property(int i, int end, Member m) {
        int start = i;
        boolean var = word(i, "var");
        m.kind = "property";
        i = name(i + 1, m);
        if (sign(i, ":")) {
            int from = i + 1;
            i = typeName(from, end);
            m.type = typeText(from, i);
        }
        boolean value = false;
        if (sign(i, "=") || word(i, "by")) {
            int from = i + 1;
            value = true;
            m.delegated = word(i, "by");
            m.constant = !var;
            i = expression(from, end);
            m.constant = m.constant && constant(from, i);
            if (m.type.isEmpty() && !m.delegated) m.type = literal(from, i);
        }
        int own = 0;
        StringBuilder signature = new StringBuilder(texts(start, i));
        boolean kept = value || m.has("lateinit");
        while (i < end) {
            Member accessor = new Member();
            int k = prefix(sign(i, ";") ? i + 1 : i, accessor);
            if ((!word(k, "get") && !word(k, "set"))
                    || (!sign(k + 1, "(") && !at(k + 1).first && k + 1 < end && !sign(k + 1, ";"))) break;
            if (word(k, "set") && !accessor.modifiers.isEmpty()) {
                if (accessor.modifiers.size() > 1 || !accessor.annotations.isEmpty()) throw refuseToken(i);
                m.setterAt = at(k - 1).at;
                m.setter = accessor.modifiers.get(0);
            }
            int from = ++k;
            if (sign(k, "(") && !at(k).first) {
                k = after(k);
                if (sign(k, ":")) k = typeName(k + 1, end);
                k = sign(k, "{") ? after(k) : sign(k, "=") ? expression(k + 1, end) : k;
                own++;
                for (Token t : tokens.subList(from, k)) if (t.word && t.is("field")) kept = true;
            }
            signature.append(' ').append(at(from - 1).text).append(texts(from, k));
            i = k;
        }
        m.state = !m.extended && !m.has("abstract") && (kept || own < (var ? 2 : 1));
        m.signature = signature.toString();
        return i;
    }

    /** The type of a literal; empty for another value. */
    private String literal(int i, int end) {
        if (sign(i, "-")) i++;
        if (end - i != 1) return "";
        if (word(i, "true") || word(i, "false")) return "Boolean";
        if (sign(i, "\"\"")) return "String";
        if (sign(i, "''")) return "Char";
        if (!sign(i, "0")) return "";
        String number = source.substring(at(i).at, at(i).to).toUpperCase(java.util.Locale.ROOT);
        if (number.endsWith("L")) return "Long";
        if (number.startsWith("0X") || number.startsWith("0B")) return number.contains("U") ? "" : "Int";
        if (number.endsWith("U")) return "";
        if (number.endsWith("F")) return "Float";
        return number.contains(".") || number.contains("E") ? "Double" : "Int";
    }

    /** Whether the value is the same in each object: a literal, or getLogger(Card::class.java). */
    private boolean constant(int i, int end) {
        if (sign(i, "-")) i++;
        if (end - i == 1) return !at(i).word || at(i).is("true") || at(i).is("false") || at(i).is("null");
        while (at(i).word && sign(i + 1, ".")) i += 2;
        if (!word(i, "getLogger") || !sign(i + 1, "(") || after(i + 1) != end) return false;
        if (!at(i + 2).word
                || !Character.isUpperCase(at(i + 2).text.charAt(0))
                || !sign(i + 3, "::")
                || !word(i + 4, "class")) return false;
        return i + 6 == end || (sign(i + 5, ".") && word(i + 6, "java") && i + 8 == end);
    }

    private String texts(int from, int to) {
        StringBuilder out = new StringBuilder();
        for (int k = from; k < to; k++) {
            if (lastComma(k, to)) continue;
            out.append(' ').append(source, at(k).at, at(k).to);
        }
        return out.toString();
    }

    /** Whether the line before goes on with the token at i, the first of its own. */
    private boolean goesOn(int i) {
        return GOES_ON.contains(at(i - 1).text) || CONTINUES.contains(at(i).text);
    }

    /** The end of a type: before a value, a body, an accessor on the same line, or the next line. */
    private int typeName(int i, int end) {
        int angles = 0;
        for (int from = i; i < end; ) {
            Token t = at(i);
            if (angles == 0 && i > from) {
                if (sign(i, "=") || sign(i, "{") || sign(i, ";") || word(i, "by") || word(i, "where")) return i;
                if (sign(i, ",")) return i;
                if (t.first && !goesOn(i)) return i;
                if (t.word && (word(i, "get") || word(i, "set") || VISIBILITY.contains(t.text))) return i;
            }
            if (sign(i, "<")) angles++;
            if (sign(i, ">")) angles--;
            if (sign(i, "(") || sign(i, "[")) {
                i = after(i);
                continue;
            }
            if (!t.word && !sign(i, "@") && "<>,.?*->&:".indexOf(t.text) < 0) throw refuseToken(i);
            i++;
        }
        return i;
    }

    /** The end of a value: a semicolon, an accessor's word on its line, or a line that does not go on. */
    private int expression(int i, int end) {
        for (int from = i; i < end; ) {
            if (sign(i, ";")) return i;
            // What an if does may stand on the next line.
            if (word(i, "if") && sign(i + 1, "(")) {
                from = after(i + 1);
                i = from;
                continue;
            }
            if (i > from && at(i).first && !goesOn(i)) return i;
            if (i > from && VISIBILITY.contains(at(i).text) && word(i + 1, "set")) return i;
            i = sign(i, "(") || sign(i, "[") || sign(i, "{") ? after(i) : i + 1;
        }
        return i;
    }
}
