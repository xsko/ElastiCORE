package io.elasticore.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The order of a folder's files is the file system's: Windows gives them by name, Linux as it likes. What takes one by its
 * place - the first, the last, a list compared with another - has them sorted before (FileOrder, Arrays.sort, sorted()),
 * or holds by a test on one machine and by chance on the next. A folder that is walked through whole is none of this.
 */
class ListingOrderTest {

    private static final Pattern NUMBER = Pattern.compile("\\d+|.*(length|size\\(\\)) - \\d+");

    @Test
    @DisplayName(
            "no file of a folder is taken by its place in a listing nobody sorted, in the sources and the tests of any module")
    void noneIsTakenByItsPlace() throws IOException {
        File[] modules = new File("..").listFiles(File::isDirectory);
        assertTrue(modules != null && modules.length > 5, "runs from the elasticore-base directory");
        List<String> found = new ArrayList<String>();
        int sources = 0;
        for (File module : modules) {
            for (String part : new String[] {"src/main/java", "src/test/java", "tests"}) {
                Path root = new File(module, part).toPath();
                if (!Files.isDirectory(root)) continue;
                List<Path> files;
                try (Stream<Path> walk = Files.walk(root)) {
                    files = walk.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
                }
                for (Path f : files) {
                    String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                    if (f.getFileName().toString().equals("ListingOrderTest.java") || !lists(text)) continue;
                    sources++;
                    for (String at : byPlace(text)) found.add(module.getName() + "/" + root.relativize(f) + at);
                }
            }
        }
        assertTrue(sources > 20, "only " + sources + " sources list a folder");
        Collections.sort(found);
        assertEquals("", String.join("\n", found), "sort it first: FileOrder.list(dir), Arrays.sort(files), .sorted()");
    }

    @Test
    @DisplayName(
            "what is taken by its place is found; one that is sorted, alone, looked for by name or walked through is not")
    void whatIsFound() {
        assertEquals(1, found("File[] f = dir.listFiles(); use(f[0]);"));
        assertEquals(1, found("use(dir.listFiles()[0]);"));
        assertEquals(1, found("String[] f = dir.list(); use(f[f.length - 1]);"));
        assertEquals(1, found("assertEquals(Arrays.asList(\"a\", \"b\"), Arrays.asList(dir.list()));"));
        assertEquals(1, found("Files.list(dir).findFirst();"));
        assertEquals(1, found("Files.walk(dir).filter(p -> p.toString().endsWith(\".sql\")).findFirst();"));
        assertEquals(
                1, found("Stream<Path> all = Files.walk(dir); all.filter(p -> p.endsWith(\".sql\")).findFirst();"));
        assertEquals(1, found("List<Path> f = Files.walk(dir).collect(Collectors.toList()); use(f.get(1));"));

        assertEquals(0, found("File[] f = dir.listFiles(); Arrays.sort(f); use(f[0]);"));
        assertEquals(0, found("File[] f = FileOrder.sorted(dir.listFiles()); use(f[0]);"));
        assertEquals(0, found("File[] f = dir.listFiles(); assertEquals(1, f.length); use(f[0]);"));
        assertEquals(0, found("File[] f = dir.listFiles(); for (File one : f) use(one);"));
        assertEquals(0, found("File[] f = dir.listFiles(); for (int i = 0; i < f.length; i++) use(f[i]);"));
        assertEquals(0, found("assertEquals(Arrays.asList(\"V1.sql\"), Arrays.asList(dir.list()), log);"));
        assertEquals(0, found("assertEquals(1, dir.list().length, Arrays.toString(dir.list()));"));
        assertEquals(0, found("assertEquals(names, new TreeSet<String>(Arrays.asList(dir.list())));"));
        assertEquals(0, found("Files.walk(dir).filter(p -> p.toString().endsWith(\".sql\")).sorted().findFirst();"));
        assertEquals(0, found("Files.walk(dir).filter(p -> p.getFileName().toString().equals(name)).findFirst();"));
        assertEquals(0, found("Files.walk(dir).filter(p -> p.toString().endsWith(\"model/Order.java\")).findFirst();"));
        assertEquals(0, found("List<Path> f = Files.walk(dir).sorted().collect(Collectors.toList()); use(f.get(1));"));
    }

    private static int found(String statements) {
        return byPlace("class A { void a() throws Exception { " + statements + " } }")
                .size();
    }

    private static boolean lists(String text) {
        return Pattern.compile("\\.(listFiles|list|walk|find)\\(").matcher(text).find();
    }

