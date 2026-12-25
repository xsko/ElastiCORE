package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The column @column (@col, @db) names is the field's everywhere - the entity or orm.xml, the mapper XML, the DDL of
 * each database, schema.yml and the semantic model - whatever the field's type is and wherever it is declared. JPA
 * left it out for an enumeration, and MyBatis for one that @db names.
 */
public class NamedColumnsTest {

    private static final String RULES = "elasticore.publisher.rules.add";

    private final String databases = System.getProperty(DdlConfig.DATABASES);
    private final String rules = System.getProperty(RULES);

    @AfterEach
    void restore() {
        set(DdlConfig.DATABASES, databases);
        set(RULES, rules);
    }

    private static void set(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    private static final String ENUMS = String.join(
            "\n",
            "enumeration:",
            "  UserRole:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(10)",
            "      name: string(50)",
            "    enum:",
            "      ADMIN: ADM,Admin",
            "      USER: USR,User",
            "  Grade:",
            "    meta: enum",
            "    fields:",
            "      label: string(50)",
            "    enum:",
            "      LOW: Low",
            "      HIGH: High",
            "");

    /** Every kind of field that takes a column name: its own, a parent's, a value object's. */
    private static final String MODEL = ENUMS
            + String.join(
                    "\n",
                    "entity:",
                    "  Stamp:",
                    "    meta: entity @abstract",
                    "    fields:",
                    "      frameRole: UserRole @column(FRAME_ROLE_CD)",
                    "      frameGrade: Grade @db(FRAME_GRADE_CD)",
                    "  Place:",
                    "    meta: entity @embeddable",
                    "    fields:",
                    "      zone: UserRole @column(ZONE_CD)",
                    "      area: Grade @db(AREA_CD)",
                    "  Addr:",
                    "    meta: entity @embeddable @extend(Place)",
                    "    fields:",
                    "      kind: UserRole @column(KIND_CD)",
                    "      level: Grade @db(LVL_CD)",
                    "      street: string(100) @column(STREET_NM)",
                    "  Company:",
                    "    meta: entity @root @editable @expose(20)",
                    "    fields:",
                    "      companyNo: long @id @sequence @column(COMP_NO)",
                    "  Member:",
                    "    meta: entity @root @editable @expose(20) @extend(Stamp) @table(TB_MEMBER)"
                            + " @Index(name=\"ix_was\", columnList=\"role, SUB_ROLE desc,kind,frame_role,zone\")"
                            + " @Index(name=\"ix_now\", columnList=\"ROLE_CD,PLAIN_NM\")",
                    "    fields:",
                    "      memberNo: long @id @sequence @column(MBR_NO)",
                    "      role: UserRole! @column(ROLE_CD) @search(eq)",
                    "      subRole: UserRole @col(SUB_ROLE_CD) @search(in)",
                    "      dbRole: UserRole @db(DB_ROLE_CD) @unique",
                    "      namedRole: UserRole @column(name=NAMED_ROLE_CD)",
                    "      grade: Grade @column(GRADE_CD) @search(eq)",
                    "      gradeName: Grade @column(GRADE_NM_CD) @jpa:Enumerated(STRING)",
                    "      plainRole: UserRole",
                    "      plain: string(20) @db(PLAIN_NM)",
                    "      balance: money(12.2) @column(BAL_AMT)",
                    "      cnt: quantity @col(ITEM_CNT)",
                    "      joinedOn: date @column(JOIN_DT)",
                    "      phone: string(20) @encrypt @search(eq) @column(PHONE_ENC)",
                    "      company: Company @ManyToOne @column(COMP_REF)",
                    "      sponsorNo: long @column(SPONSOR_NO)",
                    "      sponsor: Company @ManyToOne @joinBy(sponsorNo)",
                    "      home: Addr @Embedded",
                    "      work: Addr @embedded(wk)",
                    "");

    /** The columns of the table, for every store. A prefix is put before the part's own name, as it always was. */
    private static final Set<String> COLUMNS = new TreeSet<String>(Arrays.asList(
            ("frame_role_cd frame_grade_cd mbr_no role_cd sub_role_cd db_role_cd named_role_cd grade_cd grade_nm_cd"
                            + " plain_role plain_nm bal_amt item_cnt join_dt phone_enc phone_enc_bidx comp_ref sponsor_no"
                            + " kind_cd lvl_cd street_nm wk_kind wk_level wk_street zone_cd area_cd wk_zone wk_area")
                    .split(" ")));

    /** Each enumeration field, and the column the DSL names. */
    private static final Map<String, String> ENUM_COLUMNS = new LinkedHashMap<String, String>();

    static {
        ENUM_COLUMNS.put("role", "ROLE_CD");
        ENUM_COLUMNS.put("subRole", "SUB_ROLE_CD");
        ENUM_COLUMNS.put("dbRole", "DB_ROLE_CD");
        ENUM_COLUMNS.put("namedRole", "NAMED_ROLE_CD");
        ENUM_COLUMNS.put("grade", "GRADE_CD");
        ENUM_COLUMNS.put("gradeName", "GRADE_NM_CD");
        ENUM_COLUMNS.put("frameRole", "FRAME_ROLE_CD");
        ENUM_COLUMNS.put("frameGrade", "FRAME_GRADE_CD");
    }

    private static GeneratedProject generated(String architecture, String language, String mode, String config)
            throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql,oracle,sqlserver");
        System.setProperty(RULES, "ossie-export");
        return GeneratedProject.ok(architecture, language, mode, config, MODEL);
    }

