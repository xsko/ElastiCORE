package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** The searches a build turns from a List into a Page, and the lines of the developer's that call them (issue 570). */
public class PagedSearchesTest {

    private static final String SERVICE = "src/main/java/a/service/ShelfCoreService.java";
    private static final String CONTROLLER = "src/main/java/a/control/ShelfController.java";

    private static final String LIST = "public List<ShelfDTO> findBySearch(ShelfSrchDTO searchDTO) {";
    private static final String PAGE = "public Page<ShelfDTO> findBySearch(ShelfSrchDTO searchDTO) {";

    private static List<String> of(String before, String after, String path, String source, String base) {
        Map<String, String> bases = base == null ? Collections.emptyMap() : Collections.singletonMap(path, base);
        return PagedSearches.of(
                Collections.singletonMap(SERVICE, before),
                Collections.singletonMap(SERVICE, after),
                Collections.singletonMap(path, source),
                bases);
    }

    private static List<String> callsIn(String path, String source) {
        return of(LIST, PAGE, path, source, null);
    }

    @Test
    public void eachLineThatCallsItIsSaidInOneMessage() {
        List<String> out = callsIn(
                "src/main/java/a/ShelfReport.java",
                "class ShelfReport {\n    private final ShelfCoreService shelves;\n    /* shelves.findBySearch(\n"
                        + "       in a comment */\n    List<ShelfDTO> all(ShelfSrchDTO s) {\n"
                        + "        return shelves.findBySearch(s);\n    }\n    long count(ShelfSrchDTO s) {\n"
                        + "        return shelves . findBySearch(s).stream().count();\n    }\n}\n");
        assertEquals(1, out.size(), out.toString());
        assertEquals(
                "[elcore3] src/main/java/a/ShelfReport.java: uses findBySearch of ShelfCoreService (line 6, line 9), a"
                        + " List in the 2.x code and a Page in this build's: a loop or .stream() still compiles and sees"
                        + " the first page only. Where every row is needed, call listBySearch(searchDTO)"
                        + " (elasticore-migration-guide.md).",
                out.get(0));
    }

    @Test
    public void theServicesOwnClassAKotlinCallerAndAMethodReference() {
        String extension = "public class ShelfService extends ShelfCoreService {\n    void a(ShelfSrchDTO s) {\n"
                + "        findBySearch(s);\n        super.findBySearch(s);\n        this.findBySearch(s);\n"
                + "        other.findBySearch(s);\n    }\n}\n";
        List<String> out = callsIn("src/main/java/a/service/ShelfService.java", extension);
        assertEquals(1, out.size(), out.toString());
        assertTrue(out.get(0).contains("(line 3, line 4, line 5)"), out.get(0));

        out = callsIn(
                "src/main/kotlin/a/Desk.kt",
                "class Desk(private val shelves: ShelfService) {\n    fun a(s: ShelfSrchDTO) ="
                        + " shelves.findBySearch(s)\n    val f = shelves::findBySearch\n}\n");
        assertEquals(1, out.size(), out.toString());
        assertTrue(out.get(0).contains("(line 2, line 3)"), out.get(0));
    }

    @Test
    public void aChainWrappedOverLinesIsSaidWithTheLineOfTheCall() {
        List<String> out = callsIn(
                "A.java",
                "class A {\n    ShelfCoreService shelves;\n    long a(ShelfSrchDTO s) {\n        return shelves\n"
                        + "                .findBySearch(s)\n                .stream().count();\n    }\n}\n");
        assertEquals(1, out.size(), out.toString());
        assertTrue(out.get(0).contains("(line 5)"), out.get(0));
    }

    @Test
    public void codeOfTheDevelopersInTheServiceItself() {
        String generated =
                "public class ShelfCoreService {\n    " + LIST + "\n    }\n    public ShelfDTO findFirstBySearch"
                        + "(ShelfSrchDTO searchDTO) {\n        List<ShelfDTO> list=findBySearch(searchDTO);\n    }\n";
        // The lines 2.x wrote with a List are not in the code it writes for the model of today, and still not yours.
        String base = "public class ShelfCoreService {\n    " + PAGE + "\n    }\n}\n";
        assertTrue(of(LIST, PAGE, SERVICE, generated + "}\n", base).isEmpty());
        String edited = generated
                + "    long mine(ShelfSrchDTO s) {\n        return findBySearch(s).stream().count();\n    }\n}\n";
        List<String> out = of(LIST, PAGE, SERVICE, edited, base);
        assertEquals(1, out.size(), out.toString());
        assertTrue(out.get(0).contains(SERVICE + ": uses findBySearch of ShelfCoreService (line 8)"), out.get(0));
    }

