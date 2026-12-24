package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** A field marked @transient is in the class and its DTO, and in no table and no document - whichever store the domain has. */
public class TransientFieldTest {

    @BeforeEach
    @AfterEach
    void unset() {
        System.clearProperty(DdlConfig.DATABASES);
    }

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static final String MODEL = lines(
            "enumeration:",
            "  Level:",
            "    meta: enum",
            "    fields:",
            "      name: string(20)",
            "    enum:",
            "      LOW: Low",
            "entity:",
            "  Clerk:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      clerkId: long @id @sequence",
            "  Frame:",
            "    meta: entity @abstract",
            "    fields:",
            "      above: string(20) @transient",
            "  Spot:",
            "    meta: entity @embeddable",
            "    fields:",
            "      code: string(5)",
            "      spare: string(5) @transient",
            "  Place:",
            "    meta: entity @embeddable @extend(Spot)",
            "    fields:",
            "      city: string(50)",
            "      typed: string(20) @transient",
            "  Store:",
            "    meta: entity @root @editable @expose(20) @extend(Frame)",
            "    fields:",
            "      storeId: long @id @sequence",
            "      name: string(50)",
            "      typed: string(20)! @transient",
            "      given: string(20) @transient @default(\"t\")",
            "      price: money(10.3) @transient",
            "      level: Level @transient",
            "      clerk: Clerk @ManyToOne @transient",
            "      gone: Place @embedded(gone) @transient",
            "      kept: Clerk @ManyToOne",
            "      home: Place @embedded(home)");

