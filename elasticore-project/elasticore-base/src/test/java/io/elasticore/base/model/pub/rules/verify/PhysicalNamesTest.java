package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.elasticore.base.model.pub.rules.naming.PhysicalNames;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Table and column names from a naming dictionary (elasticore { naming }, issue 326): the same project as one whose
 * model names everything with @table and @column.
 */
public class PhysicalNamesTest {

    private static final String[] KEYS = {
        PhysicalNames.DICTIONARY,
        PhysicalNames.TABLE,
        PhysicalNames.UNKNOWN_WORD,
        PhysicalNames.LETTER_CASE,
        DdlConfig.DATABASES,
        "elasticore.publisher.rules.add"
    };

    private static final String WORDS = String.join(
            "\n",
            "area:",
            "  crm: CR",
            "words:",
            "  product: PRDT",
            "  policy: PLCY",
            "  quote: QUOT",
            "  phone number: PHONE_NO",
            "  inception: INCP",
            "  total: TOT",
            "  premium: PREM",
            "  role: ROLE",
            "  roles: ROLE",
            "  tag: TAG",
            "  tags: TAG",
            "  created: CRT",
            "  parent: PRNT",
            "  line: LN",
            "  memo: MEMO",
            "  home: HM",
            "  city: CITY",
            "  zip: ZIP",
            "classes:",
            "  number: NO(string, long, int)",
            "  name: NM(string)",
            "  code: CD(string, enum)",
            "  date: DT(date)",
            "  at: DTM(datetime, timestamp)",
            "  amount: AMT(money, decimal)",
            "  id: ID",
            "defaults:",
            "  date: DT",
            "  money: AMT",
            "  enum: CD",
            "");

    private static final String ENUM = String.join(
            "\n",
            "enumeration:",
            "  UserRole:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(10)",
            "      name: string(50)",
            "    enum:",
            "      ADMIN: A,Administrator",
            "      USER: U,User",
            "");

    /** The model with a name for the table and the column of each place marked, or without. */
    private static String model(boolean explicit) {
        String[][] names = {
            {"T1", "table(cr_prdt)"},
            {"T2", "table(cr_plcy_quot)"},
            {"T3", "table(cr_quot_ln)"},
            {"C1", "column(crt_dtm)"},
            {"C2", "column(prdt_cd)"},
            {"C3", "column(nm)"},
            {"C4", "column(quot_id)"},
            {"C5", "column(phone_no)"},
            {"C6", "column(incp_dt)"},
            {"C7", "column(tot_prem_amt)"},
            {"C8", "column(prnt_quot_id)"},
            {"C9", "column(ln_no)"},
            {"CA", "column(memo)"},
            {"CB", "column(zip_cd)"},
            {"CC", "column(city)"},
        };
        String text = String.join(
                "\n",
                "entity:",
                "  Audit:",
                "    meta: entity @abstract",
                "    fields:",
                "      createdAt: datetime @C1",
                "  Address:",
                "    meta: entity @embeddable",
                "    fields:",
                "      zipCode: string(10) @CB",
                "      city: string(50) @CC",
                "  Product:",
                "    meta: entity @root @expose(20) @access(*=public) @T1",
                "    fields:",
                "      productCode: string(20) @id @C2",
                "      name: string(100)! @C3",
                "  PolicyQuote:",
                "    meta: entity @root @editable @expose(20) @access(*=public) @extend(Audit) @T2"
                        + " @Index(name=\"ix_quote\", columnList=\"phone_no, incp_dt DESC, prdt_cd\")",
                "    fields:",
                "      quoteId: long @id @sequence @C4",
                "      product: Product @ManyToOne @C2",
                "      phoneNumber: string(20) @search(eq) @unique @C5",
                "      inceptionDate: date! @search(between) @C6",
                "      totalPremium: money(15.0) @C7",
                "      site: Address @Embedded",
                "      parent: PolicyQuote @ManyToOne @C8",
                "      secret: string(20) @encrypt @search(eq) @column(secret_cn)",
                "      lines: List<QuoteLine> @OneToMany(mappedBy=\"quote\") @cascade(ALL) @dtype(List<QuoteLineDTO>) @editable",
                "  QuoteLine:",
                "    meta: entity @aggregate(PolicyQuote) @dto @T3",
                "    fields:",
                "      lineNumber: long @id @sequence @C9",
                "      quote: PolicyQuote @ManyToOne @C4",
                "      memo: string(100) @CA",
                "repository:",
                "  Product:",
                "    methods:",
                // Its parameter and what it answers are the entity the table is of.
                "      - id: named",
                "        nativeQuery: true",
                "        query: \"SELECT * FROM cr_prdt WHERE nm = :name\"",
                "");
        for (String[] n : names) text = text.replace(" @" + n[0], explicit ? " @" + n[1] : "");
        // Without the dictionary an index names the columns as the table has them.
        return explicit
                ? text
                : text.replace(
                        "phone_no, incp_dt DESC, prdt_cd", "phone_number, inceptionDate DESC, product_product_code");
    }

    @TempDir
    Path dir;

    @BeforeEach
    @AfterEach
    void unset() {
        for (String k : KEYS) System.clearProperty(k);
    }

    private void naming(String words, String... settings) throws IOException {
        Path file = dir.resolve("words.yml");
        Files.write(file, words.getBytes(StandardCharsets.UTF_8));
        System.setProperty(PhysicalNames.DICTIONARY, file.toString());
        System.setProperty(PhysicalNames.TABLE, "{area}_{words}");
        for (int i = 0; i < settings.length; i += 2) System.setProperty(settings[i], settings[i + 1]);
    }

