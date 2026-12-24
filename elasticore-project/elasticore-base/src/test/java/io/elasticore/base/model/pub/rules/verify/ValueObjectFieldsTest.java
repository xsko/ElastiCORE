package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.util.Arrays;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The fields a value object (@embeddable) has in the row that embeds it: those it inherits from the value object or the
 * @abstract class it extends, and those of a value object inside it. Every reader of them - the mapping, the DDL, the
 * mapper XML, the value class, the TypeScript client, the semantic model - has to see the same ones: one that missed a
 * field stored it nowhere, and said nothing.
 */
public class ValueObjectFieldsTest {

    private static final String[] KEYS = {DdlConfig.DATABASES, "elasticore.publisher.rules.add"};

    @BeforeEach
    @AfterEach
    void unset() {
        for (String k : KEYS) System.clearProperty(k);
    }

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    /** Spot, and Place that extends it, embedded as they are and behind a prefix; Spot by itself as well. */
    private static String extending(String dto) {
        return lines(
                "entity:",
                "  Spot:",
                "    meta: entity @embeddable" + dto,
                "    fields:",
                "      code: string(10)!",
                "      rate: decimal(12.5)",
                "      phone: string(20) @encrypt",
                "  Place:",
                "    meta: entity @embeddable @extend(Spot)" + dto,
                "    fields:",
                "      city: string(50)",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      place: Place @Embedded",
                "      home: Place @embedded(home)",
                "  Stop:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      stopId: long @id @sequence",
                "      spot: Spot @Embedded");
    }

