package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Several values in one field of an entity or a value object: a list of values, and an array. */
public class SeveralValuesTest {

    @BeforeEach
    @AfterEach
    void unset() {
        System.clearProperty(DdlConfig.DATABASES);
    }

    private static String model(String tags, String nums) {
        return String.join(
                "\n",
                "entity:",
                "  Place:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      city: string(50)",
                "      tags: " + tags,
                "      nums: " + nums,
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      tags: " + tags,
                "      home: Place @embedded(home)",
                "      work: Place @embedded(work)",
                "");
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, java", "layered, kotlin"})
    @DisplayName("a list of values has Java's type in the entity, as in the DTO, and the mapper copies it both ways")
    public void aListOfValues(String architecture, String language) throws Exception {
        try (GeneratedProject p =
                GeneratedProject.ok(architecture, language, "jpa", "", model("List<string>", "List<Long>"))) {
            boolean kotlin = "kotlin".equals(language);
            for (String type : new String[] {"Store", "StoreDTO", "Place", "PlaceDTO"}) {
                assertTrue(
                        p.file(type).contains(kotlin ? "var tags: List<String>?" : "private List<String> tags;"),
                        type + "\n" + p.file(type));
            }
            assertTrue(p.file("Place").contains(kotlin ? "var nums: List<Long>?" : "private List<Long> nums;"));
            String mapper = p.file("CrmMapper");
            String[] copied = kotlin
                    ? new String[] {"setVal(from.tags, { v -> to.tags = v }"}
                    : new String[] {"setVal(from.getTags(), to::setTags"};
            for (String line : copied) {
                // Toward the DTO, and toward the entity in both of its overloads.
                int times = mapper.split(java.util.regex.Pattern.quote(line), -1).length - 1;
                assertTrue(times >= 3, line + " is there " + times + " times\n" + mapper);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"java, jpa", "kotlin, jpa", "java, mongo"})
    @DisplayName(
            "what can change is copied, not handed over: a list, an array, the bytes of a file, a value that holds one")
    public void eachHasItsOwn(String language, String mode) throws Exception {
        boolean kotlin = "kotlin".equals(language);
        String model = String.join(
                "\n",
                "enumeration:",
                "  Role:",
                "    meta: enum @db(code) @json(code)",
                "    fields:",
                "      code: string(10)",
                "    enum:",
                "      USER: U",
                "entity:",
                "  Place:",
                "    meta: entity @embeddable",
                "    fields:",
                "      city:  string(50)",
                "      photo: blob",
                "  Bare:",
                "    meta: entity @embeddable",
                "    fields:",
                "      city: string(50)",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      tags: List<String>",
                "      roles: List<Role>",
                "      face: blob",
                "      home: Place @embedded(home)",
                "      work: Bare @embedded(work)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, mode, "", model)) {
            String mapper = p.file("CrmMapper");
            String[] copied = kotlin
                    ? new String[] {
                        "{ v -> to.tags = v }, isSkipNull, { e -> e.toMutableList() })",
                        "{ v -> to.roles = v }, isSkipNull, { e -> e.toMutableList() })",
                        "{ v -> to.face = v }, isSkipNull, { e -> e.copyOf() })",
                        "{ v -> to.home = v }, isSkipNull, { e -> io.elasticore.springboot3.mapper.Copies.of(e) })"
                    }
                    : new String[] {
                        "to::setTags, isSkipNull, e->new java.util.ArrayList<>(e));",
                        "to::setRoles, isSkipNull, e->new java.util.ArrayList<>(e));",
                        "to::setFace, isSkipNull, e->e.clone());",
                        "to::setHome, isSkipNull, e->io.elasticore.springboot3.mapper.Copies.of(e));"
                    };
            for (String line : copied) {
                // Toward the DTO and toward the entity.
                assertTrue(mapper.split(java.util.regex.Pattern.quote(line), -1).length > 2, line + "\n" + mapper);
            }
            // One of texts alone is replaced rather than changed: it is shared, as before.
            assertTrue(
                    mapper.contains(kotlin ? "{ v -> to.work = v }, isSkipNull)" : "to::setWork, isSkipNull);"),
                    mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName("the DDL has a table for a list of codes, with the column the enumeration is stored in")
    public void theTableOfAListOfCodes(String language) throws Exception {
        String before = System.getProperty(DdlConfig.DATABASES);
        System.setProperty(DdlConfig.DATABASES, "h2");
        String model = String.join(
                "\n",
                "enumeration:",
                "  Role:",
                "    meta: enum @db(code) @json(code)",
                "    fields:",
                "      code: string(10)",
                "    enum:",
                "      USER: U",
                "  Level:",
                "    meta: enum @db(no)",
                "    fields:",
                "      no: int",
                "      label: string",
                "    enum:",
                "      LOW: 1, Low",
                "  Mood:",
                "    meta: enum",
                "    fields:",
                "      label: string",
                "    enum:",
                "      CALM: Calm",
                "entity:",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      roles: List<Role>",
                "      levels: List<Level>",
                "      moods: List<Mood>",
                "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", "", model)) {
            String ddl = p.named("schema-h2.sql");
            for (String table : new String[] {
                "store_roles (\n    map_seq BIGINT NOT NULL,\n    code VARCHAR(255)\n",
                "store_levels (\n    map_seq BIGINT NOT NULL,\n    code INTEGER\n",
                "store_moods (\n    map_seq BIGINT NOT NULL,\n    code TINYINT\n"
            }) {
                assertTrue(ddl.contains("CREATE TABLE " + table), table + "\n" + ddl);
            }
        } finally {
            if (before == null) System.clearProperty(DdlConfig.DATABASES);
            else System.setProperty(DdlConfig.DATABASES, before);
        }
    }

    @Test
    @DisplayName("a DTO's list the entity has not is not copied")
    public void aListOfTheDtoAlone() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "dto:",
                "  StoreDTO:",
                "    meta: dto @template(Store)",
                "    fields:",
                "      relatedIds: List<Long>",
                "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(p.file("StoreDTO").contains("private List<Long> relatedIds;"), p.file("StoreDTO"));
            String mapper = p.file("CrmMapper");
            assertFalse(mapper.contains("setRelatedIds"), mapper);
        }
    }

    @Test
    @DisplayName("an array the generated tables have no column for is left out once, with what to write")
    public void anArrayWithoutAColumn() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("string[]", "int[]"))) {
            String tags = "ddl: Place.tags: no column type for String[] - left out (keep it in one text column:"
                    + " @jpa:Convert(converter=io.elasticore.springboot3.util.StringArrayConverter.class), in Kotlin ::class)";
            assertEquals(2, p.log.split(java.util.regex.Pattern.quote(tags), -1).length, p.log);
            assertTrue(p.log.contains("Place.nums: no column type for Integer[] - left out"), p.log);
            assertTrue(p.log.contains("util.IntegerArrayConverter.class"), p.log);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("long[]", "List<Long>"))) {
            assertTrue(
                    p.log.contains("Store.tags: no column type for Long[] - left out (keep the values in rows of their"
                            + " own, an entity)"),
                    p.log);
            assertTrue(p.log.contains("Place.nums: no column type for List<Long> - left out (keep the values"), p.log);
        }
    }

    @Test
    @DisplayName("an array with the converter has a text column in each place the value is embedded")
    public void anArrayWithTheConverter() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String util = "io.elasticore.springboot3.util.";
        String model = model(
                "string[] @jpa:Convert(converter=" + util + "StringArrayConverter.class)",
                "int[] @jpa:Convert(converter=" + util + "IntegerArrayConverter.class)");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model)) {
            String ddl = p.named("schema-h2.sql");
            for (String column : new String[] {"tags", "home_tags", "home_nums", "work_tags", "work_nums"}) {
                assertTrue(ddl.contains("    " + column + " VARCHAR(255),\n"), column + "\n" + ddl);
            }
            assertFalse(p.log.contains("left out"), p.log);
        }
    }

    private static final String PINS = String.join(
            "\n",
            "entity:",
            "  Clerk:",
            "    meta: entity @root @dto",
            "    fields:",
            "      clerkId: long @id @sequence",
            "  Pin:",
            "    meta: entity @embeddable",
            "    fields:",
            "      no: string(20) @unique",
            "      lat: string(20)",
            "      clerk: Clerk @ManyToOne",
            "  Store:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      storeId: long @id @sequence",
            "      pins: List<Pin>",
            "");

    @Test
    @DisplayName(
            "the table of a list of value objects has the unique index of a part, and the foreign key of a relation")
    public void theTableOfAListOfValueObjects() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", PINS)) {
            String ddl = p.named("schema-h2.sql");
            for (String line : new String[] {
                "CREATE TABLE store_pins (\n    store_store_id BIGINT NOT NULL,\n    no VARCHAR(20),\n    lat VARCHAR(20),\n"
                        + "    clerk_clerk_id BIGINT\n);",
                "CREATE UNIQUE INDEX uk_store_pins_no ON store_pins (no);",
                "ALTER TABLE store_pins ADD CONSTRAINT fk_store_pins_clerk FOREIGN KEY (clerk_clerk_id) REFERENCES clerk"
                        + " (clerk_id);"
            }) assertTrue(ddl.contains(line), line + "\n" + ddl);
            assertEquals(2, ddl.split("CREATE UNIQUE INDEX", -1).length, ddl);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mongo", "", PINS)) {
            assertTrue(
                    p.file("Store")
                            .contains(
                                    "@CompoundIndex(name = \"uk_store_pins_no\", def = \"{'pins.no': 1}\", unique = true,"
                                            + " sparse = true)"),
                    p.file("Store"));
        }
    }

    @Test
    @DisplayName("MyBatis stops the build for both")
    public void myBatisHasNeither() throws Exception {
        for (String tags : new String[] {"string[]", "List<string>"}) {
            try (GeneratedProject p = GeneratedProject.of("layered", "java", "mybatis", "3", "", model(tags, "int"))) {
                assertNotEquals(0, p.code, p.log);
                assertTrue(p.log.contains("mode: mybatis does not write tags: "), p.log);
            }
        }
    }
}