    /** ":12: files[0]" for each place. */
    private static List<String> byPlace(String source) {
        CompilationUnit unit = new JavaParser(
                        new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17))
                .parse(source)
                .getResult()
                .orElseThrow(() -> new AssertionError("not read: " + source));
        List<String> out = new ArrayList<String>();
        for (MethodCallExpr call : unit.findAll(MethodCallExpr.class)) {
            if (!listing(call)) continue;
            // What is done with it: the calls behind it, dir.listFiles().length, and what these are given to.
            Node whole = call;
            boolean sorted = false;
            boolean named = false;
            while (true) {
                Node up = whole.getParentNode().orElse(null);
                if (up instanceof MethodCallExpr) {
                    MethodCallExpr on = (MethodCallExpr) up;
                    sorted |= on.getNameAsString().equals("sorted")
                            || on.getNameAsString().equals("sort");
                    named |= on.getNameAsString().equals("filter") && byName(on);
                    if (on.getNameAsString().matches("findFirst|findAny") && !sorted && !named) {
                        out.add(at(on));
                        break;
                    }
                    if (on.getNameAsString().equals("assertEquals")) {
                        // With one name expected it is alone.
                        boolean one = on.getArgument(0).toString().matches("Arrays\\.asList\\([^,]*\\)");
                        if (!sorted && !one && whole.toString().startsWith("Arrays.asList(")) out.add(at(on));
                        break;
                    }
                    whole = up;
                    continue;
                }
                if (up instanceof ArrayAccessExpr && ((ArrayAccessExpr) up).getName() == whole && !sorted)
                    out.add(at(up));
                if (up instanceof VariableDeclarator && !sorted) {
                    out.addAll(taken((VariableDeclarator) up));
                }
                break;
            }
        }
        return out;
    }

    /** Whether the filter asks for one name - whole, or the end of a path - and not for a kind of file, ".sql". */
    private static boolean byName(MethodCallExpr filter) {
        return Pattern.compile("\\.equals\\(|endsWith\\((?!\"\\.\\w+\"\\))")
                .matcher(filter.toString())
                .find();
    }

    private static boolean listing(MethodCallExpr call) {
        String name = call.getNameAsString();
        String on = call.getScope().map(Expression::toString).orElse("");
        if (on.equals("Files") || on.endsWith(".Files"))
            return Arrays.asList("list", "walk", "find").contains(name);
        return name.equals("listFiles")
                || (name.equals("list") && call.getArguments().isEmpty());
    }

    /** Where the method takes one out of the variable by a number, without having sorted it or found it alone. */
    private static List<String> taken(VariableDeclarator variable) {
        List<String> out = new ArrayList<String>();
        String name = variable.getNameAsString();
        Node method = variable.findAncestor(CallableDeclaration.class).orElse(null);
        if (method == null) return out;
        String text = method.toString();
        String files = Pattern.quote(name);
        if (Pattern.compile("(sort|sorted)\\(" + files + "\\b|\\b" + files + "\\.sort\\(")
                        .matcher(text)
                        .find()
                || Pattern.compile("assertEquals\\(1, " + files + "\\.(length|size\\(\\))")
                        .matcher(text)
                        .find()
                || Pattern.compile("\\b" + files + "\\.(length|size\\(\\)) [!=]= 1\\b")
                        .matcher(text)
                        .find()) return out;
        for (ArrayAccessExpr a : method.findAll(ArrayAccessExpr.class)) {
            if (a.getName().toString().equals(name)
                    && NUMBER.matcher(a.getIndex().toString()).matches()) out.add(at(a));
        }
        for (MethodCallExpr m : method.findAll(MethodCallExpr.class)) {
            // all.filter(...).findFirst(), of a stream that has a name.
            if (m.getNameAsString().matches("findFirst|findAny")
                    && m.toString().startsWith(name + ".")
                    && !m.toString().contains(".sorted(")
                    && !byName(m)) out.add(at(m));
            if (m.getNameAsString().equals("get")
                    && m.getScope().map(Expression::toString).orElse("").equals(name)
                    && m.getArguments().size() == 1
                    && NUMBER.matcher(m.getArgument(0).toString()).matches()) out.add(at(m));
        }
        return out;
    }

    private static String at(Node node) {
        String text = node.toString().replaceAll("\\s+", " ");
        return ":" + node.getBegin().map(p -> p.line).orElse(0) + ": "
                + (text.length() > 120 ? "..." + text.substring(text.length() - 120) : text);
    }
}