    @ParameterizedTest
    @CsvSource({
        "layered, java, jpa",
        "hexagonal, java, jpa",
        "layered, kotlin, jpa",
        "layered, java, mybatis",
        "hexagonal, kotlin, mybatis"
    })
    @DisplayName("the table has the stored fields alone, whatever the field's type and wherever it is declared")
    public void noColumn(String architecture, String language, String mode) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", MODEL)) {
            String ddl = p.named("schema-h2.sql");
            String store = ddl.substring(ddl.indexOf("CREATE TABLE store ("));
            store = store.substring(0, store.indexOf(");"));
            List<String> columns = Arrays.asList(store.replaceAll("(?m)^\\s*(CREATE|PRIMARY).*\\n?", "")
                    .replaceAll("(?m)^\\s*(\\w+) .*$", "$1")
                    .trim()
                    .split("\\n"));
            assertEquals(
                    new java.util.TreeSet<String>(
                            Arrays.asList("store_id", "name", "kept_clerk_id", "home_code", "home_city")),
                    new java.util.TreeSet<String>(columns),
                    store);
            // It is a field like any other of the class and the request, with its default and its checks.
            assertTrue(p.file("StoreDTO").contains("typed"), p.file("StoreDTO"));
            assertTrue(p.annotations("StoreDTO", "typed").toString().contains("NotNull"), p.file("StoreDTO"));
            assertTrue(p.file("Store").contains("\"t\""), p.file("Store"));
            // The search looks in columns.
            for (String field : new String[] {"typed", "given", "price", "level", "above", "clerkClerkId"}) {
                assertFalse(
                        p.file("StoreSrchDTO").matches("(?s).*\\b" + field + "(From|To)?\\b\\s*[;:=].*"),
                        p.file("StoreSrchDTO"));
            }
            assertTrue(p.named("schema.yml").contains("      typed: string(20) @Transient"), p.named("schema.yml"));
            assertTrue(p.named("schema.yml").contains("      clerk: Clerk @Transient\n"), p.named("schema.yml"));
            assertTrue(p.named("schema.yml").contains("      gone: Place @Transient\n"), p.named("schema.yml"));
        }
    }

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName("JPA maps the field by nothing but @Transient, and an override names no such part")
    public void jpaAnnotations(String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", MODEL)) {
            for (String field : new String[] {"typed", "price", "level", "clerk", "gone"}) {
                assertEquals(Arrays.asList("@Transient"), p.annotations("Store", field), field);
            }
            assertEquals(Arrays.asList("@Size(max=20)", "@Transient"), p.annotations("Place", "typed"));
            assertEquals(Arrays.asList("@Transient"), p.annotations("Frame", "above"));
            assertTrue(p.file("Store").contains("import jakarta.persistence.Transient"), p.file("Store"));
            assertTrue(p.file("Store").contains("home_code"), p.file("Store"));
            assertFalse(p.file("Store").contains("home_typed"), p.file("Store"));
            assertFalse(p.file("Store").contains("home_spare"), p.file("Store"));
        }
    }

    @Test
    @DisplayName("the constructor of a value still takes them")
    public void theConstructorOfAValue() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", MODEL)) {
            String place = p.file("Place");
            assertTrue(place.contains("public Place(String city, String typed, String code, String spare) {"), place);
            assertTrue(place.contains("    super(code, spare);"), place);
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, kotlin"})
    @DisplayName("a MongoDB document leaves them out")
    public void noFieldOfADocument(String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "mongo", "", MODEL)) {
            for (String field : new String[] {"typed", "price", "level", "clerk", "gone"}) {
                assertTrue(
                        p.annotations("Store", field).toString().contains("Transient"), field + "\n" + p.file("Store"));
            }
            assertTrue(p.annotations("Place", "typed").toString().contains("Transient"), p.file("Place"));
            assertFalse(p.annotations("Store", "name").toString().contains("Transient"), p.file("Store"));
            assertTrue(p.file("Store").contains("org.springframework.data.annotation.Transient"), p.file("Store"));
            assertFalse(p.file("Store").contains("jakarta.persistence"), p.file("Store"));
        }
    }

    private static String using(String meta, String words, String dto) {
        return lines(
                        "entity:",
                        "  Place:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      typed: string(20) @transient",
                        "      city: string(50)",
                        "  Store:",
                        "    meta: entity @root @editable @expose(20)" + meta,
                        "    fields:",
                        "      storeId: long @id @sequence",
                        "      name: string(50)",
                        "      typed: string(20) @transient" + words,
                        "      home: Place @embedded(home)")
                + dto;
    }

    private static String dto(String field) {
        return lines(
                "dto:",
                "  StoreSrchDTO:",
                "    meta: dto @searchable(entity=Store,pageSize=20)",
                "    fields:",
                "      " + field);
    }

    private static void refused(String model, String... said) throws Exception {
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            try (GeneratedProject p = GeneratedProject.of("layered", "java", mode, "3", "", model)) {
                assertNotEquals(0, p.code, p.log);
                for (String s : said) assertTrue(p.failures.toString().contains(s), s + "\n" + p.failures);
            }
        }
    }

    @Test
    @DisplayName("a search of one stops the build and says what to do; so does a word that needs a column")
    public void whatNeedsAColumn() throws Exception {
        String nothing =
                "which is @transient - no column holds it, so there is nothing to search. Take @transient off the"
                        + " field to store it, or the search off this one.";
        refused(
                using("", " @search(like)", ""),
                "[crm] StoreSrchDTO.typed: the search looks in Store.typed, " + nothing);
        refused(
                using("", "", dto("typed: string(20) @search(eq)")),
                "StoreSrchDTO.typed: the search looks in Store.typed");
        refused(
                using("", "", dto("at: string(20) @ref(home.typed) @search(eq)")),
                "StoreSrchDTO.at: the search looks in Place.typed");
        refused(
                using("", "", dto("box: \"string(20) @search(words: name, home.typed)\"")),
                "StoreSrchDTO.box: the search looks in Place.typed");
        for (String word : new String[] {"unique", "deleted"}) {
            refused(
                    using("", " @" + word, ""),
                    "[crm] Store.typed: @" + word
                            + " needs a column, and a @transient field has none - take one of the two off");
        }
    }

    @Test
    @DisplayName("a default order by one is left out with a warning, and a property no condition is made of stays")
    public void anOrderAndAPlainProperty() throws Exception {
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "jpa", "", using(" @sort(typed-,name+)", "", ""))) {
            assertTrue(
                    p.log.contains("[Store] @sort(typed-,name+): Store.typed is @transient, in no column to sort by"),
                    p.log);
        }
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "jpa", "", using("", "", dto("typed: string(20)")))) {
            assertTrue(p.file("StoreSrchDTO").contains("private String typed;"), p.file("StoreSrchDTO"));
        }
    }
}