    /** What a class writes over a field, from the end of the field before it. */
    private static String above(String source, String field) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*(private \\S+ |var )" + field + "\\b.*$")
                .matcher(source);
        assertTrue(m.find(), field + "\n" + source);
        int from = Math.max(source.lastIndexOf("private ", m.start()), source.lastIndexOf("var ", m.start()));
        return source.substring(Math.max(from, 0), m.start());
    }

    private static String table(String ddl, String name) {
        int at = ddl.indexOf("CREATE TABLE " + name + " (");
        return ddl.substring(at, ddl.indexOf(");", at));
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "ddd, java", "hexagonal, java", "layered, kotlin", "hexagonal, kotlin"})
    @DisplayName("JPA maps the inherited fields: the parent is a mapped superclass, and the prefix renames them too")
    public void jpaStoresWhatAValueInherits(String architecture, String language) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", extending(" @dto"))) {
            // JPA reads what a class inherits off a mapped superclass alone, and refuses both marks on one class.
            assertTrue(p.file("Spot").contains("@MappedSuperclass\n"), p.file("Spot"));
            assertFalse(p.file("Spot").contains("@Embeddable\n"), p.file("Spot"));
            assertTrue(p.file("Place").contains("@Embeddable\n"), p.file("Place"));
            // Required in the value, and the value is optional: NOT NULL would refuse a store without a place.
            assertFalse(p.file("Spot").contains("nullable"), p.file("Spot"));

            String home = above(p.file("Store"), "home");
            for (String part : new String[] {
                "name = \"city\", column = @Column(name = \"home_city\", length = 50)",
                "name = \"code\", column = @Column(name = \"home_code\", length = 10)",
                "name = \"rate\", column = @Column(name = \"home_rate\", precision = 12, scale = 5)",
                "name = \"phone\", column = @Column(name = \"home_phone\", length = 147)"
            }) {
                String said = "java".equals(language) ? part : part.replace("@Column", "Column");
                assertTrue(home.contains(said), said + "\n" + home);
            }
            // The plain one needs no override.
            assertFalse(above(p.file("Store"), "place").contains("Override"));

            String store = table(p.named("schema-h2.sql"), "store");
            for (String column : new String[] {
                "    code VARCHAR(10),",
                "    rate DECIMAL(12,5),",
                "    phone VARCHAR(147),",
                "    city VARCHAR(50),",
                "    home_code VARCHAR(10),",
                "    home_rate DECIMAL(12,5),",
                "    home_phone VARCHAR(147),",
                "    home_city VARCHAR(50),"
            }) {
                assertTrue(store.contains(column), column + "\n" + store);
            }
            // The parent embedded by itself has its own columns, and none of the value that extends it.
            String stop = table(p.named("schema-h2.sql"), "stop");
            assertTrue(stop.contains("    rate DECIMAL(12,5),"), stop);
            assertFalse(stop.contains("city"), stop);
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, java", "layered, kotlin", "hexagonal, kotlin"})
    @DisplayName("MyBatis reads and writes the inherited columns, as its table has them")
    public void myBatisStoresWhatAValueInherits(String architecture, String language) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "mybatis", "", extending(""))) {
            String xml = p.named("StoreRepository.xml");
            assertTrue(xml.contains("<result property=\"rate\" column=\"home_rate\"/>"), xml);
            assertTrue(
                    xml.contains(
                            "INSERT INTO store (code, rate, phone, city, home_code, home_rate, home_phone, home_city)"),
                    xml);
            assertTrue(xml.contains("home_rate = #{home.rate,jdbcType=DECIMAL}"), xml);
            assertTrue(
                    xml.contains(
                            "home_phone = #{home.phone,typeHandler=io.elasticore.springboot3.crypto.EncryptTypeHandler"),
                    xml);
            assertTrue(table(p.named("schema-h2.sql"), "store").contains("    home_phone VARCHAR(147),"));
            // No plugin opens a class of a MyBatis project, and Kotlin's are final.
            if ("kotlin".equals(language)) assertTrue(p.file("Spot").contains("\nopen class Spot"), p.file("Spot"));
        }
    }

    /** A value whose parent is an @abstract class, and one that is embedded in one. */
    private static final String FRAMES = lines(
            "entity:",
            "  Frame:",
            "    meta: entity @abstract",
            "    fields:",
            "      memo: string(30)",
            "  Place:",
            "    meta: entity @embeddable @extend(Frame)",
            "    fields:",
            "      city: string(50)",
            "  Shelter:",
            "    meta: entity @abstract",
            "    fields:",
            "      base: Place @embedded(base)",
            "  Store:",
            "    meta: entity @root @editable @expose(20) @extend(Shelter)",
            "    fields:",
            "      storeId: long @id @sequence",
            "      name: string(50) @search(like)");

    @Test
    @DisplayName("an @abstract class above the value, or above the entity that embeds it, holds in every store")
    public void anAbstractClassAbove() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", FRAMES)) {
            String base = above(p.file("Shelter"), "base");
            assertTrue(base.contains("name = \"memo\", column = @Column(name = \"base_memo\", length = 30)"), base);
            // The search of the whole value stays where JPA has written it.
            assertTrue(p.file("StoreSrchDTO").contains("private Place base;"), p.file("StoreSrchDTO"));
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", FRAMES)) {
            assertTrue(p.named("StoreRepository.xml").contains("base_memo = #{base.memo,jdbcType=VARCHAR}"));
            assertFalse(p.file("StoreSrchDTO").contains(" base;"), p.file("StoreSrchDTO"));
        }
        // A search DTO that asks for the whole value itself still stops the build, rather than search by nothing.
        String asked = FRAMES
                + lines(
                        "dto:",
                        "  StoreSrchDTO:",
                        "    meta: dto @searchable(entity=Store,pageSize=20) @expose",
                        "    fields:",
                        "      base: Place");
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "mybatis", "3", "", asked)) {
            assertNotEquals(0, p.code);
            assertTrue(p.failures.toString().contains("base is further than that"), p.failures.toString());
        }
        // It stopped the build: the whole value is no condition of the document.
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "mongo", "", FRAMES)) {
            assertFalse(p.file("StoreSrchDTO").contains(" base;"), p.file("StoreSrchDTO"));
        }
    }

    @Test
    @DisplayName(
            "MyBatis refuses a value that extends an entity with a table: what it inherits would be stored nowhere")
    public void aValueThatExtendsAnEntity() throws Exception {
        String model = FRAMES.replace(
                "meta: entity @abstract\n    fields:\n      memo", "meta: entity\n    fields:\n      memo");
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "mybatis", "3", "", model)) {
            assertNotEquals(0, p.code);
            assertTrue(
                    p.failures
                            .toString()
                            .contains(
                                    "base: Place extends Frame, which is no value object (@embeddable) and not @abstract"),
                    p.failures.toString());
        }
    }

    private static final String KEPT = lines(
            "entity:",
            "  Place:",
            "    meta: entity @embeddable",
            "    fields:",
            "      city: string(50)",
            "      serial: string(20) @updatable(false)",
            "  Mark:",
            "    meta: entity @embeddable",
            "    fields:",
            "      stamp: string(20) @updatable(false)",
            "  Store:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      storeId: long @id @sequence",
            "      place: Place @embedded(home)",
            "  Label:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      labelId: long @id @sequence",
            "      mark: Mark @Embedded");

    @Test
    @DisplayName("a part marked @updatable(false) keeps its first value, behind a prefix and under MyBatis too")
    public void aPartThatKeepsItsValue() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", KEPT)) {
            String place = above(p.file("Store"), "place");
            assertTrue(place.contains("@Column(name = \"home_serial\", updatable = false, length = 20)"), place);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", KEPT)) {
            String xml = p.named("StoreRepository.xml");
            assertTrue(xml.contains("INSERT INTO store (home_city, home_serial)"), xml);
            assertTrue(xml.contains("home_city = #{"), xml);
            assertFalse(xml.contains("home_serial = #{"), xml);
            // Nothing of a label changes: no UPDATE without a column, and no call of one.
            assertFalse(
                    p.named("LabelRepository.xml").contains("<update id=\"update\""), p.named("LabelRepository.xml"));
            assertFalse(p.file("LabelCoreService").contains("getLabel().update("), p.file("LabelCoreService"));
            assertTrue(p.file("StoreCoreService").contains("getStore().update("), p.file("StoreCoreService"));
        }
    }

    private static final String KINDS = lines(
            "enumeration:",
            "  Grade:",
            "    meta: enum @db(code)",
            "    fields:",
            "      code: string(3) @length(3)",
            "    enum:",
            "      GOLD: G",
            "entity:",
            "  Term:",
            "    meta: entity @embeddable",
            "    fields:",
            "      rate: decimal(12.5)",
            "      price: money(10.3)!",
            "      note: string(500) @unique",
            "      story: text",
            "      extra: json",
            "      count: int",
            "      grade: Grade",
            "      loud: string @formula(\"upper('x')\")",
            "  Store:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      storeId: long @id @sequence",
            "      term: Term! @embedded(home)");

    @Test
    @DisplayName("an override says what the field's own @Column says - but that it is required or unique")
    public void anOverrideIsTheWholeColumn() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", KINDS)) {
            String term = above(p.file("Store"), "term");
            for (String part : Arrays.asList(
                    "name = \"rate\", column = @Column(name = \"home_rate\", precision = 12, scale = 5)",
                    "name = \"price\", column = @Column(name = \"home_price\", precision = 10, scale = 3)",
                    "name = \"note\", column = @Column(name = \"home_note\", length = 500)",
                    "name = \"story\", column = @Column(name = \"home_story\", columnDefinition = \"TEXT\")",
                    "name = \"extra\", column = @Column(name = \"home_extra\", columnDefinition = \"json\")",
                    "name = \"count\", column = @Column(name = \"home_count\")",
                    "name = \"grade\", column = @Column(name = \"home_grade\", length = 3)",
                    "name = \"loud\", column = @Column(name = \"home_loud\")")) {
                assertTrue(term.contains("@AttributeOverride(" + part + ")"), part + "\n" + term);
            }
            // The field's own says both; a prefixed column has been neither where Hibernate makes the tables.
            assertTrue(p.file("Term").contains("nullable = false")
                    && p.file("Term").contains("unique = true"));
            assertFalse(term.contains("nullable") || term.contains("unique"), term);
            assertTrue(table(p.named("schema-h2.sql"), "store").contains("    home_price DECIMAL(10,3) NOT NULL,"));
        }
    }

    @Test
    @DisplayName("a @formula over a column the prefix renames is said, and one that names none of the value is not")
    public void aFormulaDoesNotFollowThePrefix() throws Exception {
        String model = lines(
                "entity:",
                "  Place:",
                "    meta: entity @embeddable",
                "    fields:",
                "      cityName: string(50)",
                "      loud: string @formula(upper(city_name))",
                "  Quiet:",
                "    meta: entity @embeddable",
                "    fields:",
                "      name: string(50)",
                "      other: string @formula(\"(select c.name from clerk c where c.kind = 'name')\")",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      plain: Place @Embedded",
                "      home: Place @embedded(home)",
                "      quiet: Quiet @embedded(q)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(
                    p.log.contains(
                            "[Crm] Store.home @embedded(home): the @formula of Place.loud reads the column city_name,"
                                    + " which is home_city_name here"),
                    p.log);
            assertFalse(p.log.contains("Store.quiet @embedded") || p.log.contains("Store.plain @embedded"), p.log);
        }
        // MyBatis reads no formula, so there is nothing to say of one.
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", model)) {
            assertFalse(p.log.contains("Store.home @embedded"), p.log);
        }
    }

    @Test
    @DisplayName("the TypeScript value and the contract test's request have what is inherited")
    public void whatAClientSends() throws Exception {
        System.setProperty("elasticore.rules.ts", "true");
        try (GeneratedProject p = typescript(extending(""))) {
            String place = p.named("Place.ts");
            assertTrue(place.contains("    city?: string;\n    \n    code: string;"), place);
            assertTrue(place.contains("code: { label: \"code\", required: true, maxLength: 10 }"), place);
        }
        String open = extending("")
                .replace("@expose(20)", "@expose(20) @access(read=public, create=public, update=public)")
                .replace("place: Place @Embedded", "place: Place! @Embedded");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "    testCode: contract\n", open)) {
            String test = p.file("StoreContractTest");
            assertTrue(test.contains("obj(\"code\", ") || test.contains(", \"code\", "), test);
        }
    }

    private static GeneratedProject typescript(String model) throws Exception {
        return GeneratedProject.typescript("hexagonal", "jpa", model);
    }

    /** A value inside a value, the inner one plain and with a prefix of its own, the outer one plain and with one. */
    private static String nested(String dto) {
        return lines(
                "entity:",
                "  Geo:",
                "    meta: entity @embeddable" + dto,
                "    fields:",
                "      lat: decimal(9.6)",
                "      mark: string(10) @column(mark_cd)",
                "  Site:",
                "    meta: entity @embeddable" + dto,
                "    fields:",
                "      city: string(50)",
                "      geo: Geo @Embedded",
                "      pos: Geo @embedded(pos)",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      site: Site @Embedded",
                "      home: Site @embedded(home)");
    }

    @ParameterizedTest
    @CsvSource({
        "layered, java, ''",
        "hexagonal, java, ''",
        "layered, kotlin, ''",
        "hexagonal, java, '    mapping: xml\n'"
    })
    @DisplayName("a value inside a value is overridden by its path, behind both prefixes; the DDL has the same columns")
    public void aValueInsideAValue(String architecture, String language, String config) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", config, nested(" @dto"))) {
            String[][] columns = {
                {"city", "home_city"},
                {"geo.lat", "home_lat"},
                {"geo.mark", "home_mark"},
                {"pos.lat", "home_pos_lat"},
                {"pos.mark", "home_pos_mark"}
            };
            String mapping = config.isEmpty() ? above(p.file("Store"), "home") : p.named("orm.xml");
            for (String[] c : columns) {
                String said = !config.isEmpty()
                        ? "<attribute-override name=\"" + c[0] + "\">\n                    <column name=\"" + c[1]
                                + "\""
                        : "name = \"" + c[0] + "\", column = " + ("java".equals(language) ? "@" : "")
                                + "Column(name = \"" + c[1] + "\"";
                assertTrue(mapping.contains(said), said + "\n" + mapping);
            }
            String store = table(p.named("schema-h2.sql"), "store");
            for (String column : new String[] {
                "    city VARCHAR(50)",
                "    lat DECIMAL(9,6)",
                "    mark_cd VARCHAR(10)",
                "    pos_lat DECIMAL(9,6)",
                "    pos_mark VARCHAR(10)",
                "    home_city VARCHAR(50)",
                "    home_lat DECIMAL(9,6)",
                "    home_mark VARCHAR(10)",
                "    home_pos_lat DECIMAL(9,6)",
                "    home_pos_mark VARCHAR(10)"
            }) {
                assertTrue(store.contains(column), column + "\n" + store);
            }
            String ossie = p.named("semantic_model.yml");
            assertTrue(ossie.contains("name: home_pos_lat\n") && ossie.contains("name: mark_cd\n"), ossie);
        }
    }

    @Test
    @DisplayName("@sensitive on a value inside a value leaves every column of it out of the semantic model")
    public void aSensitiveValueInsideAValue() throws Exception {
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        String model = nested("").replace("pos: Geo @embedded(pos)", "pos: Geo @embedded(pos) @sensitive");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String ossie = p.named("semantic_model.yml");
            assertTrue(ossie.contains("name: home_lat\n"), ossie);
            for (String hidden : new String[] {"pos_lat", "pos_mark", "home_pos_lat", "home_pos_mark"}) {
                assertFalse(ossie.contains("name: " + hidden + "\n"), hidden + "\n" + ossie);
            }
        }
    }

    @Test
    @DisplayName("the layered mapper gives a value no level of the nesting, so a value inside it is mapped as well")
    public void aValueTakesNoLevel() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", nested(" @dto"))) {
            String mapper = p.file("CrmMapper");
            assertTrue(
                    mapper.contains(
                            "setVal(from.getGeo(), to::setGeo, isSkipNull, e->toDTO(e,c!=null?c.forValue():null));"),
                    mapper);
            assertTrue(
                    mapper.contains(
                            "mapping(from.getGeo(), to.getGeo(), isSkipNull, c!=null?c.forValue().getChild():null, em);"),
                    mapper);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", nested(" @dto"))) {
            String mapper = p.file("CrmMapper");
            assertTrue(mapper.contains("{ e -> toDTO(e,c?.forValue()) }"), mapper);
            assertTrue(mapper.contains("mapping(from.geo, to.geo, isSkipNull, c?.forValue()?.getChild(), em)"), mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"ddd, jpa", "hexagonal, jpa", "hexagonal, mybatis", "ddd, mongo"})
    @DisplayName("Java: a value without setters is made from its DTO by the constructor, what it inherits included")
    public void aValueIsMadeWhole(String architecture, String mode) throws Exception {
        String model = extending(" @dto")
                .replace("mongo".equals(mode) ? " @encrypt" : "\0", "")
                .replace("city: string(50)", "city: string(50) @default(\"Seoul\")");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", model)) {
            String place = p.file("Place");
            assertTrue(place.contains("@EqualsAndHashCode(callSuper = false)\n"), place);
            assertTrue(
                    place.contains(
                            "public Place(String city, String code, java.math.BigDecimal rate, String phone) {\n\t    super(code, rate, phone);\n\t    this.city = city;"),
                    place);
            assertTrue(
                    place.contains(
                            "@EqualsAndHashCode.Include\n\tprivate Object[] inheritedValues() {\n\t    return new Object[] {this.getCode(), this.getRate(), this.getPhone()};"),
                    place);
            assertTrue(
                    place.contains(
                            "@Override\n\tpublic Place withCode(String code) {\n\t    return new Place(this.city, code, this.getRate(), this.getPhone());"),
                    place);
            // A value of its own is written as it was.
            assertFalse(
                    p.file("Spot").contains("inheritedValues") || p.file("Spot").contains("callSuper"), p.file("Spot"));

            String mapper = p.file("CrmMapper");
            assertTrue(
                    mapper.contains(String.join(
                            "\n",
                            "        Place none = new Place();",
                            "        Place to = new Place(",
                            "            hasValue(from.getCity()) && (c==null || c.fd(\"city\").checkEnable()) ? from.getCity() : none.getCity(),",
                            "            c==null || c.fd(\"code\").checkEnable() ? from.getCode() : none.getCode(),")),
                    mapper);
            assertFalse(mapper.contains("mapping(PlaceDTO from, Place to"), mapper);
            assertFalse(mapper.contains("to::setCity") && !mapper.contains("PlaceDTO to"), mapper);
        }
    }

    @Test
    @DisplayName("Kotlin: two values are the same where what they inherit is, too")
    public void kotlinComparesWhatIsInherited() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", extending(""))) {
            String place = p.file("Place");
            assertTrue(place.contains("rate == other.rate"), place);
            assertTrue(place.contains("java.util.Objects.hash(city, code, rate, phone)"), place);
        }
    }

    @Test
    @DisplayName("ddd and hexagonal Java refuse the DTO of a value that refers to an entity, and say what to write")
    public void aReferenceInAValueWithADto() throws Exception {
        String model = lines(
                "entity:",
                "  Clerk:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      clerkId: long @id @sequence",
                "      name: string(50)",
                "  Place:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      city: string(50)",
                "      clerk: Clerk @ManyToOne",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      place: Place @Embedded");
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "3", "", model)) {
            assertNotEquals(0, p.code);
            assertTrue(
                    p.failures.toString().contains("[Crm] Place.clerk: PlaceDTO refers to another entity"),
                    p.failures.toString());
        }
        try (GeneratedProject p =
                GeneratedProject.ok("hexagonal", "java", "jpa", "", model.replace("@embeddable @dto", "@embeddable"))) {
            assertNull(p.file("PlaceDTO"));
        }
    }

    @Test
    @DisplayName("a value without a field of its own still has those it inherits")
    public void aValueWithoutAFieldOfItsOwn() throws Exception {
        // A child without a field of its own still has the inherited ones behind the prefix.
        String model = extending("").replace("    fields:\n      city: string(50)\n", "    fields: {}\n");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model)) {
            String home = above(p.file("Store"), "home");
            assertTrue(home.contains("name = \"home_code\""), home);
            assertFalse(p.file("Place").contains("@AllArgsConstructor"), p.file("Place"));
            assertEquals(1, p.file("Place").split("public Place\\(", -1).length - 1, p.file("Place"));
        }
    }
}