    /** What was written, by its path, without the model itself. */
    private static Map<String, String> written(GeneratedProject p) throws IOException {
        Map<String, String> out = new TreeMap<String, String>(p.files());
        out.keySet().removeIf(f -> f.endsWith("/model.yml") || f.endsWith(".md") || f.endsWith(".zip"));
        return out;
    }

    @ParameterizedTest
    @CsvSource({
        "jpa, java, layered",
        "jpa, java, hexagonal",
        "jpa, kotlin, layered",
        "jpa, kotlin, ddd",
        "mybatis, java, layered",
        "mybatis, java, ddd",
        "mybatis, kotlin, layered",
        "mybatis, kotlin, hexagonal"
    })
    @DisplayName("the dictionary writes what @table and @column on everything write, file for file")
    public void theDictionaryIsTheNamesWritten(String mode, String language, String architecture) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2,oracle");
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        Map<String, String> explicit;
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model(true))) {
            explicit = written(p);
        }
        naming(WORDS);
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model(false))) {
            Map<String, String> named = written(p);
            assertEquals(explicit.keySet(), named.keySet());
            for (Map.Entry<String, String> en : explicit.entrySet()) {
                assertEquals(en.getValue(), named.get(en.getKey()), en.getKey());
            }
            assertTrue(p.named("schema-h2.sql").contains("    prdt_cd VARCHAR(20),"), p.named("schema-h2.sql"));
            assertTrue(p.named("schema.yml").contains("@Column(name = \"phone_no\""), p.named("schema.yml"));
            String repository =
                    p.file(p.file("ProductRepository") == null ? "ProductJpaRepository" : "ProductRepository");
            assertTrue(repository.contains("named(") && repository.contains("name"), repository);
            assertTrue(p.named("semantic_model.yml").contains("name: tot_prem_amt"), p.named("semantic_model.yml"));
        }
    }

    private static final String APART = String.join(
            "\n",
            "entity:",
            "  Address:",
            "    meta: entity @embeddable",
            "    fields:",
            "      zipCode: string(10) @encrypt",
            "      city: string(50)",
            "  Tag:",
            "    meta: entity @root @expose(20) @access(*=public)",
            "    fields:",
            "      tagId: long @id @sequence",
            "      name: string(100)!",
            "  CrmQuote:",
            "    meta: entity @root @editable @expose(20) @access(*=public)",
            "    fields:",
            "      quoteId: long @id @sequence",
            "      role: UserRole @search(eq)",
            "      phone: string(20) @column(TEL_NO)",
            "      home: Address @embedded(home)",
            "      zipCode: string(10) @encrypt @search(eq)",
            "      tags: List<Tag> @ManyToMany",
            "      roles: List<UserRole>",
            "      parent: List<CrmQuote> @ManyToMany",
            "",
            ENUM);

    private static final String VALUES = String.join(
            "\n",
            "entity:",
            "  Base:",
            "    meta: entity @embeddable",
            "    fields:",
            "      zipCode: string(10)",
            "  Home:",
            "    meta: entity @embeddable",
            "    fields:",
            "      city: string(50)",
            "  Address:",
            "    meta: entity @embeddable @extend(Base)",
            "    fields:",
            "      memo: string(50)",
            "      home: Home @embedded(created)",
            "      parent: CrmQuote @ManyToOne",
            "  CrmQuote:",
            "    meta: entity @root @editable @expose(20) @index(columnList=\"home_zip_code\")",
            "    fields:",
            "      quoteId: long @id @sequence",
            "      home: Address @embedded(home)",
            "");

    @Test
    @DisplayName("a value's inherited fields and those of a value inside it are named, checked and indexed as its own")
    public void theFieldsOfAValue() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        naming(WORDS);
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", VALUES)) {
            String entity = p.file("CrmQuote");
            assertTrue(
                    entity.contains("name = \"zipCode\", column = @Column(name = \"hm_zip_cd\", length = 10)"), entity);
            assertTrue(
                    entity.contains("name = \"home.city\", column = @Column(name = \"hm_crt_city\", length = 50)"),
                    entity);
            assertTrue(entity.contains("columnList = \"hm_zip_cd\""), entity);
            String ddl = p.named("schema-h2.sql");
            assertTrue(ddl.contains("    hm_zip_cd VARCHAR(10)") && ddl.contains("    hm_crt_city VARCHAR(50)"), ddl);
            // The relation's words and the key's column behind the prefix, as a relation of the entity has them.
            assertTrue(
                    entity.contains("name = \"parent\", joinColumns = {@JoinColumn(name = \"hm_prnt_quot_id\")}"),
                    entity);
            assertTrue(ddl.contains("    hm_prnt_quot_id BIGINT"), ddl);
        }
        // Two fields on one column, one of them inherited by the value.
        String twice = VALUES.replace(
                        "      home: Address @embedded(home)\n",
                        "      home: Address @Embedded\n      zip: string(10) @column(zip_cd)\n")
                .replace(" @index(columnList=\"home_zip_code\")", "");
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", twice)) {
            assertTrue(p.failures.toString().contains("are both the column zip_cd"), p.failures.toString());
        }
    }

    @Test
    @DisplayName(
            "the table of a list of value objects is named as one of codes, its key apart from a field of the value")
    public void theTableOfAListOfValues() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        naming(WORDS);
        String list = VALUES.replace("home: Address @embedded(home)\n", "tags: List<Home>\n")
                .replace(" @index(columnList=\"home_zip_code\")", "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", list)) {
            String entity = p.file("CrmQuote");
            assertTrue(
                    entity.contains(
                            "@CollectionTable(name = \"cr_quot_tag\", joinColumns = {@JoinColumn(name = \"quot_id\")})"),
                    entity);
            String ddl = p.named("schema-h2.sql");
            assertTrue(
                    ddl.contains("CREATE TABLE cr_quot_tag (\n    quot_id BIGINT NOT NULL,\n    city VARCHAR(50)\n);"),
                    ddl);
        }
        String both = list.replace("      city: string(50)\n", "      quoteId: long\n");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", both)) {
            assertTrue(p.file("CrmQuote").contains("joinColumns = [JoinColumn(name = \"quot_quot_id\")])"));
            String ddl = p.named("schema-h2.sql");
            assertTrue(ddl.contains("    quot_quot_id BIGINT NOT NULL,\n    quot_id BIGINT\n);"), ddl);
        }
        // A table the DSL names itself, and a build without a dictionary: as they are said.
        String own = list.replace("List<Home>", "List<Home> @jpa:CollectionTable(name=\"own_tags\")");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", own)) {
            assertTrue(p.named("schema-h2.sql").contains("CREATE TABLE own_tags ("), p.named("schema-h2.sql"));
        }
        unset();
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", list)) {
            assertFalse(p.file("CrmQuote").contains("CollectionTable"), p.file("CrmQuote"));
        }
    }

    @Test
    @DisplayName(
            "JPA: the join table of a list of references in a value is named where the value is, by the dictionary")
    public void theJoinTableOfAValuesList() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        naming(WORDS);
        String list = VALUES.replace(
                                "      city: string(50)\n",
                                "      city: string(50)\n      tags: List<Tag> @ManyToMany\n")
                        .replace(" @index(columnList=\"home_zip_code\")", "")
                + "  Tag:\n    meta: entity @root @dto\n    fields:\n      tagId: long @id @sequence\n";
        String field = "      home: Address @embedded(home)\n";
        assertTrue(list.contains(field), list);
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", list)) {
            String named =
                    "joinTable = @JoinTable(name = \"cr_quot_tag\", joinColumns = {@JoinColumn(name = \"quot_id\")},"
                            + " inverseJoinColumns = {@JoinColumn(name = \"tag_id\")})";
            assertTrue(p.file("CrmQuote").contains(named), p.file("CrmQuote"));
            assertTrue(p.named("schema-h2.sql")
                    .contains("CREATE TABLE cr_quot_tag (\n    quot_id BIGINT NOT NULL,\n    tag_id"));
        }
        // Beside the entity's own list the prefixes are in the name, as in a column.
        String own = list.replace(field, field + "      tags: List<Tag> @ManyToMany\n");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", own)) {
            String ddl = p.named("schema-h2.sql");
            assertTrue(ddl.contains("CREATE TABLE cr_quot_tag ("), ddl);
            assertTrue(ddl.contains("CREATE TABLE cr_quot_hm_crt_tag ("), ddl);
        }
    }

    @Test
    @DisplayName("JPA: a list of plain values has a table and columns by the dictionary, as one of value objects")
    public void theTableOfAListOfPlainValues() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        naming(WORDS);
        String list = VALUES.replace(
                        "home: Address @embedded(home)\n",
                        "tags: List<String> @jpa:ElementCollection\n      roles: List<String>\n")
                .replace(" @index(columnList=\"home_zip_code\")", "");
        for (String language : new String[] {"java", "kotlin"}) {
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", "", list)) {
                String entity = p.file("CrmQuote");
                assertTrue(entity.contains("@CollectionTable(name = \"cr_quot_tag\", joinColumns = "), entity);
                assertTrue(entity.contains("JoinColumn(name = \"quot_id\")"), entity);
                assertEquals(2, entity.split("@CollectionTable", -1).length, entity);
                String ddl = p.named("schema-h2.sql");
                assertTrue(ddl.contains("CREATE TABLE cr_quot_tag (\n    quot_id BIGINT NOT NULL,\n    tag"), ddl);
                assertFalse(ddl.contains("crm_quote"), ddl);
            }
        }
        // One the DSL names itself, and a build without a dictionary.
        String own = list.replace(
                "@jpa:ElementCollection", "@jpa:ElementCollection @jpa:CollectionTable(name=\"own_tags\")");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", own)) {
            assertTrue(p.named("schema-h2.sql").contains("CREATE TABLE own_tags ("), p.named("schema-h2.sql"));
        }
        unset();
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", list)) {
            assertFalse(p.file("CrmQuote").contains("CollectionTable"), p.file("CrmQuote"));
        }
    }

    @Test
    @DisplayName("JPA: a code, a prefix, a join table and a list of codes; the DDL has them as the entity does")
    public void whatOnlyTheDictionaryNames() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        naming(WORDS);
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", APART)) {
            String entity = p.file("CrmQuote");
            // The area code says the domain: crm is not said again.
            assertTrue(entity.contains("@Table(name = \"cr_quot\", indexes = "), entity);
            assertTrue(entity.contains("@Column(name = \"role_cd\", length = 10)"), entity);
            assertTrue(entity.contains("@Column(name = \"TEL_NO\", length = 20)"), entity);
            assertTrue(entity.contains("column = @Column(name = \"hm_zip_cd\", length = 95)"), entity);
            assertTrue(entity.contains("@Column(name = \"zip_cd_bidx\", length = 22)"), entity);
            assertTrue(
                    entity.contains(
                            "@JoinTable(name = \"cr_quot_tag\", joinColumns = {@JoinColumn(name = \"quot_id\")},"
                                    + " inverseJoinColumns = {@JoinColumn(name = \"tag_id\")})"),
                    entity);
            assertTrue(
                    entity.contains(
                            "@JoinTable(name = \"cr_quot_prnt\", joinColumns = {@JoinColumn(name = \"quot_id\")},"
                                    + " inverseJoinColumns = {@JoinColumn(name = \"prnt_quot_id\")})"),
                    entity);
            assertTrue(
                    entity.contains("@CollectionTable(name = \"cr_quot_role\", joinColumns = @JoinColumn(name ="
                            + " \"quot_id\"))"),
                    entity);
            String ddl = p.named("schema-h2.sql");
            for (String part : new String[] {
                "CREATE TABLE cr_quot (",
                "    role_cd VARCHAR(10)",
                "    tel_no VARCHAR(20)",
                "    hm_zip_cd VARCHAR(95)",
                "    hm_city VARCHAR(50)",
                "    zip_cd_bidx VARCHAR(22)",
                "CREATE TABLE cr_quot_tag (\n    quot_id BIGINT NOT NULL,\n    tag_id BIGINT NOT NULL\n);",
                "CREATE TABLE cr_quot_prnt (\n    quot_id BIGINT NOT NULL,\n    prnt_quot_id BIGINT NOT NULL\n);",
                "CREATE TABLE cr_quot_role (\n    quot_id BIGINT NOT NULL,\n    role_cd "
            }) assertTrue(ddl.contains(part), part + "\n" + ddl);
            assertTrue(p.named("schema.yml").contains("role: string(10) @Column(name = \"role_cd\""), "schema.yml");
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", APART)) {
            String entity = p.file("CrmQuote");
            assertTrue(
                    entity.contains("@JoinTable(name = \"cr_quot_tag\", joinColumns = [JoinColumn(name = \"quot_id\")],"
                            + " inverseJoinColumns = [JoinColumn(name = \"tag_id\")])"),
                    entity);
            assertTrue(entity.contains("joinColumns = [JoinColumn(name = \"quot_id\")])"), entity);
        }
        // The table of a list of codes the DSL names itself.
        String own = APART.replace("List<UserRole>", "List<UserRole> @jpa:CollectionTable(name=\"own_roles\")");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", own)) {
            assertEquals(2, p.file("CrmQuote").split("@CollectionTable", -1).length, p.file("CrmQuote"));
            String ddl = p.named("schema-h2.sql");
            assertTrue(ddl.contains("CREATE TABLE own_roles (") && !ddl.contains("cr_quot_role"), ddl);
        }
    }

    @Test
    @DisplayName("mapping: xml: orm.xml has the names, the join table's columns too, and the DDL those")
    public void inOrmXml() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        naming(WORDS);
        String model = APART.replaceAll("      (roles|parent): .*\n", "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "    mapping: xml\n", model)) {
            String xml = p.named("orm.xml");
            assertTrue(xml.contains("<join-table name=\"cr_quot_tag\">"), xml);
            assertTrue(xml.contains("<inverse-join-column name=\"tag_id\"/>"), xml);
            String ddl = p.named("schema-h2.sql");
            assertTrue(
                    ddl.contains(
                            "CREATE TABLE cr_quot_tag (\n    quot_id BIGINT NOT NULL,\n    tag_id BIGINT NOT NULL\n);"),
                    ddl);
        }
    }

    @Test
    @DisplayName("upper case: the DDL, the mapper and the entity, a name the DSL gives too")
    public void inUpperCase() throws Exception {
        naming(WORDS, PhysicalNames.LETTER_CASE, "upper");
        String model = APART.replaceAll("      (tags|roles|parent): .*\n", "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", model)) {
            String xml = p.named("CrmQuoteRepository.xml");
            assertTrue(xml.contains("<result property=\"role\" column=\"ROLE_CD\""), xml);
            assertTrue(xml.contains("INSERT INTO CR_QUOT"), xml);
            assertTrue(xml.contains("t.ZIP_CD_BIDX = #{"), xml);
            assertFalse(xml.contains("t.tel_no") || xml.contains("quot_id"), xml);
            // No ddl { databases }: MyBatis's own H2 schema.
            String ddl = p.named("crm-schema.sql");
            assertTrue(
                    ddl.contains(
                            "CREATE TABLE CR_QUOT (\n    QUOT_ID BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL,"),
                    ddl);
            assertTrue(ddl.contains("    HM_ZIP_CD VARCHAR(95)") && ddl.contains("    TEL_NO VARCHAR(20)"), ddl);
        }
        System.setProperty(DdlConfig.DATABASES, "oracle");
        System.setProperty(DdlConfig.COMMENTS, "true");
        try (GeneratedProject p = GeneratedProject.ok(
                "layered",
                "java",
                "jpa",
                "    table:\n      prefix: x_\n",
                model.replace("@column(TEL_NO)", "@column(tel_no) -- Telephone"))) {
            String entity = p.file("CrmQuote");
            assertTrue(entity.contains("@Column(name = \"TEL_NO\", length = 20)"), entity);
            assertTrue(entity.contains("@Column(name = \"ZIP_CD_BIDX\", length = 22)"), entity);
            String ddl = p.named("schema-oracle.sql");
            assertTrue(
                    ddl.contains(
                            "CREATE TABLE X_CR_QUOT (\n    QUOT_ID NUMBER(19) GENERATED BY DEFAULT ON NULL AS IDENTITY"),
                    ddl);
            assertTrue(ddl.contains("COMMENT ON COLUMN X_CR_QUOT.TEL_NO IS 'Telephone'"), ddl);
        } finally {
            System.clearProperty(DdlConfig.COMMENTS);
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, jpa, lower", "hexagonal, jpa, upper", "layered, mybatis, upper", "ddd, mybatis, lower"})
    @DisplayName(
            "the semantic model has the names of the tables: what it leaves out, joins on, and embeds with a prefix")
    public void theSemanticModelHasTheNamesOfTheTables(String architecture, String mode, String letters)
            throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty("elasticore.publisher.rules.add", "ossie-export");
        naming(WORDS, PhysicalNames.LETTER_CASE, letters);
        String model = String.join(
                "\n",
                "entity:",
                "  Address:",
                "    meta: entity @embeddable",
                "    fields:",
                "      zipCode: string(10)",
                "      city: string(50) @writeonly",
                "  Product:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields:",
                "      productCode: string(20) @id",
                "  PolicyQuote:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields:",
                "      quoteId: long @id @sequence",
                "      phoneNumber: string(20) @writeonly",
                // The identity's name on a column of its own: the join is the relation's.
                "      productCode: string(20) @column(tag_cd)",
                "      product: Product @ManyToOne",
                "      parent: PolicyQuote @ManyToOne @sensitive",
                "      home: Address @embedded(home)",
                "");
        // A key of two columns, which MyBatis does not take: the relation keeps the names JPA gives.
        boolean composite = "jpa".equals(mode);
        if (composite) {
            model += "      line: Line @ManyToOne\n  Line:\n    meta: entity @root @expose(20) @access(*=public)\n"
                    + "    fields:\n      lineNumber: long @id\n      tagNumber: long @id\n";
        }
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", model)) {
            JsonNode doc = new ObjectMapper(new YAMLFactory()).readTree(p.named("semantic_model.yml"));
            JsonNode quote = doc.get("datasets").get(1);
            assertEquals(
                    names(letters, "cr_plcy_quot"),
                    names("", quote.get("source").asText()));
            Set<String> fields = new HashSet<String>();
            for (JsonNode f : quote.get("fields")) fields.add(f.get("name").asText());
            Set<String> expected = names(letters, "quot_id", "tag_cd", "prdt_cd", "hm_zip_cd");
            if (composite) expected.addAll(names(letters, "line_ln_no", "line_tag_no"));
            assertEquals(expected, fields);
            Set<String> omitted = values(
                    quote.get("nonportable_extensions").get(0).get("data").get("omitted_columns"));
            assertEquals(names(letters, "phone_no", "prnt_quot_id", "hm_city"), omitted);

            assertEquals(composite ? 2 : 1, doc.get("relationships").size(), p.named("semantic_model.yml"));
            JsonNode product = doc.get("relationships").get(0);
            assertEquals(names(letters, "prdt_cd"), values(product.get("from_columns")));
            assertEquals(names(letters, "prdt_cd"), values(product.get("to_columns")));
            if (composite) {
                JsonNode line = doc.get("relationships").get(1);
                assertEquals(names(letters, "line_ln_no", "line_tag_no"), values(line.get("from_columns")));
                assertEquals(names(letters, "ln_no", "tag_no"), values(line.get("to_columns")));
            }

            // Every one of them is a column of the table, and the table has no other.
            Set<String> all = new HashSet<String>(fields);
            all.addAll(omitted);
            assertEquals(
                    columnsOf(p.named("schema-h2.sql")).get(quote.get("source").asText()), all);
        }
    }

    private static Set<String> names(String letters, String... names) {
        Set<String> out = new HashSet<String>();
        for (String n : names) out.add("upper".equals(letters) ? n.toUpperCase(Locale.ROOT) : n);
        return out;
    }

    private static Set<String> values(JsonNode list) {
        Set<String> out = new HashSet<String>();
        for (JsonNode each : list) out.add(each.asText());
        return out;
    }

    /** The columns of each table a schema creates. */
    private static Map<String, Set<String>> columnsOf(String ddl) {
        Map<String, Set<String>> tables = new HashMap<String, Set<String>>();
        Matcher table = Pattern.compile("CREATE TABLE (\\w+) \\((.*?)\\n\\);", Pattern.DOTALL)
                .matcher(ddl);
        while (table.find()) {
            Set<String> columns = new HashSet<String>();
            Matcher column = Pattern.compile("(?m)^    (?!CONSTRAINT|PRIMARY|UNIQUE|FOREIGN)(\\w+) ")
                    .matcher(table.group(2));
            while (column.find()) columns.add(column.group(1));
            tables.put(table.group(1), columns);
        }
        return tables;
    }

    @Test
    @DisplayName("every unknown word is said in one run, with its field; warn and snake keep the name")
    public void theUnknownWords() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Shipment:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields:",
                "      shipmentId: long @id @sequence",
                "      grossWeight: int",
                "      memo: string(100)",
                "      tag: Tag @ManyToOne",
                "      carrier: Tag @ManyToOne",
                "      dockCode: string(10) @column(DCK_CD)",
                "  Tag:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields:",
                "      tagId: long @id @sequence",
                "");
        System.setProperty(DdlConfig.DATABASES, "h2");
        naming(WORDS);
        String file = dir.resolve("words.yml").toString().replace('\\', '/');
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
            assertEquals(1, p.code, p.log);
            assertEquals(
                    Arrays.asList(
                            at(5) + "[crm] Shipment.shipmentId: 'shipment' is not in " + file
                                    + " - add it under words:, or give the name with @column",
                            at(6) + "[crm] Shipment.grossWeight: 'gross', 'weight' are not in " + file
                                    + " - add them under words:, or give the name with @column",
                            at(9) + "[crm] Shipment.carrier: 'carrier' is not in " + file
                                    + " - add it under words:, or give the name with @column",
                            at(2) + "[crm] Shipment: 'shipment' is not in " + file
                                    + " - add it under words:, or give the name with @table"),
                    p.failures);
            assertTrue(p.log.contains("4 word(s) are not in " + file + ": carrier, gross, shipment, weight"), p.log);
            assertNull(p.named("schema-h2.sql"), "no DDL of half the names");
        }
        for (String setting : new String[] {"warn", "snake"}) {
            System.setProperty(PhysicalNames.UNKNOWN_WORD, setting);
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
                String ddl = p.named("schema-h2.sql");
                assertTrue(ddl.contains("CREATE TABLE shipment (") && ddl.contains("CREATE TABLE cr_tag ("), ddl);
                // The whole name stays, not the unknown word alone; the key behind a relation is the target's.
                assertTrue(ddl.contains("    shipment_id ") && ddl.contains("    gross_weight INTEGER"), ddl);
                assertTrue(ddl.contains("    carrier_tag_id BIGINT") && ddl.contains("    tag_id BIGINT,"), ddl);
                assertTrue(ddl.contains("    dck_cd VARCHAR(10)"), ddl);
                String warning = "[crm] Shipment.grossWeight: 'gross', 'weight' are not in " + file
                        + " - the name stays as it is without the dictionary";
                assertEquals(setting.equals("warn"), p.log.contains(warning), p.log);
            }
        }
    }

    /** Where a refusal points: the line of the model it is about. */
    private static String at(int line) {
        return "src/main/resources/blueprint/crm/model/model.yml:" + line + ": ";
    }

    private List<String> refused(String... fields) throws Exception {
        String model = "entity:\n  PolicyQuote:\n    meta: entity @root @expose(20) @access(*=public)\n    fields:\n"
                + "      quoteId: long @id @sequence\n      " + String.join("\n      ", fields) + "\n" + ENUM;
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
            assertEquals(p.failures.isEmpty() ? 0 : 1, p.code, p.log);
            return p.failures;
        }
    }

    @Test
    @DisplayName("a class word is for its types")
    public void aClassWordOnAnotherType() throws Exception {
        naming(WORDS);
        String file = dir.resolve("words.yml").toString().replace('\\', '/');
        assertEquals(
                Arrays.asList(
                        at(6) + "[crm] PolicyQuote.inceptionDate: a name ending in 'date' (DT) is for date in " + file
                                + ", and the field is string - name or type it otherwise, or name its column with @column"),
                refused("inceptionDate: string(8)"));
        assertEquals(
                Arrays.asList(),
                refused(
                        "inceptionDate: string(8) @column(INCP_YMD)",
                        "roleCode: UserRole",
                        "totalAmount: decimal(10.2)",
                        "createdAt: timestamp",
                        "memo: text"));
        System.setProperty(PhysicalNames.UNKNOWN_WORD, "warn");
        assertEquals(Arrays.asList(), refused("inceptionDate: string(8)"));
    }

    @Test
    @DisplayName("two names that became one, and a name a database does not take, are refused with both")
    public void whatTheDatabaseWouldRefuse() throws Exception {
        naming(WORDS);
        assertEquals(
                Arrays.asList(at(6)
                        + "[crm] PolicyQuote.tag and PolicyQuote.tags are both the column tag - name one of them with"
                        + " @column, or, for a relation and the field that holds its key, write @joinBy on the"
                        + " relation"),
                refused("tag: string(10)", "tags: string(10)"));
        assertEquals(Arrays.asList(), refused("tag: string(10)", "tags: string(10) @column(TAGS)"));

        String two = "entity:\n  Tag:\n    meta: entity @root @expose(20) @access(*=public)\n    fields:\n"
                + "      tagId: long @id @sequence\n  Tags:\n    meta: entity @root @expose(20) @access(*=public)\n"
                + "    fields:\n      tagId: long @id @sequence\n";
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "mybatis", "3", "", two)) {
            assertEquals(
                    Arrays.asList(
                            at(6) + "[crm] Tags and Tag are both the table cr_tag - name one of them with @table"),
                    p.failures);
        }
        String longWords = WORDS.replace("MEMO", "M123456789012345678901234567890123456789012345678901234567890123");
        naming(longWords);
        assertEquals(
                Arrays.asList(at(6)
                        + "[crm] PolicyQuote.memo: m123456789012345678901234567890123456789012345678901234567890123 is"
                        + " 64 characters, and PostgreSQL takes 63 - shorten an abbreviation, or give the name with"
                        + " @column; if the project does not use it, name its databases in ddl { }"),
                refused("memo: string(10)"));
        System.setProperty(DdlConfig.DATABASES, "oracle");
        assertEquals(Arrays.asList(), refused("memo: string(10)"));
    }

    @Test
    @DisplayName("an area the dictionary has not, and settings that are none")
    public void theSettings() throws Exception {
        naming(WORDS.replace("  crm: CR", "  other: CR"));
        String file = dir.resolve("words.yml").toString().replace('\\', '/');
        assertEquals(
                Arrays.asList("[crm] naming: " + file + " has no area for the domain - area: crm: ..."), refused());
        // No area asked for: the words alone.
        System.clearProperty(PhysicalNames.TABLE);
        System.setProperty(DdlConfig.DATABASES, "h2");
        String model = model(false).replace("cr_prdt", "prdt");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", model)) {
            assertTrue(p.named("schema-h2.sql").contains("CREATE TABLE plcy_quot ("), p.named("schema-h2.sql"));
        }
        String[][] wrong = {
            {PhysicalNames.TABLE, "{area}_{word}", "naming: table = '{area}_{word}' - {words}, with {area} before it"},
            {PhysicalNames.UNKNOWN_WORD, "stop", "naming: unknownWord = 'stop' - fail, warn or snake"},
            {PhysicalNames.LETTER_CASE, "camel", "naming: letterCase = 'camel' - upper or lower"},
            {PhysicalNames.DICTIONARY, dir.resolve("none.yml").toString(), "naming: there is no dictionary at"},
            {PhysicalNames.DICTIONARY, "", "naming: no dictionary is named - dictionary = 'meta/words.yml'"}
        };
        for (String[] w : wrong) {
            naming(WORDS, w[0], w[1]);
            try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model(false))) {
                assertEquals(1, p.code);
                assertTrue(p.log.contains("[elcore3] " + w[2]) && p.log.contains("No source was written"), p.log);
                assertNull(p.file("PolicyQuote"));
            }
            System.clearProperty(PhysicalNames.UNKNOWN_WORD);
            System.clearProperty(PhysicalNames.LETTER_CASE);
        }
    }

    /** The parent's row holds a @rollup entity's columns, and TABLE_PER_CLASS copies the parent's into its own. */
    @ParameterizedTest
    @CsvSource({
        "@root, @extend(Tag) @rollup, true",
        "@abstract(entity) @jpa:Inheritance(strategy=InheritanceType.TABLE_PER_CLASS), @extend(Tag), true",
        "@abstract(entity) @jpa:Inheritance(strategy=InheritanceType.JOINED), @extend(Tag), false"
    })
    @DisplayName("a name that became one of the parent's is refused where both are in one row")
    public void aNameOfTheParentsRow(String parent, String child, boolean refused) throws Exception {
        naming(WORDS);
        String model = "entity:\n  Tag:\n    meta: entity @expose(20) @access(*=public) " + parent + "\n    fields:\n"
                + "      tagId: long @id @sequence(SEQUENCE)\n      tag: string(10)\n  LineTag:\n    meta: entity @expose(20)"
                + " @access(*=public) " + child + "\n    fields:\n      tags: string(10)\n";
        List<String> expected = refused
                ? Arrays.asList(
                        at(10) + "[crm] LineTag.tags and tag of the entity it extends are both the column tag of one"
                                + " row - name one of them with @column")
                : Collections.<String>emptyList();
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
            assertEquals(expected, p.failures, p.log);
        }
        try (GeneratedProject p = GeneratedProject.ok(
                "layered", "java", "jpa", "", model.replace("tags: string(10)", "tags: string(10) @column(TAGS)"))) {
            assertTrue(p.failures.isEmpty(), p.log);
        }
    }

    /** One table holds the columns of every entity of the hierarchy, and the one that tells them apart. */
    @Test
    @DisplayName("two names that became one in the one table of a hierarchy are refused, and one of its discriminator")
    public void aNameInTheOneTableOfAHierarchy() throws Exception {
        naming(WORDS + "  - \n".substring(4) + "");
        String root = "entity:\n  Line:\n    meta: entity @root @expose(20) @access(*=public) %s\n    fields:\n"
                + "      lineId: long @id @sequence(SEQUENCE)\n      %s\n";
        String child =
                "  %s:\n    meta: entity @expose(20) @access(*=public) @extend(Line) @rollup\n    fields:\n      %s\n";
        String model = String.format(root, "", "memo: string(10)")
                + String.format(child, "Tag", "tag: string(10)")
                + String.format(child, "Role", "tags: int");
        assertEquals(
                Arrays.asList(
                        at(14) + "[crm] Role.tags and Tag.tag are both the column tag of the one table of Line - name"
                                + " one of them with @column"),
                failures(model));
        assertEquals(Collections.emptyList(), failures(model.replace("tags: int", "tags: int @column(TAGS)")));
        // A field both have shares its column, as it does without a dictionary.
        assertEquals(Collections.emptyList(), failures(model.replace("tags: int", "tag: string(10)")));

        naming(WORDS.replace("  memo: MEMO", "  memo: DTYPE"));
        String said =
                "[crm] Line.memo: dtype is the column that tells the entities of the table apart - name the field's"
                        + " with @column, or that one with @jpa:DiscriminatorColumn(name = \"...\") on Line";
        model = model.replace("tags: int", "roles: int");
        assertEquals(Collections.singletonList(at(6) + said), failures(model));
        assertEquals(
                Collections.emptyList(),
                failures(model.replace(
                        "@access(*=public) \n", "@access(*=public) @jpa:DiscriminatorColumn(name = \"kind\")\n")));
        // The same word is a column like any other where there is no hierarchy.
        assertEquals(Collections.emptyList(), failures(String.format(root, "", "memo: string(10)")));
    }

    private static List<String> failures(String model) throws Exception {
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
            assertEquals(p.failures.isEmpty() ? 0 : 1, p.code, p.log);
            return p.failures;
        }
    }

    @Test
    @DisplayName("a name that is a column of the audit table is refused where the entity is audited")
    public void aNameOfTheAuditTable() throws Exception {
        naming(WORDS.replace("  memo: MEMO", "  memo: REV"));
        String model = "entity:\n  Line:\n    meta: entity @root @expose(20) @access(*=public) @audited\n    fields:\n"
                + "      lineId: long @id @sequence\n      memo: int\n";
        assertEquals(
                Collections.singletonList(at(6)
                        + "[crm] Line.memo: rev is a column Envers gives the audit table of an @audited entity - name"
                        + " the field's with @column"),
                failures(model));
        assertEquals(Collections.emptyList(), failures(model.replace(" @audited", "")));
    }

    /** An entity without @extend is folded into the one its @rollup names. */
    @Test
    @DisplayName("the parent a @rollup names is a parent like any other")
    public void theParentARollupNames() throws Exception {
        naming(WORDS);
        String model = "entity:\n  Line:\n    meta: entity @root @expose(20) @access(*=public)\n    fields:\n"
                + "      lineId: long @id @sequence(SEQUENCE)\n      tag: string(10)\n  Tag:\n    meta: entity"
                + " @rollup(entity=Line)\n    fields:\n      tags: string(10)\n";
        assertEquals(
                Collections.singletonList(
                        at(10) + "[crm] Tag.tags and tag of the entity it extends are both the column tag"
                                + " of one row - name one of them with @column"),
                failures(model));
    }

    @Test
    @DisplayName("a word missing in a prefix points at the field")
    public void anUnknownPrefix() throws Exception {
        naming(WORDS);
        String model =
                "entity:\n  Address:\n    meta: entity @embeddable\n    fields:\n      city: string(50)\n  Line:\n"
                        + "    meta: entity @root @expose(20) @access(*=public)\n    fields:\n      lineId: long @id @sequence\n"
                        + "      home: Address @embedded(ship)\n";
        assertEquals(
                Collections.singletonList(at(10) + "[crm] Line.home: @embedded(ship): 'ship' is not in "
                        + dir.resolve("words.yml").toString().replace('\\', '/') + " - add it under words:"),
                failures(model));
    }

    @Test
    @DisplayName("a collection of an @abstract class or a @rollup entity keeps its table's name, and the build says so")
    public void aCollectionTheDictionaryCannotName() throws Exception {
        naming(WORDS);
        System.setProperty(DdlConfig.DATABASES, "h2");
        String model = "entity:\n  Line:\n    meta: entity @abstract\n    fields:\n      roles: List<UserRole>\n"
                + "  Tag:\n    meta: entity @root @extend(Line) @expose(20) @access(*=public)\n    fields:\n"
                + "      tagId: long @id @sequence\n" + ENUM;
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(
                    p.log.contains(
                            at(5) + "[crm] Line.roles: the table of a collection of an @abstract class keeps the names"
                                    + " JPA gives it and its columns, not the dictionary's"),
                    p.log);
        }
    }

    @Test
    @DisplayName(
            "of an @abstract class above a value object the dictionary names the lists of references, and the build says the others")
    public void theCollectionsAboveAValue() throws Exception {
        naming(WORDS);
        System.setProperty(DdlConfig.DATABASES, "h2");
        String model = "entity:\n  Line:\n    meta: entity @abstract\n    fields:\n      roles: List<UserRole>\n"
                + "      tags: List<Tag> @ManyToMany\n"
                + "  Tag:\n    meta: entity @root\n    fields:\n      tagId: long @id @sequence\n"
                + "  Place:\n    meta: entity @embeddable @extend(Line)\n    fields:\n      city: string(20)\n"
                + "  Product:\n    meta: entity @root @expose(20) @access(*=public)\n    fields:\n"
                + "      productId: long @id @sequence\n      home: Place @embedded(home)\n%s" + ENUM;
        String above =
                "Line.%s: the table of a collection of an @abstract class keeps the names JPA gives it and its columns,"
                        + " not the dictionary's - declare the collection on the ";
        String tags = String.format(above, "tags");
        String roles = String.format(above, "roles");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", String.format(model, ""))) {
            assertTrue(p.log.contains(roles + "entity that holds the value where they matter"), p.log);
            assertFalse(p.log.contains(tags), p.log);
            String ddl = p.named("schema-h2.sql");
            assertTrue(
                    ddl.replaceAll("\\s+", " ")
                            .contains("CREATE TABLE cr_prdt_tag ( prdt_id BIGINT NOT NULL, tag_id BIGINT NOT NULL )"),
                    ddl);
        }
        // An entity that takes them over too has a table of its own for each.
        String policy =
                "  Policy:\n    meta: entity @root @extend(Line)\n    fields:\n      policyId: long @id @sequence\n";
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", String.format(model, policy))) {
            for (String list : new String[] {tags, roles})
                assertTrue(p.log.contains(list + "entities that extend it where they matter"), p.log);
        }
    }

    @Test
    @DisplayName("a MongoDB domain keeps the names of the model, and says so")
    public void mongoKeepsItsNames() throws Exception {
        String model = "entity:\n  PolicyQuote:\n    meta: entity @root @expose(20) @access(*=public)\n    fields:\n"
                + "      quoteId: long @id @sequence\n      phoneNumber: string(20) @search(eq)\n";
        Map<String, String> without;
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mongo", "", model)) {
            without = written(p);
            assertFalse(p.log.contains("naming"), p.log);
        }
        naming(WORDS, PhysicalNames.LETTER_CASE, "upper");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mongo", "", model)) {
            assertEquals(without, written(p));
            assertTrue(
                    p.log.contains("[crm] elasticore { naming } names tables and columns - the documents of a MongoDB"
                            + " domain keep the names of the model"),
                    p.log);
        }
    }
}
