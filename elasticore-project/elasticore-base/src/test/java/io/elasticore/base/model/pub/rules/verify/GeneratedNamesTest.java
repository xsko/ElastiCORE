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