    private static Set<String> columnsOf(String ddl) {
        Matcher table = Pattern.compile("CREATE TABLE tb_member \\(\n(.*?)\n\\);", Pattern.DOTALL)
                .matcher(ddl.replace("\r\n", "\n"));
        assertTrue(table.find(), ddl);
        Set<String> out = new TreeSet<String>();
        for (String line : table.group(1).split("\n")) {
            String column = line.trim().split(" ")[0];
            if (!column.equals("PRIMARY")) out.add(column);
        }
        return out;
    }

    /** The DDL, the indexes, schema.yml and the semantic model: the same words for every store. */
    private static void assertNamed(GeneratedProject p, String where) throws Exception {
        for (String db : new String[] {"h2", "postgresql", "oracle", "sqlserver"}) {
            String ddl = p.named("schema-" + db + ".sql");
            assertEquals(COLUMNS, columnsOf(ddl), where + " " + db);
            assertTrue(ddl.contains("INDEX ix_now ON tb_member (role_cd, plain_nm)"), where + ddl);
            // The index that calls the columns by their fields, over each store.
            assertTrue(
                    Pattern.compile("INDEX ix_was ON tb_member \\(role_cd, sub_role_cd( DESC)?, kind_cd, frame_role_cd,"
                                    + " zone_cd\\)")
                            .matcher(ddl)
                            .find(),
                    where + ddl);
            assertTrue(ddl.contains("ON tb_member (db_role_cd)"), where + ddl);
        }
        String schema = p.named("schema.yml");
        String member = schema.substring(schema.indexOf("\n  Member:"));
        String semantic = p.named("semantic_model.yml");
        for (Map.Entry<String, String> en : ENUM_COLUMNS.entrySet()) {
            assertTrue(
                    member.contains("      " + en.getKey() + ": string(")
                            && Pattern.compile("\n      " + en.getKey() + ": [^\n]*@Column\\(name = \"" + en.getValue()
                                            + "\"")
                                    .matcher(member)
                                    .find(),
                    where + en + "\n" + member);
            assertTrue(semantic.contains("name: " + en.getValue()), where + en + "\n" + semantic);
        }
    }

