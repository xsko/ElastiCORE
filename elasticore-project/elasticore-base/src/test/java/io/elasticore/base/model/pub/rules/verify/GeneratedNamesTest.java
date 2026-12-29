package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A field may be called as the generated code calls something of its own. elasticore-behavior compiles and searches a
 * model of such fields in every combination; here is what is written instead of the clash.
 */
public class GeneratedNamesTest {

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static String store(String... fields) {
        return lines(
                        "entity:",
                        "  Store:",
                        "    meta: entity @root @editable @expose(20)",
                        "    fields:",
                        "      storeId: long @id @sequence")
                + "      " + String.join("\n      ", fields) + "\n";
    }

    private static void has(String text, String... parts) {
        for (String part : parts) assertTrue(text.contains(part), part + "\n" + text);
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, kotlin"})
    @DisplayName("the value searched for steps aside where its name is one of the method's own, and nowhere else")
    public void theLocalsOfASearch(String architecture, String language) throws Exception {
        String model = store(
                "name: string(20) @search(eq)",
                "q: string(20) @search(eq)",
                "q_: string(20) @search(eq)",
                "sp: string(20) @search(like)",
                "searchDTO: string(20) @search(in)",
                "root: string(20) @search(eq)",
                "c: string(20) @search(eq)",
                "both: \"string(20) @search(words: name, q)\"");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model)) {
            String mapper = p.file("CrmMapper");
            if ("java".equals(language)) {
                has(
                        mapper,
                        "String name = searchDTO.getName();",
                        "String q__ = searchDTO.getQ();",
                        "if(hasValue(q__)){",
                        "c.equal(r.get(\"q\"),q__)",
                        "String q_ = searchDTO.getQ_();",
                        "String sp_ = searchDTO.getSp();",
                        "String searchDTO_ = searchDTO.getSearchDTO();",
                        "String c_ = searchDTO.getC();",
                        "c.equal(r.get(\"c\"),c_)",
                        "String root = searchDTO.getRoot();");
            } else {
                has(
                        mapper,
                        "val name = searchDTO.name",
                        "val q__ = searchDTO.q",
                        "val sp_ = searchDTO.sp",
                        "val c_ = searchDTO.c",
                        "val root = searchDTO.root");
            }
        }
    }

    @Test
    @DisplayName("a joined list's condition has more names of its own")
    public void theLocalsOfAJoinedList() throws Exception {
        String model = lines(
                "entity:",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      root: string(20) @search(eq)",
                "      join: string(20) @search(eq)",
                "      name: string(20) @search(eq)",
                "      shelves: List<Shelf> @OneToMany(mappedBy=\"store\")",
                "  Shelf:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      shelfId: long @id @sequence",
                "      label: string(20)",
                "      store: Store @ManyToOne",
                "dto:",
                "  StoreSrchDTO:",
                "    meta: dto @searchable(entity=Store,pageSize=20)",
                "    fields:",
                "      root: string(20) @search(eq)",
                "      join: string(20) @search(eq)",
                "      name: string(20) @search(eq)",
                "      labels: List<string> @ref(shelves.label) @search(eq)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            has(
                    p.file("CrmMapper"),
                    "String root_ = searchDTO.getRoot();",
                    "String join_ = searchDTO.getJoin();",
                    // In Java's type, like any list of values.
                    "String labelsItem = searchDTO.getLabelsItem();",
                    "String name = searchDTO.getName();");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName("the member of a Q type that holds the relation it continues from steps aside for a field of its name")
    public void theMemberOfAQType(String language) throws Exception {
        String model = store("p: string(20)")
                + lines("  Clerk:", "    meta: entity", "    fields:", "      clerkId: long @id @sequence");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
            String q = p.file("Q");
            if ("java".equals(language)) {
                has(
                        q,
                        "private FieldInfo p_=null;",
                        "public $Store(FieldInfo p) {this.p_=p;}",
                        "\"p\",String.class, null,p_);}");
                has(q, "private FieldInfo p=null;", "public $Clerk(FieldInfo p) {this.p=p;}");
            } else {
                has(q, "private var p_: FieldInfo<*>? = null", "constructor(p: FieldInfo<*>) { this.p_ = p }");
                has(q, "private var p: FieldInfo<*>? = null", "constructor(p: FieldInfo<*>) { this.p = p }");
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java, jpa", "ddd, java, mybatis", "layered, java, mongodb", "layered, kotlin, jpa"})
    @DisplayName("a value object called Size beside the @Size of a text: the annotation is written in full")
    public void aTypeCalledAsAnAnnotation(String architecture, String language, String mode) throws Exception {
        String model = store("name: string(20)!", "size: Size @embedded")
                + lines("  Size:", "    meta: entity @embeddable @dto", "    fields: { wide: int, text: string(9) }");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
            for (String name : new String[] {"Store", "Size", "StoreDTO", "SizeDTO", "StoreSrchDTO"}) {
                String file = p.file(name);
                if (file == null) continue;
                assertFalse(file.contains("import jakarta.validation.constraints.Size"), file);
                assertFalse(file.matches("(?s).*@(field:|get:)?Size\\(.*"), file);
            }
            has(p.file("StoreDTO"), "jakarta.validation.constraints.Size(");
        }
    }

    private static String called(String entity) {
        return lines(
                "entity:",
                "  " + entity + ":",
                "    meta: entity @root @editable @expose(20)",
                "    fields: { theId: long @id @sequence, name: string(20) @search(like) }",
                "  Holder:",
                "    meta: entity @root @editable @expose(20)",
                "    fields: { holderId: long @id @sequence, one: " + entity + " @ManyToOne }");
    }

    @ParameterizedTest
    @CsvSource({"layered, jpa", "ddd, jpa", "layered, mybatis", "ddd, mongodb"})
    @DisplayName("an entity called as a type of Java's is imported where the package of the model is by its wildcard")
    public void aTypeOfJava(String architecture, String mode) throws Exception {
        for (String name : new String[] {"Record", "Currency"}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", called(name))) {
                has(p.file("CrmMapper"), "import io.acme.crm.domain.model." + name + ";");
                assertFalse(p.log.contains("uses another type"), p.log);
            }
        }
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", called("Store"))) {
            assertFalse(p.file("CrmMapper").contains("import io.acme.crm.domain.model.Store;"), p.file("CrmMapper"));
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, jpa", "ddd, jpa", "layered, mybatis", "ddd, mongodb"})
    @DisplayName("one called as a type the code uses itself is said, one called as a word of Java stops the build")
    public void aTypeTheCodeUses(String architecture, String mode) throws Exception {
        String said = ":2: [crm] Page: the generated code uses another type Page itself";
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", called("Page"))) {
            has(p.log, said);
        }
        try (GeneratedProject p = GeneratedProject.ok(
                architecture, "java", mode, "", called("Page").replace(" @expose(20)", ""))) {
            assertFalse(p.log.contains("uses another type"), p.log);
        }
        try (GeneratedProject p = GeneratedProject.of(architecture, "java", mode, "3", "", called("Return"))) {
            has(
                    String.join("\n", p.failures),
                    ":2: [crm] Return: the generated code calls its repository return, which is a word of Java");
        }
        GeneratedProject.ok(architecture, "java", mode, "", called("Return").replace(" @expose(20)", ""))
                .close();
    }

    @ParameterizedTest
    @CsvSource({
        "layered, jpa, Specification, Mapper",
        "ddd, jpa, Repository, Criteria",
        "layered, mybatis, Mapper, Specification",
        "ddd, mybatis, Repository, Join",
        "layered, mongodb, Criteria, Join",
        "ddd, mongodb, Lifecycle, Specification"
    })
    @DisplayName("in Kotlin too: what every file has of Kotlin's own, what the store's code uses, and Kotlin's words")
    public void aTypeKotlinCodeUses(String architecture, String mode, String used, String free) throws Exception {
        String uses = ":2: [crm] %s: the generated code uses another type %s itself";
        for (String name : new String[] {"Page", "Unit", "Collection", used}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", mode, "", called(name))) {
                has(p.log, String.format(uses, name, name));
            }
        }
        // Java's own names, and those another store's code uses, are the entity's here.
        for (String name : new String[] {"Integer", "Record", free}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", mode, "", called(name))) {
                assertFalse(p.log.contains("uses another type"), p.log);
            }
        }
        // Without a repository a page is named nowhere beside it, a Unit is.
        for (String name : new String[] {"Page", "Unit"}) {
            String model = called(name).replaceFirst(" @expose\\(20\\)", "");
            try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", mode, "", model)) {
                assertEquals("Unit".equals(name), p.log.contains(String.format(uses, name, name)), p.log);
            }
        }
        try (GeneratedProject p = GeneratedProject.of(architecture, "kotlin", mode, "3", "", called("When"))) {
            has(
                    String.join("\n", p.failures),
                    ":2: [crm] When: the generated code calls its repository when, which is a word of Kotlin");
        }
        // A word of Java's alone.
        GeneratedProject.ok(architecture, "kotlin", mode, "", called("Case")).close();
    }

    @ParameterizedTest
    @CsvSource({"jpa, true", "mybatis, false"})
    @DisplayName("an enumeration called as a type of Kotlin's the code uses is said")
    public void anEnumerationKotlinCodeUses(String mode, boolean array) throws Exception {
        for (String name : new String[] {"Boolean", "Array", "Unit"}) {
            String model = store("name: string(20)", "kind: " + name)
                    + lines(
                            "enumeration:",
                            "  " + name + ":",
                            "    meta: enum @db(code)",
                            "    fields: { code: string(9) }",
                            "    enum:",
                            "      ONE: 1",
                            "      TWO: 2");
            try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", mode, "", model)) {
                boolean said = "Boolean".equals(name) || ("Array".equals(name) && array);
                assertEquals(said, p.log.contains("the generated code uses another type " + name + " itself"), p.log);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java, jpa", "layered, java, mybatis", "ddd, java, mongodb", "layered, kotlin, jpa"})
    @DisplayName("a word of @search that is no condition is said in every store")
    public void noCondition(String architecture, String language, String mode) throws Exception {
        String model = store("name: string(20) @search(likes)", "note: string(20) @search(like)");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
            has(p.log, "Store.name @search(likes) is not a search condition, so it searches by equality");
            assertFalse(p.log.contains("Store.note"), p.log);
        }
    }

    @Test
    @DisplayName("a field called as a package's first word: what the code names by its package is imported")
    public void packages() throws Exception {
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "jpa", "", store("java: string(20)", "io: string(20)"))) {
            has(p.file("StoreSrchDTO"), "import java.util.Arrays;", "<String>(Arrays.asList(");
        }
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "kotlin", "jpa", "", store("java: string(20)", "io: string(20)"))) {
            has(
                    p.file("Q"),
                    "import io.acme.crm.domain.model.Store\nimport io.acme.crm.domain.model.Store as Store_\n",
                    "FieldInfo(Store_::class.java as Class<T>, \"io\"");
            assertFalse(p.file("Q").contains("(io.acme.crm.domain.model.Store::class"), p.file("Q"));
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", store("name: string(20)"))) {
            has(p.file("Q"), "FieldInfo(io.acme.crm.domain.model.Store::class.java as Class<T>, \"name\"");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName("MyBatis: a finder's parameter called as a word of OGNL is read by its name in brackets")
    public void aFindersParameter(String language) throws Exception {
        String model = store("name: string(20)", "band: string(20)")
                + lines(
                        "repository:",
                        "  Store:",
                        "    methods:",
                        "      - id: findByNameIn",
                        "        params:",
                        "          and: List<string>",
                        "        return: List<Store>",
                        "      - id: findByBandContaining",
                        "        params:",
                        "          xor: string",
                        "        return: List<Store>",
                        "      - id: findByNameContaining",
                        "        params:",
                        "          name: string",
                        "        return: List<Store>");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "mybatis", "", model)) {
            has(
                    p.named("StoreRepository.xml"),
                    "<when test=\"_parameter['and'] == null or _parameter['and'].isEmpty()\">",
                    "<foreach collection=\"_parameter['and']\" item=\"v\"",
                    "Rows@like(_parameter['xor'], '%'",
                    "Rows@like(name, '%'");
        }
    }

    private static String found(String... fields) {
        return store("name: string(20)", "memo: string(20)", "note: string(20)", "boughtAt: datetime")
                + lines(
                        "dto:",
                        "  StoreFindDTO:",
                        "    meta: dto @searchable(entity=Store, pageSize=20)",
                        "    fields:")
                + "      " + String.join("\n      ", fields) + "\n";
    }

    @ParameterizedTest
    @CsvSource({"layered, java, jpa", "ddd, java, mybatis", "layered, java, mongodb", "hexagonal, kotlin, jpa"})
    @DisplayName("a search DTO's field called as an end of a range beside it stops the build, with both named")
    public void theEndOfARange(String architecture, String language, String mode) throws Exception {
        String twice = found("boughtAt: date @search(between)", "boughtAtFrom: date @search(>=)");
        try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", "", twice)) {
            assertNotEquals(0, p.code, p.log);
            has(
                    p.log,
                    "[crm] StoreFindDTO.boughtAtFrom: the search of boughtAt has the property boughtAtFrom already"
                            + " (boughtAtFrom and boughtAtTo), and a request could not tell the two apart - leave this"
                            + " one out, or give it a name of its own: @search(eq, boughtAtFromValue)");
        }
        // Another name for one of them, and two boxes that look for words in the same field, are two properties each.
        String apart = found(
                "boughtAt: date @search(between)",
                "from: date @ref(boughtAt) @search(>=, since)",
                "one: \"string @search(words: memo, name)\"",
                "two: \"string @search(words: note, name)\"");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", apart)) {
            has(p.file("StoreFindDTO"), "boughtAtFrom", "boughtAtTo", "since", "one", "two");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName("a comparison written with an = keeps its meaning beside a name of its own")
    public void aNamedComparison(String language) throws Exception {
        String model = store("name: string(20)", "stock: int")
                + lines(
                        "dto:",
                        "  StoreFindDTO:",
                        "    meta: dto @searchable(entity=Store, pageSize=20)",
                        "    fields:",
                        "      a: int @ref(stock) @search(>=, atLeast)",
                        "      b: int @ref(stock) @search(<=,atMost)",
                        "      c: int @ref(stock) @search(!=, otherThan)",
                        "      d: int @ref(stock) @search(=, same)",
                        "      e: string @ref(name) @search(__=, start)");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
            assertFalse(p.log.contains("is not a search condition"), p.log);
            String mapper = p.file("CrmMapper").replace(" ", "");
            String get = "java".equals(language) ? "r.get(\"stock\")," : "\"stock\"),";
            for (String each : Arrays.asList(
                    "greaterThanOrEqualTo:atLeast", "lessThanOrEqualTo:atMost", "notEqual:otherThan", "equal:same")) {
                String[] said = each.split(":");
                assertTrue(
                        Arrays.stream(mapper.split("\n"))
                                .anyMatch(l -> l.contains("c." + said[0]) && l.contains(get) && l.contains(said[1])),
                        each + "\n" + mapper);
            }
            has(p.file("StoreFindDTO"), "atLeast", "atMost", "otherThan", "same", "start");
        }
    }

    @Test
    @DisplayName("a name two conditions of a search DTO give stops the build")
    public void oneNameOfTwoConditions() throws Exception {
        String twice = found("name: string @search(like, q)", "note: string @ref(name) @search(eq, q)");
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", twice)) {
            assertNotEquals(0, p.code, p.log);
            has(p.log, "[crm] StoreFindDTO.note: the search of name has the property q already (q)");
        }
    }

    @Test
    @DisplayName("an entity's field called as an end of a range it is searched by is left out of the search, and said")
    public void theEndOfARangeCarriedIn() throws Exception {
        String model = store("valid: date", "validTo: string(8)", "name: string(20)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            has(p.log, "[crm] StoreSrchDTO.validTo: the search of valid has the property validTo already");
            String search = p.file("StoreSrchDTO");
            assertEquals(1, search.split("validTo;", -1).length - 1, search);
            has(p.file("StoreDTO"), "private String validTo;");
        }
    }

    @Test
    @DisplayName("an entity's field called as the search request's own is not searched, with what to write instead")
    public void theSearchRequestsOwnNames() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(
                "layered",
                "java",
                "jpa",
                "",
                store(
                        "name: string(20)",
                        "pageSize: int",
                        "sort: string(20)",
                        "sortCode: date",
                        "sortColumn: date @writeonly"))) {
            has(
                    p.log,
                    "[crm] StoreSrchDTO.pageSize: a search request has a pageSize of its own, for the order and the page,"
                            + " so the field is not searched by that name - declare it in the search DTO under another:"
                            + " pageSizeValue: int @ref(pageSize) @search(eq)",
                    "[crm] StoreSrchDTO.sort: a search request has a sort of its own");
            // A date is searched by a range, whose two properties have names of their own.
            assertFalse(p.log.contains("StoreSrchDTO.sortCode"), p.log);
            has(p.file("StoreSrchDTO"), "sortCodeFrom;", "sortCodeTo;");
            // One no answer shows is searched by its value, under its own name.
            has(p.log, "[crm] StoreSrchDTO.sortColumn: a search request has a sortColumn of its own");
            assertFalse(p.file("CrmMapper").contains("r.get(\"pageSize\")"), p.file("CrmMapper"));
            has(p.file("StoreDTO"), "private Integer pageSize;", "private String sort;");
        }
    }

    private static final String SEARCH_DTO = lines(
            "dto:",
            "  StoreSrchDTO:",
            "    meta: dto @searchable(entity=Store,pageSize=20)",
            "    fields:",
            "      name: string(20) @search(eq)");

    @Test
    @DisplayName("one that is written stops the build, and the other name it asks for searches the field")
    public void theSearchRequestsOwnNamesWritten() throws Exception {
        for (String model : Arrays.asList(
                store("name: string(20)", "pageSize: int @search(eq)"),
                store("name: string(20)", "sheet: int @search(eq, pageSize)"),
                store("name: string(20)", "pageSize: int") + SEARCH_DTO + "      pageSize: int @search(eq)\n")) {
            try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
                assertNotEquals(0, p.code, p.log);
                has(p.log, "a search request has a pageSize of its own");
            }
        }
        String model = store("name: string(20)", "pageSize: int") + SEARCH_DTO
                + "      sheetSize: int @ref(pageSize) @search(eq)\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            has(
                    p.file("CrmMapper"),
                    "Integer sheetSize = searchDTO.getSheetSize();",
                    "c.equal(r.get(\"pageSize\"),sheetSize)");
        }
    }

    @Test
    @DisplayName("Kotlin: @cascade on a list says orphanRemoval beside the cascade, not in it")
    public void aCascadeInKotlin() throws Exception {
        String model = store(
                        "shelves: List<Shelf> @OneToMany(mappedBy=\"store\") @cascade",
                        "racks: List<Shelf> @OneToMany(mappedBy=\"store\") @cascade(PERSIST)")
                + lines(
                        "  Shelf:",
                        "    meta: entity @dto",
                        "    fields:",
                        "      shelfId: long @id @sequence",
                        "      store: Store @ManyToOne");
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", model)) {
            has(
                    p.file("Store"),
                    ",cascade = [CascadeType.ALL], orphanRemoval = true,mappedBy=\"store\")",
                    ",cascade = [CascadeType.PERSIST],mappedBy=\"store\")");
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            has(p.file("Store"), ",cascade = CascadeType.ALL, orphanRemoval = true,mappedBy=\"store\")");
        }
    }
}