    @Test
    public void inKotlinTheSuperclassIsTheOneConstructed() {
        String body = " {\n    fun findBySearch(s: ShelfSrchDTO) = 1\n}\n";
        assertTrue(callsIn("Desk.kt", "class Desk(private val shelves: ShelfCoreService)" + body)
                .isEmpty());
        assertEquals(
                1,
                callsIn("Own.kt", "class Own(h: Helper) : ShelfCoreService(h)" + body)
                        .size());
    }

    @Test
    public void nothingIsSaidOfOtherCalls() {
        // Another service's, the other methods of this one, a class that names neither, and a name that only starts so.
        assertTrue(callsIn("A.java", "class A { BookService b; ShelfService s; void a() { b.findBySearch(x); } }\n")
                .isEmpty());
        assertTrue(
                callsIn("B.java", "class B { ShelfService s; void b() { s.listBySearch(x); s.findBySearchKey(x); } }\n")
                        .isEmpty());
        assertTrue(callsIn("C.java", "class C { void c() { s.findBySearch(x); } }\n")
                .isEmpty());
        assertTrue(callsIn("D.java", "class D { void d(ShelfService s) { findBySearch(x); } }\n")
                .isEmpty());
        // A line the 2.x generator wrote is not the developer's; one added to the same file is.
        String base =
                "class ShelfController {\n    ShelfCoreService s;\n    Object a() { return s.findBySearch(x); }\n}\n";
        assertTrue(of(LIST, PAGE, CONTROLLER, base, base).isEmpty());
        String edited = base.replace("}\n}\n", "}\n    Object b() { return s.findBySearch(y); }\n}\n");
        List<String> out = of(LIST, PAGE, CONTROLLER, edited, base);
        assertEquals(1, out.size(), out.toString());
        assertTrue(out.get(0).contains("(line 4)"), out.get(0));
    }

    @Test
    public void onlyWhereTheListBecomesAPage() {
        String caller = "class A { ShelfService s; void a() { s.findBySearch(x); } }\n";
        assertEquals(1, of(LIST, PAGE, "A.java", caller, null).size());
        assertTrue(of(PAGE, PAGE, "A.java", caller, null).isEmpty());
        assertTrue(of(LIST, LIST, "A.java", caller, null).isEmpty());
        // listBySearch, which 2.x writes for an exposed entity beside the Page, is not findBySearch.
        String both = "public List<ShelfDTO> listBySearch(ShelfSrchDTO s) {\n" + PAGE;
        assertTrue(of(both, both, "A.java", caller, null).isEmpty());
        // A service this build writes for the first time had no List before.
        assertTrue(PagedSearches.of(
                        Collections.emptyMap(),
                        Collections.singletonMap(SERVICE, PAGE),
                        Collections.singletonMap("A.java", caller),
                        Collections.emptyMap())
                .isEmpty());
    }

    @Test
    public void aControllerWhoseSearchAnswersAPageIsSaid() {
        Map<String, String> disk = new TreeMap<String, String>();
        Map<String, String> written = new TreeMap<String, String>();
        disk.put(CONTROLLER, "public List<ShelfDTO> search(@RequestBody ShelfSrchDTO searchDTO) {");
        written.put(CONTROLLER, "public Page<ShelfDTO> search(@Valid @RequestBody ShelfSrchDTO searchDTO) {");
        String other = CONTROLLER.replace("Shelf", "Book");
        disk.put(other, "public Page<BookDTO> search(@RequestBody BookSrchDTO searchDTO) {");
        written.put(other, "public Page<BookDTO> search(@Valid @RequestBody BookSrchDTO searchDTO) {");
        List<String> out = PagedSearches.of(disk, written, Collections.emptyMap(), Collections.emptyMap());
        assertEquals(1, out.size(), out.toString());
        assertEquals(
                "[elcore3] " + CONTROLLER
                        + ": its search answers a page object - the rows in \"content\" - where the 2.x"
                        + " code answers an array. Change the clients of that request, or answer the service's"
                        + " listBySearch(searchDTO) there (elasticore-migration-guide.md).",
                out.get(0));
    }
}