    @Test
    @DisplayName("JPA, Java and Kotlin, layered and hexagonal: an enumeration's column is the one the DSL names")
    public void jpaReadsTheNameOnAnEnumeration() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            for (String architecture : new String[] {"layered", "hexagonal"}) {
                String where = architecture + " " + language + ": ";
                try (GeneratedProject p = generated(architecture, language, "jpa", "")) {
                    assertNamed(p, where);
                    String member = p.file("Member") + p.file("Stamp") + p.file("Addr") + p.file("Place");
                    if (p.file("MemberBase") != null) member += p.file("MemberBase");
                    assertTrue(member.contains("@Column(name = \"ROLE_CD\", nullable = false, length = 10)"), member);
                    assertTrue(member.contains("@Column(name = \"DB_ROLE_CD\", length = 10, unique = true)"), member);
                    assertTrue(member.contains("@Column(name = \"GRADE_CD\")"), member);
                    for (String column : ENUM_COLUMNS.values()) {
                        assertTrue(
                                member.contains("@Column(name = \"" + column + "\""), where + column + "\n" + member);
                    }
                    assertTrue(member.contains("@Column(name = \"KIND_CD\", length = 10)"), member);
                    assertTrue(member.contains("@Column(name = \"LVL_CD\")"), member);
                    assertTrue(member.contains("@Column(name = \"ZONE_CD\", length = 10)"), member);
                    assertTrue(member.contains("@Column(name = \"AREA_CD\")"), member);
                    // An index that calls the columns as they were before 3.1 calls them as they are now.
                    assertTrue(
                            member.contains("columnList = \"ROLE_CD,SUB_ROLE_CD desc,KIND_CD,FRAME_ROLE_CD,ZONE_CD\""),
                            where + member);
                    assertFalse(p.log.contains("has no column"), p.log);
                }
            }
        }
    }

    @Test
    @DisplayName("an index on a column another field has taken over stays that field's")
    public void theOldNameTakenByAnotherField() throws Exception {
        String model = ENUMS + "entity:\n  Note:\n"
                + "    meta: entity @expose(20) @Index(name=\"ix_role\", columnList=\"role\")"
                + " @Index(name=\"ix_grade\", columnList=\"grade\")\n    fields:\n"
                + "      noteId: long @id @sequence\n"
                + "      role: UserRole @column(ROLE_CD)\n"
                + "      grade: UserRole @column(GRADE_CD)\n"
                + "      oldRole: string(10) @column(role)\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(p.file("Note").contains("columnList = \"role\")"), p.file("Note"));
            assertTrue(p.file("Note").contains("columnList = \"GRADE_CD\")"), p.file("Note"));
        }
    }

    @Test
    @DisplayName(
            "however the index spells it: gradeCode is the column another field names so, not the field called gradeCode")
    public void theOldNameSpelledAsAProperty() throws Exception {
        String model = ENUMS + "entity:\n  Note:\n"
                + "    meta: entity @expose(20) @Index(name=\"ix_grade\", columnList=\"SPELLED\")"
                + " @Index(name=\"ix_own\", columnList=\"sideCode\")\n    fields:\n"
                + "      noteId: long @id @sequence\n"
                + "      level: string(24) @column(gradeCode)\n"
                + "      gradeCode: UserRole @column(level)\n"
                + "      sideCode: UserRole @column(SIDECODE)\n";
        System.setProperty(DdlConfig.DATABASES, "h2");
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String spelled : new String[] {"gradeCode", "grade_code"}) {
                try (GeneratedProject p =
                        GeneratedProject.ok("layered", "java", mode, "", model.replace("SPELLED", spelled))) {
                    String ddl = p.named("schema-h2.sql");
                    assertTrue(ddl.contains("    grade_code VARCHAR(24)"), mode + "\n" + ddl);
                    assertTrue(ddl.contains("INDEX ix_grade ON note (grade_code)"), mode + spelled + "\n" + ddl);
                    assertTrue(ddl.contains("INDEX ix_own ON note (sidecode)"), mode + "\n" + ddl);
                }
            }
        }
    }

    @Test
    @DisplayName("an index on a field without a name of its own stays that field's, beside a value's part of the name")
    public void theNameOfAnotherField() throws Exception {
        String model = ENUMS + "entity:\n  Seat:\n    meta: entity @embeddable\n    fields:\n"
                + "      side: UserRole @column(SIDE_CD)\n      row: UserRole @column(ROW_CD)\n"
                + "  Back:\n    meta: entity @embeddable\n    fields:\n      row: UserRole\n"
                + "  Note:\n    meta: entity @expose(20) @Index(name=\"ix_side\", columnList=\"side\")"
                + " @Index(name=\"ix_row\", columnList=\"row\")\n    fields:\n"
                + "      noteId: long @id @sequence\n"
                + "      side: UserRole\n"
                + "      seat: Seat @Embedded\n"
                + "      back: Back @Embedded\n";
        System.setProperty(DdlConfig.DATABASES, "h2");
        for (String mode : new String[] {"jpa", "mybatis"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model)) {
                String ddl = p.named("schema-h2.sql");
                assertTrue(ddl.contains("INDEX ix_side ON note (side)"), mode + "\n" + ddl);
                assertTrue(ddl.contains("INDEX ix_row ON note (row)"), mode + "\n" + ddl);
            }
        }
    }

    @Test
    @DisplayName("the enumeration of a value object inside another: by its own name, or the field's behind a prefix")
    public void aValueInsideAValue() throws Exception {
        String model = ENUMS
                + String.join(
                        "\n",
                        "entity:",
                        "  Geo:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      kind: UserRole @column(KIND_CD)",
                        "  Addr:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      geo: Geo @Embedded",
                        "      pos: Geo @embedded(pos)",
                        "  Note:",
                        "    meta: entity @expose(20) @Index(name=\"ix_kind\", columnList=\"kind,pos_kind\")",
                        "    fields:",
                        "      noteId: long @id @sequence",
                        "      home: Addr @Embedded",
                        "");
        System.setProperty(DdlConfig.DATABASES, "h2");
        for (String language : new String[] {"java", "kotlin"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
                assertTrue(p.file("Note").contains("columnList = \"KIND_CD,pos_kind\""), p.file("Note"));
                String ddl = p.named("schema-h2.sql");
                assertTrue(ddl.contains("    kind_cd VARCHAR(10)") && ddl.contains("    pos_kind VARCHAR(10)"), ddl);
                assertTrue(ddl.contains("ON note (kind_cd, pos_kind)"), ddl);
            }
        }
    }

    @Test
    @DisplayName("mapping: xml says it in orm.xml")
    public void ormXmlReadsIt() throws Exception {
        try (GeneratedProject p = generated("hexagonal", "java", "jpa", "    mapping: xml\n")) {
            assertNamed(p, "orm.xml: ");
            String orm = p.named("orm.xml");
            for (String column : ENUM_COLUMNS.values()) {
                assertTrue(orm.contains("<column name=\"" + column + "\""), column + "\n" + orm);
            }
            assertTrue(orm.contains("<enumerated>STRING</enumerated>"), orm);
        }
    }

    @Test
    @DisplayName("MyBatis reads @db as it reads @column and @col, in the mapper XML and the DDL")
    public void myBatisReadsEveryAlias() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            for (String architecture : new String[] {"layered", "hexagonal"}) {
                String where = architecture + " " + language + ": ";
                try (GeneratedProject p = generated(architecture, language, "mybatis", "")) {
                    assertNamed(p, where);
                    String xml = p.named("MemberRepository.xml");
                    for (Map.Entry<String, String> en : ENUM_COLUMNS.entrySet()) {
                        String column = en.getValue().toLowerCase(Locale.ROOT);
                        assertTrue(
                                xml.contains("property=\"" + en.getKey() + "\" column=\"" + column + "\""),
                                where + en + "\n" + xml);
                    }
                    assertTrue(xml.contains("column=\"lvl_cd\""), where + xml);
                    assertTrue(xml.contains("column=\"zone_cd\"") && xml.contains("column=\"wk_zone\""), where + xml);
                    assertTrue(xml.contains("AND t.role_cd = #{"), where + xml);
                }
            }
        }
    }

    @Test
    @DisplayName("@jpa:Enumerated imports the type of its value")
    public void enumeratedIsImported() throws Exception {
        for (String said : new String[] {"STRING", "EnumType.STRING"}) {
            String model = ENUMS + "entity:\n  Note:\n    meta: entity @expose(20)\n    fields:\n"
                    + "      noteId: long @id @sequence\n      grade: Grade @jpa:Enumerated(" + said + ")\n";
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
                    String note = p.file("Note");
                    assertTrue(note.contains("@Enumerated(EnumType.STRING)"), note);
                    assertTrue(note.contains("import jakarta.persistence.EnumType"), note);
                }
            }
        }
    }

    @Test
    @DisplayName(
            "what is not an enumeration keeps its column: a type of the project's own takes the name too, a list of codes does not")
    public void otherTypes() throws Exception {
        String model = ENUMS + "entity:\n  Note:\n    meta: entity @expose(20)\n    fields:\n"
                + "      noteId: long @id @sequence\n"
                + "      extra: Map<String,Object> @columnDef('jsonb') @column(EXTRA_J)\n"
                + "      roles: List<UserRole> @column(ROLES_CD)\n"
                + "      roleAlone: UserRole @column(role_alone)\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String note = p.file("Note");
            assertTrue(note.contains("@Column(name = \"EXTRA_J\", columnDefinition = \"jsonb\")"), note);
            assertTrue(note.contains("@CollectionTable(name = \"note_roles\""), note);
            assertTrue(note.contains("@Column(name = \"code\", length = 10)"), note);
            assertFalse(note.contains("ROLES_CD"), note);
            assertTrue(note.contains("@Column(name = \"role_alone\", length = 10)"), note);
        }
    }

    @Test
    @DisplayName("what @column does not read is said, unless another word of the field says it")
    public void whatIsNotReadIsSaid() throws Exception {
        String model = "entity:\n  Note:\n    meta: entity @expose(20)\n    fields:\n"
                + "      noteId: long @id @sequence\n"
                + "      login: string(20) @col(unique=true)\n"
                + "      code: string @Column(name=\"CODE_X\", length=5, nullable=false)\n"
                + "      fine: string(5)! @column(name=FINE_X, length=5, nullable=false, unique=true) @unique\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", model)) {
            String said = " is not read - the word gives the column's name only; write ";
            assertTrue(p.log.contains("[crm] Note.login: @col(unique=true)" + said + "@unique"), p.log);
            assertTrue(p.log.contains("[crm] Note.code: @column(length=5)" + said + "string(5)"), p.log);
            assertTrue(p.log.contains("[crm] Note.code: @column(nullable=false)" + said + "! after the type"), p.log);
            assertFalse(p.log.contains("Note.fine"), p.log);
        }
    }

    @Test
    @DisplayName("a MongoDB document keeps the name @column gives, and schema.yml says it")
    public void mongoKeepsWhatItReads() throws Exception {
        String model = ENUMS + "entity:\n  Note:\n    meta: entity @expose(20)\n    fields:\n"
                + "      noteId: long @id @sequence\n"
                + "      role: UserRole @column(ROLE_CD)\n"
                + "      dbRole: UserRole @db(DB_ROLE_CD)\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mongo", "", model)) {
            String note = p.file("Note");
            assertTrue(note.contains("ROLE_CD"), note);
            assertFalse(note.contains("DB_ROLE_CD"), note);
            String schema = p.named("schema.yml");
            assertTrue(schema.contains("role: string(10) @Column(name = \"ROLE_CD\""), schema);
            assertTrue(schema.contains("dbRole: string(10) @Column(name = \"db_role\""), schema);
        }
    }
}
