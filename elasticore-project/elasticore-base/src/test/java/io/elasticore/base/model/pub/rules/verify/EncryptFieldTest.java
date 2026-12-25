package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.base.EncryptRules;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * An {@code @encrypt} field: the column kept encrypted by the runtime (a JPA converter, a MyBatis type handler), as
 * long as the ciphertext can be, and - searched by equality - a blind index beside it that the service writes and the
 * search compares. What the runtime does with the keys is FieldCryptoTest's; what a request sees, the samples'.
 */
public class EncryptFieldTest {

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  EnStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(3) @code",
            "    enum:",
            "      ACTIVE: ACT",
            "      CLOSED: CLS",
            "",
            "entity:",
            "  EnMember:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      name:     string(50)! @search(like)",
            "      phone:    string(20) @encrypt @s(eq)",
            "      email:    string(100) @encrypt @db(mail_addr) @search",
            "      memo:     text @encrypt",
            "      status:   EnStatus",
            "    states:",
            "      status:",
            "        initial: ACTIVE",
            "        close: ACTIVE -> CLOSED",
            "    commands:",
            "      close:",
            "        phone: string(20)",
            "");

    private static final String CALL = "entity.indexEncrypted();";

    private static final String METHOD = String.join(
            "\n",
            "\tpublic void indexEncrypted() {",
            "\t    this.setPhoneBidx(io.elasticore.springboot3.crypto.Bidx.of(this.getPhone()));",
            "\t    this.setEmailBidx(io.elasticore.springboot3.crypto.Bidx.of(this.getEmail()));",
            "\t}");

    private static final String CONVERT =
            "@jakarta.persistence.Convert(converter = io.elasticore.springboot3.crypto.EncryptConverter.class)";

    private static final List<File> projects = new ArrayList<File>();

    @AfterAll
    static void cleanUp() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        for (File project : projects) delete(project);
    }

    @Test
    public void theColumnHoldsTheCiphertextOfTheDeclaredLength() {
        // v1: + base64(12 + 4n + 16): a phone of 20 characters needs 147, an unsized string 1403.
        assertEquals(147, EncryptRules.columnLength(20));
        assertEquals(1403, EncryptRules.columnLength(255));
        assertEquals(47, EncryptRules.columnLength(1));
        for (int n = 1; n <= 300; n++) {
            int base64 = (12 + 4 * n + 16 + 2) / 3 * 4;
            assertEquals(base64 + "v1:".length(), EncryptRules.columnLength(n));
        }
    }

    @Test
    public void aLayeredJpaEntityKeepsTheColumnEncryptedAndIndexesTheSearchedOnes() throws Exception {
        String[] log = new String[1];
        File project = run("elcore-enc-layered", "layered", "java", "jpa", MODEL, false, 0, log);
        String entity = found(project, "EnMember.java");
        assertTrue(
                entity.contains("@Column(name = \"phone\", length = 147)\n\t" + CONVERT + "\n\tprivate String phone;"),
                entity);
        assertTrue(entity.contains("@Column(name = \"memo\", columnDefinition = \"TEXT\")\n\t" + CONVERT), entity);
        assertTrue(entity.contains("private String phoneBidx;"), entity);
        assertTrue(entity.contains("@Column(name = \"phone_bidx\", length = 22)"), entity);
        assertTrue(entity.contains("@Column(name = \"mail_addr_bidx\", length = 22)"), entity);
        assertFalse(entity.contains("memoBidx"), entity);
        assertTrue(entity.contains(METHOD), entity);
        assertEquals(3, occurrences(entity, CONVERT), entity);
        assertTrue(entity.contains("columnList = \"phone_bidx\""), entity);
        assertTrue(entity.contains("columnList = \"mail_addr_bidx\""), entity);

        // JPA writes the indexes when it writes the row: the listener, not the service.
        assertTrue(entity.contains("BlindIndexListener.class"), entity);
        assertTrue(entity.contains("import io.elasticore.springboot3.crypto.BlindIndexListener;"), entity);
        String core = found(project, "EnMemberCoreService.java");
        assertEquals(0, occurrences(core, "indexEncrypted"), core);

        // The index is the model's: no DTO carries it, and the DTO checks the declared length.
        String dto = found(project, "EnMemberDTO.java");
        assertFalse(dto.contains("Bidx"), dto);
        assertTrue(dto.contains("@Size(max=20)"), dto);
        String srch = found(project, "EnMemberSrchDTO.java");
        assertFalse(srch.contains("Bidx"), srch);
        assertTrue(srch.contains("private String phone;"), srch);

        // The search compares the indexes, never the encrypted column.
        String mapper = found(project, "EnforumMapper.java");
        assertTrue(
                mapper.contains("c.equal(r.get(\"phoneBidx\"),io.elasticore.springboot3.crypto.Bidx.of(phone))"),
                mapper);
        assertTrue(
                mapper.contains("c.equal(r.get(\"emailBidx\"),io.elasticore.springboot3.crypto.Bidx.of(email))"),
                mapper);
        assertFalse(mapper.contains("r.get(\"phone\")"), mapper);
        assertFalse(log[0].contains("unresolved type"), log[0]);

        // The DDL: the long column, the index column and its index.
        String ddl = read(new File(project, "src/main/resources/db/schema-postgresql.sql"));
        assertTrue(ddl.contains("phone VARCHAR(147)"), ddl);
        assertTrue(ddl.contains("phone_bidx VARCHAR(22)"), ddl);
        assertTrue(ddl.contains("mail_addr VARCHAR(" + EncryptRules.columnLength(100) + ")"), ddl);
        assertTrue(ddl.contains("CREATE INDEX ix_en_member_phone_bidx ON en_member (phone_bidx);"), ddl);

        // The schema description says the column the database has, not the declared length.
        String schema = read(new File(project, "src/main/resources/blueprint/schema.yml"));
        assertTrue(schema.contains("phone: string(20) @Column(name = \"phone\", length = 147)"), schema);
        assertTrue(schema.contains("memo: string @Column(name = \"memo\")"), schema);
        assertTrue(schema.contains("phoneBidx: string(22) @Column(name = \"phone_bidx\", length = 22)"), schema);
    }

    @Test
    public void kotlinWritesTheSameWay() throws Exception {
        File project = run("elcore-enc-kt", "layered", "kotlin", "jpa", MODEL, false, 0, new String[1]);
        String entity = found(project, "EnMember.kt");
        assertTrue(
                entity.contains(
                        "@jakarta.persistence.Convert(converter = io.elasticore.springboot3.crypto.EncryptConverter::class)"),
                entity);
        assertTrue(entity.contains("fun indexEncrypted() {"), entity);
        assertTrue(entity.contains("this.phoneBidx = io.elasticore.springboot3.crypto.Bidx.of(this.phone)\n"), entity);
        assertTrue(entity.contains("BlindIndexListener::class"), entity);
        String core = found(project, "EnMemberCoreService.kt");
        assertEquals(0, occurrences(core, "indexEncrypted"), core);
        String mapper = found(project, "EnforumMapper.kt");
        assertTrue(mapper.contains("io.elasticore.springboot3.crypto.Bidx.of(phone"), mapper);
        assertFalse(found(project, "EnMemberDTO.kt").contains("Bidx"), found(project, "EnMemberDTO.kt"));
    }

    @Test
    public void myBatisBindsTheColumnThroughTheHandlerAndSearchesTheIndex() throws Exception {
        String model = MODEL.substring(0, MODEL.indexOf("    states:"));
        for (String architecture : new String[] {"layered", "hexagonal"}) {
            File project = run(
                    "elcore-enc-mybatis-" + architecture,
                    architecture,
                    "java",
                    "mybatis",
                    model,
                    false,
                    0,
                    new String[1]);
            String core = found(project, "EnMemberCoreService.java");
            if ("layered".equals(architecture)) {
                // After beforeSave, just before the insert and in write(), which the updates call.
                assertEquals(2, occurrences(core, CALL), core);
                String save = section(core, "public EnMemberDTO save(EnMemberDTO dto) {");
                assertTrue(save.indexOf("beforeSave(entity, dto);") < save.indexOf(CALL), save);
                assertTrue(save.indexOf(CALL) < save.indexOf(".insert(entity)"), save);
                String write = section(core, "protected void write(EnMember entity) {");
                assertTrue(write.contains(CALL), write);
            } else {
                // The root's Lifecycle, which the repository adapter calls just before the statement.
                assertEquals(0, occurrences(core, "indexEncrypted"), core);
            }
            String xml = found(project, "EnMemberRepository.xml");
            assertTrue(xml.contains("typeHandler=io.elasticore.springboot3.crypto.EncryptTypeHandler"), xml);
            assertTrue(xml.contains("typeHandler=\"io.elasticore.springboot3.crypto.EncryptTypeHandler\""), xml);
            assertTrue(xml.contains("@io.elasticore.springboot3.crypto.Bidx@of(s.phone)"), xml);
            assertTrue(xml.contains("t.phone_bidx = #{"), xml);
            assertFalse(xml.contains("t.phone = #{"), xml);
            String entity = "layered".equals(architecture)
                    ? found(project, "EnMember.java")
                    : found(project, "EnMemberBase.java");
            assertTrue(entity.contains(METHOD), architecture + "\n" + entity);
            assertFalse(entity.contains("jakarta.persistence.Convert"), entity);
            assertFalse(entity.contains("BlindIndexListener.class"), entity);
            assertFalse(entity.contains("import io.elasticore.springboot3.crypto"), entity);
            if (!"layered".equals(architecture)) {
                assertTrue(entity.contains("public void beforeInsert() {\n\t    indexEncrypted();"), entity);
                assertTrue(entity.contains("public void beforeUpdate() {\n\t    indexEncrypted();"), entity);
            }
            String ddl = read(new File(project, "src/main/resources/db/schema-postgresql.sql"));
            assertTrue(ddl.contains("phone VARCHAR(147)"), ddl);
            assertTrue(ddl.contains("phone_bidx VARCHAR(22)"), ddl);
        }
    }

    /**
     * Issue 378: a sort by an encrypted value is refused as one by a property the entity does not have (400
     * no-such-property) - its column sorts by the ciphertext, not by the value. The search DTO's sortable list leaves
     * out the encrypted fields and their blind indexes, Java and Kotlin, JPA and MyBatis, every architecture.
     */
    @Test
    public void aSortByAnEncryptedValueIsNotListed() throws Exception {
        String model = MODEL.substring(0, MODEL.indexOf("    states:"));
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                    String at = mode + "-" + language + "-" + architecture;
                    File project =
                            run("elcore-enc-sort-" + at, architecture, language, mode, model, false, 0, new String[1]);
                    String srch = found(project, "EnMemberSrchDTO." + ("kotlin".equals(language) ? "kt" : "java"));
                    List<String> listed = sortable(srch);
                    java.util.Collections.sort(listed);
                    assertEquals(Arrays.asList("memberId", "name", "status"), listed, at + "\n" + srch);
                }
            }
        }
    }

    /** The properties a generated search DTO lists as sortable, Java or Kotlin. */
    private static List<String> sortable(String srch) {
        int from = srch.indexOf("SORTABLE_PROPERTIES =");
        String end = ")));";
        if (from < 0) {
            from = srch.indexOf("fun sortableProperties(): Set<String> = setOf(");
            end = ")";
            if (from >= 0) from = srch.indexOf('(', srch.indexOf("setOf", from)) + 1;
        }
        assertTrue(from >= 0, "no sortable list\n" + srch);
        String list = srch.substring(from, srch.indexOf(end, from));
        List<String> out = new ArrayList<String>();
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("\"([^\"]+)\"").matcher(list);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    public void aCommandThatSetsTheFieldIndexesItAfterItsMove() throws Exception {
        File project = run("elcore-enc-command", "hexagonal", "java", "jpa", MODEL, false, 0, new String[1]);
        String base = found(project, "EnMemberBase.java");
        assertTrue(base.contains(METHOD), base);
        // The command's move is followed by the row's write, which the listener indexes.
        assertTrue(
                found(project, "EnMember.java").contains("BlindIndexListener.class")
                        || base.contains("BlindIndexListener.class"),
                base);
        String core = found(project, "EnMemberCoreService.java");
        assertTrue(section(core, "public EnMemberDTO close(").contains("entity.close("), core);
        assertEquals(0, occurrences(core, "indexEncrypted"), core);
    }

    /**
     * By default the index is of the value trimmed (Bidx.of), so values that differ stay apart; @encrypt(digits) takes
     * it of the digits of a number (Bidx.ofDigits) - in the entity, in the JPA search and in the MyBatis one.
     */
    @Test
    public void digitsIsOptIn() throws Exception {
        String model = field("phone: string(20) @encrypt(digits) @search(EQ)\n      ssn: string(20) @encrypt @s(eq)");
        File project = run("elcore-enc-digits", "layered", "java", "jpa", model, false, 0, new String[1]);
        String entity = found(project, "EnMember.java");
        assertTrue(
                entity.contains("this.setPhoneBidx(io.elasticore.springboot3.crypto.Bidx.ofDigits(this.getPhone()));"),
                entity);
        assertTrue(
                entity.contains("this.setSsnBidx(io.elasticore.springboot3.crypto.Bidx.of(this.getSsn()));"), entity);
        String mapper = found(project, "EnforumMapper.java");
        assertTrue(
                mapper.contains("c.equal(r.get(\"phoneBidx\"),io.elasticore.springboot3.crypto.Bidx.ofDigits(phone))"),
                mapper);
        assertTrue(
                mapper.contains("c.equal(r.get(\"ssnBidx\"),io.elasticore.springboot3.crypto.Bidx.of(ssn))"), mapper);

        File mybatis = run("elcore-enc-digits-mb", "layered", "java", "mybatis", model, false, 0, new String[1]);
        String xml = found(mybatis, "EnMemberRepository.xml");
        assertTrue(xml.contains("@io.elasticore.springboot3.crypto.Bidx@ofDigits(s.phone)"), xml);
        assertTrue(xml.contains("@io.elasticore.springboot3.crypto.Bidx@of(s.ssn)"), xml);

        assertRefused(
                "elcore-enc-mode",
                field("phone: string(20) @encrypt(hash)"),
                "EnMember.phone: @encrypt(hash) - say @encrypt, or @encrypt(digits)");
    }

    private static final String POLICIES = String.join(
            "\n",
            "entity:",
            "  EnMember:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      name:     string(100)! @encrypt(policy=kms-pii)",
            "      phone:    string(20) @encrypt(digits, policy=phone, length=400) @s(eq)",
            "      tel:      string(20) @encrypt(policy=phone)",
            "      memo:     string(20) @encrypt",
            "");

    /**
     * Issue 378: a policy is a TextEncryptor bean of the application. A converter or a type handler knows no column,
     * so each policy is one small class of the domain, which its columns name; a field without one names the runtime's.
     */
    @Test
    public void aPolicyIsASmallClassItsColumnsName() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                    policies(mode, language, architecture);
                }
            }
        }
        // mapping: xml - the domain's classes name no JPA type, so the converter is on the persistence side.
        policies("jpa", "java", "hexagonal", "xml");
        policies("jpa", "kotlin", "hexagonal", "xml");
    }

    private static void policies(String mode, String language, String architecture, String... more) throws Exception {
        boolean xml = more.length > 0;
        String at = mode + "-" + language + "-" + architecture + (xml ? "-xml" : "");
        boolean kotlin = "kotlin".equals(language);
        boolean jpa = "jpa".equals(mode);
        String ext = kotlin ? ".kt" : ".java";
        String[] log = new String[1];
        File project = run("elcore-enc-policy-" + at, architecture, language, mode, POLICIES, false, 0, log, more);
        String kind = jpa ? "EncryptConverter" : "EncryptTypeHandler";
        String phone = found(project, "PhonePolicy" + kind + ext);
        assertTrue(
                phone.contains(kotlin ? "override fun policy(): String = \"phone\"\n" : "return \"phone\";\n"), phone);
        assertTrue(phone.contains("import io.elasticore.springboot3.crypto." + kind + (kotlin ? "\n" : ";\n")), phone);
        String pii = found(project, "KmsPiiPolicy" + kind + ext);
        assertTrue(pii.contains("\"kms-pii\""), pii);
        assertEquals(0, count(project, "Policy" + (jpa ? "EncryptTypeHandler" : "EncryptConverter") + ext), at);

        // Where the columns name them: the entity, the orm.xml, or the mapper.
        String named = xml
                ? found(project, "orm.xml")
                : jpa ? found(project, entityFile(project, ext)) : found(project, "EnMemberRepository.xml");
        String pkg = phone.substring("package ".length(), phone.indexOf('\n')).replace(";", "");
        String quoted = !jpa || xml ? "" : kotlin ? "::class" : ".class";
        int columns = jpa ? 1 : 3;
        assertEquals(2 * columns, occurrences(named, pkg + ".PhonePolicy" + kind + quoted), at + "\n" + named);
        assertEquals(columns, occurrences(named, pkg + ".KmsPiiPolicy" + kind + quoted), at + "\n" + named);
        assertEquals(
                columns, occurrences(named, "io.elasticore.springboot3.crypto." + kind + quoted), at + "\n" + named);
        if (xml) assertFalse(pkg.contains("domain"), pkg);

        // The digits beside the options are read, and the length stated is the column's.
        String entity = found(project, entityFile(project, ext));
        assertTrue(entity.contains("Bidx.ofDigits(this."), at + "\n" + entity);
        String ddl = read(new File(project, "src/main/resources/db/schema-postgresql.sql"));
        assertTrue(ddl.contains("phone VARCHAR(400)"), at + "\n" + ddl);
        assertTrue(ddl.contains("tel VARCHAR(147)"), at + "\n" + ddl);
        assertTrue(ddl.contains("name VARCHAR(575) NOT NULL"), at + "\n" + ddl);
        assertFalse(log[0].contains("was not read"), log[0]);
        if (jpa && !xml) assertTrue(named.contains("length = 400"), named);
        String schema = read(new File(project, "src/main/resources/blueprint/schema.yml"));
        assertTrue(schema.contains("phone: string(20) @Column(name = \"phone\", length = 400)"), schema);
        String dto = found(project, "EnMemberDTO" + ext);
        assertTrue(dto.contains("Size(max=20)"), dto);
        assertFalse(dto.contains("400"), dto);
    }

    /** The file whose class maps the columns: the entity, or the base its own class extends. */
    private static String entityFile(File project, String ext) throws IOException {
        return count(project, "EnMemberBase" + ext) == 1 ? "EnMemberBase" + ext : "EnMember" + ext;
    }

    private static final String CONTACT = String.join(
            "\n",
            "  EnContact:",
            "    meta: entity @embeddable",
            "    fields:",
            "      phone: string(20) @encrypt(digits, policy=tel, length=400)",
            "      email: string(100) @encrypt(policy=kms-pii)",
            "");

    private static final String ORDER = String.join(
            "\n",
            "  EnOrder:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      orderId:  long @id @sequence",
            "      buyer:    EnContact @Embedded",
            "      receiver: EnContact @embedded(rcv)",
            "");

    /**
     * The options hold for a value object's field wherever the value is embedded, the length in the column of
     * {@code @embedded(prefix)} too. Under JPA the value object's own class names the converter, beside it; a MyBatis
     * mapper binds the columns itself, so the handler is the embedding entity's domain's - also for a value object of
     * another domain.
     */
    @Test
    public void aValueObjectsPolicyAndLengthHoldWhereItIsEmbedded() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                    embedded(mode, language, architecture, false);
                }
                embedded(mode, language, "layered", true);
                embedded(mode, language, "hexagonal", true);
            }
        }
    }

    private static void embedded(String mode, String language, String architecture, boolean otherDomain)
            throws Exception {
        String at = mode + "-" + language + "-" + architecture + (otherDomain ? "-other" : "");
        boolean jpa = "jpa".equals(mode);
        String ext = "kotlin".equals(language) ? ".kt" : ".java";
        String[] log = new String[1];
        File project = run(
                "elcore-enc-embedded-" + at,
                architecture,
                language,
                mode,
                "entity:\n" + (otherDomain ? "" : CONTACT) + ORDER,
                false,
                0,
                log,
                otherDomain ? new String[] {"shared:entity:\n" + CONTACT} : new String[0]);
        // One class for each policy: found() refuses a second one in the other domain.
        String kind = jpa ? "EncryptConverter" : "EncryptTypeHandler";
        String tel = packageOf(found(project, "TelPolicy" + kind + ext));
        assertEquals(tel, packageOf(found(project, "KmsPiiPolicy" + kind + ext)), at);
        String contact = found(project, "EnContact" + ext);
        if (jpa) {
            assertEquals(packageOf(contact), tel, at);
            assertTrue(contact.contains("Column(name = \"phone\", length = 400)"), at + "\n" + contact);
            assertTrue(contact.contains(tel + ".TelPolicyEncryptConverter"), at + "\n" + contact);
            assertTrue(contact.contains(tel + ".KmsPiiPolicyEncryptConverter"), at + "\n" + contact);
            String order =
                    found(project, count(project, "EnOrderBase" + ext) == 1 ? "EnOrderBase" + ext : "EnOrder" + ext);
            assertTrue(order.contains("Column(name = \"rcv_phone\", length = 400))"), at + "\n" + order);
            assertTrue(order.contains("Column(name = \"rcv_email\", length = 575))"), at + "\n" + order);
        } else {
            assertTrue(tel.startsWith("io.acme.enforum."), at + " " + tel);
            String xml = found(project, "EnOrderRepository.xml");
            // The result map, the insert and the update, for the buyer and for the receiver.
            assertEquals(6, occurrences(xml, tel + ".TelPolicyEncryptTypeHandler"), at + "\n" + xml);
            assertEquals(6, occurrences(xml, tel + ".KmsPiiPolicyEncryptTypeHandler"), at + "\n" + xml);
        }
        String ddl = read(new File(project, "src/main/resources/db/schema-postgresql.sql"));
        for (String column : new String[] {"    phone", "    rcv_phone"}) {
            assertTrue(ddl.contains(column + " VARCHAR(400)"), at + column + "\n" + ddl);
        }
        for (String column : new String[] {"    email", "    rcv_email"}) {
            assertTrue(ddl.contains(column + " VARCHAR(575)"), at + column + "\n" + ddl);
        }
        assertFalse(log[0].contains("was not read"), log[0]);
    }

    private static String packageOf(String source) {
        int from = source.indexOf("package ") + "package ".length();
        return source.substring(from, source.indexOf('\n', from))
                .replace(";", "")
                .trim();
    }

    @Test
    public void theClassOfAPolicyInFull() {
        assertEquals(
                String.join(
                        "\n",
                        "package io.acme.domain;",
                        "",
                        "import io.elasticore.springboot3.crypto.EncryptConverter;",
                        "import jakarta.persistence.Converter;",
                        "",
                        "/**",
                        " * The columns of @encrypt(policy=name): written and read by the TextEncryptor bean",
                        " * named \"name\".",
                        " *",
                        " * Generated by ElastiCORE. Do not edit outside the ElastiCORE guidelines.",
                        " */",
                        "@Converter",
                        "public class NamePolicyEncryptConverter extends EncryptConverter {",
                        "",
                        "    @Override",
                        "    protected String policy() {",
                        "        return \"name\";",
                        "    }",
                        "}",
                        ""),
                EncryptRules.policySource("io.acme.domain.NamePolicyEncryptConverter", "name", false));
        assertEquals(
                String.join(
                        "\n",
                        "package io.acme.out",
                        "",
                        "import io.elasticore.springboot3.crypto.EncryptTypeHandler",
                        "import org.apache.ibatis.type.MappedTypes",
                        "",
                        "/**",
                        " * The columns of @encrypt(policy=name): written and read by the TextEncryptor bean",
                        " * named \"name\".",
                        " *",
                        " * Mapped to its own type, which no field has: a scan for type handlers",
                        " * (mybatis.type-handlers-package) would otherwise bind every text with it.",
                        " *",
                        " * Generated by ElastiCORE. Do not edit outside the ElastiCORE guidelines.",
                        " */",
                        "@MappedTypes(NamePolicyEncryptTypeHandler::class)",
                        "class NamePolicyEncryptTypeHandler : EncryptTypeHandler() {",
                        "",
                        "    override fun policy(): String = \"name\"",
                        "}",
                        ""),
                EncryptRules.policySource("io.acme.out.NamePolicyEncryptTypeHandler", "name", true));
        assertEquals("CompanyCipherPolicy", EncryptRules.policyClass("companyCipher"));
        assertEquals("KmsPii2Policy", EncryptRules.policyClass("kms.pii_2"));
    }

    @Test
    public void anOptionThatCannotBeStopsTheBuild() throws Exception {
        String options = "policy=<bean> and length=<column> are its options";
        assertRefused(
                "elcore-enc-typo",
                field("phone: string(20) @encrypt(polcy=name)"),
                "EnMember.phone: @encrypt(polcy=name) - say @encrypt, or @encrypt(digits)");
        assertRefused("elcore-enc-word", field("phone: string(20) @encrypt(digit, policy=name)"), options);
        assertRefused("elcore-enc-empty", field("phone: string(20) @encrypt(policy=)"), options);
        assertRefused(
                "elcore-enc-bean",
                field("phone: string(20) @encrypt(policy=\"1 st\")"),
                "EnMember.phone: @encrypt(policy=1 st) - a policy is the name of a TextEncryptor bean");
        for (String length : new String[] {"0", "-1", "long", "4e2"}) {
            assertRefused(
                    "elcore-enc-length",
                    field("phone: string(20) @encrypt(length=" + length + ")"),
                    "EnMember.phone: @encrypt(length=" + length + ") - the length of the column is a whole number");
        }
        assertRefused(
                "elcore-enc-text",
                field("memo: text @encrypt(length=4000)"),
                "EnMember.memo: @encrypt(length=4000) - a text field's column has no length; drop it");
        assertRefused(
                "elcore-enc-clash",
                field("phone: string(20) @encrypt(policy=kms-pii)\n      tel: string(20) @encrypt(policy=kmsPii)"),
                "EnMember.tel: @encrypt(policy=kmsPii) and @encrypt(policy=kms-pii) are written as one class");
        // A value object's as well.
        assertRefused(
                "elcore-enc-clash-value",
                field("phone: string(20) @encrypt(policy=kms-pii)") + CONTACT.replace("kms-pii", "kms.pii"),
                "EnContact.email: @encrypt(policy=kms.pii) and @encrypt(policy=kms-pii) are written as one class");
    }

    /** A word is a part of the text: words over an encrypted column find nothing, so they are refused, in any mode. */
    @Test
    public void wordsOverTheEntitysOwnEncryptedFieldAreRefused() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnPerson:",
                "    meta: entity @abstract",
                "    fields:",
                "      mobile: string(20) @encrypt",
                "  EnMember:",
                "    meta: entity @root @expose(20) @extend(EnPerson)",
                "    fields:",
                "      memberNo: long @id @sequence",
                "      phone:    string(20) @encrypt @s(eq)",
                "      ssn:      string(20) @encrypt",
                "      memo:     string(50)",
                "dto:",
                "  EnMemberFind:",
                "    meta: dto @searchable(entity=EnMember, pageSize=20)",
                "    fields:",
                "      keyword: \"string(50) @search(words: WORDS)\"",
                "");
        String[] log = new String[1];
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String field : new String[] {"phone", "ssn", "mobile", "phoneBidx"}) {
                for (String words : new String[] {"memo, " + field, field}) {
                    run("elcore-enc-own-words", "layered", "java", mode, model.replace("WORDS", words), false, 1, log);
                    assertTrue(
                            log[0].contains("EnMemberFind.keyword: @search(words:...) looks in " + field
                                    + ", which is encrypted"),
                            mode + " " + words + "\n" + log[0]);
                }
            }
            run("elcore-enc-own-words", "layered", "java", mode, model.replace("WORDS", "memo"), false, 0, log);
            assertFalse(log[0].contains("which is encrypted"), log[0]);
        }
        // Said on the entity's own field, whose search DTO is derived.
        String derived = model.replaceAll("(?s)dto:.*", "")
                .replace("memo:     string(50)", "memo:     \"string(50) @search(words: memo, ssn)\"");
        run("elcore-enc-own-words", "layered", "kotlin", "jpa", derived, false, 1, log);
        assertTrue(log[0].contains(".memo: @search(words:...) looks in ssn, which is encrypted"), log[0]);
    }

    /** A search through a relation compares the related column, never its index: refused, by @ref and by words. */
    @Test
    public void aSearchThroughARelationToAnEncryptedFieldIsRefused() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnCustomer:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      customerId: long @id @sequence",
                "      phone:      string(20) @encrypt @s(eq)",
                "  EnOrder:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      orderId:  long @id @sequence",
                "      customer: EnCustomer @ManyToOne",
                "      memo:     \"string(50) @search(words: memo, customer.phone)\"",
                "dto:",
                "  EnOrderFind:",
                "    meta: dto @searchable(entity=EnOrder)",
                "    fields:",
                "      phone: string @ref(customer.phone) @search(eq)",
                "");
        String[] log = new String[1];
        run("elcore-enc-relation", "layered", "java", "jpa", model, false, 1, log);
        assertTrue(
                log[0].contains("EnOrderFind.phone: the search through customer.phone reaches EnCustomer.phone,"
                        + " which is encrypted"),
                log[0]);
        assertTrue(
                log[0].contains(
                        ".memo: the search through customer.phone reaches EnCustomer.phone, which is" + " encrypted"),
                log[0]);
        run("elcore-enc-relation-mb", "layered", "java", "mybatis", model, false, 1, log);
        assertTrue(
                log[0].contains("EnOrderFind.phone: the search through customer.phone reaches EnCustomer.phone"),
                log[0]);
    }

    /** A plain @abstract parent's searched encrypted field: its index is on the table of what extends it. */
    @Test
    public void anInheritedIndexIsOnTheChildsTable() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnPerson:",
                "    meta: entity @abstract",
                "    fields:",
                "      phone: string(20) @encrypt @s(eq)",
                "  EnShopper:",
                "    meta: entity @root @expose(20) @extend(EnPerson)",
                "    fields:",
                "      shopperId: long @id @sequence",
                "");
        File project = run("elcore-enc-inherit", "layered", "java", "jpa", model, false, 0, new String[1]);
        String ddl = read(new File(project, "src/main/resources/db/schema-postgresql.sql"));
        assertTrue(ddl.contains("phone_bidx VARCHAR(22)"), ddl);
        assertTrue(ddl.contains("ON en_shopper (phone_bidx);"), ddl);
        assertTrue(
                found(project, "EnShopper.java").contains("columnList = \"phone_bidx\""),
                found(project, "EnShopper.java"));
        assertFalse(found(project, "EnPerson.java").contains("indexes"), found(project, "EnPerson.java"));
    }

    @Test
    public void theTypeScriptClientDoesNotSeeTheIndex() throws Exception {
        File project = run("elcore-enc-ts", "layered", "typescript", "jpa", MODEL, false, 0, new String[1]);
        String ts = found(project, "EnMemberDTO.ts");
        assertTrue(ts.contains("phone"), ts);
        assertFalse(ts.contains("Bidx"), ts);
    }

    @Test
    public void aModelWithoutEncryptIsWrittenAsBefore() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnNote:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      noteId: long @id @sequence",
                "      phone:  string(20) @search(eq)",
                "");
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            File project = run("elcore-enc-none-" + mode, "layered", "java", mode, model, false, 0, new String[1]);
            String core = found(project, "EnNoteCoreService.java");
            assertFalse(core.contains("indexEncrypted"), core);
            assertEquals(0, occurrences(core, "\n\n        beforeSave(entity, dto);"), core);
            assertFalse(core.contains("${"), core);
            assertFalse(core.matches("(?s).*\n[ \t]*\n[ \t]*(repository|cmdRepository)\\.(insert|update)\\(.*"), core);
            String entity = found(project, "EnNote.java");
            assertFalse(entity.contains("Bidx"), entity);
            assertFalse(entity.contains("crypto"), entity);
            assertEquals(0, count(new File(project, "src/main/java"), "EncryptConverter.java"));
            assertEquals(0, count(new File(project, "src/main/java"), "EncryptTypeHandler.java"));
        }
    }

    @Test
    public void whatAnEncryptedColumnCannotDoStopsTheBuild() throws Exception {
        String like = "an encrypted column is searched by equality only (@search(eq))";
        for (String condition : new String[] {"like", "%_%", "_%", "%_", "%__%", "__=", ">=", "between", "in", "!="}) {
            assertRefused(
                    "elcore-enc-" + Math.abs(condition.hashCode()),
                    field("phone: string(20) @encrypt @search(" + condition + ")"),
                    "EnMember.phone: @search(" + condition + ") - " + like);
        }
        // The condition is the part before a property name.
        assertRefused(
                "elcore-enc-named",
                field("phone: string(20) @encrypt @search(like, tel)"),
                "EnMember.phone: @search(like) - " + like);
        assertRefused("elcore-enc-words", field("phone: \"string(20) @encrypt @search(words: phone)\""), like);
        assertRefused(
                "elcore-enc-long",
                field("age: long @encrypt"),
                "EnMember.age: @encrypt is for a string field (phone: string(20) @encrypt)");
        assertRefused(
                "elcore-enc-list",
                field("tags: List<String> @encrypt"),
                "EnMember.tags: @encrypt is for a string field");
        assertRefused(
                "elcore-enc-unique",
                field("phone: string(20) @encrypt @unique"),
                "EnMember.phone: @unique on an encrypted column holds nothing back");
        assertRefused(
                "elcore-enc-key",
                field("code: string(20) @pk @encrypt"),
                "EnMember.code: a key is not encrypted: it is compared and joined by its value");
        assertRefused(
                "elcore-enc-formula",
                field("label: string(20) @encrypt @formula(upper(title))"),
                "EnMember.label: a @formula is computed by the database, not stored - nothing to encrypt");
        assertRefused(
                "elcore-enc-taken",
                field("phone: string(20) @encrypt @search(eq)\n      phoneBidx: string(22)"),
                "EnMember.phone: its blind index is the field phoneBidx, and EnMember already has one of that name");
    }

    /** Three frames: the first and the last keep an index, the entity below keeps one of its own or none. */
    private static final String FRAMES = String.join(
            "\n",
            "entity:",
            "  EnPerson:",
            "    meta: entity @abstract",
            "    fields:",
            "      phone: string(20) @encrypt @s(eq)",
            "  EnNamed:",
            "    meta: entity @abstract @extend(EnPerson)",
            "    fields:",
            "      name: string(20)",
            "  EnVip:",
            "    meta: entity @abstract @extend(EnNamed)",
            "    fields:",
            "      card: string(20) @encrypt(digits) @s(eq)",
            "  EnGuest:",
            "    meta: entity @root @editable @expose(20) @extend(EnNamed)",
            "    fields:",
            "      guestId: long @id @sequence",
            "  EnPatron:",
            "    meta: entity @root @editable @expose(20) @extend(EnVip)",
            "    fields:",
            "      patronId: long @id @sequence",
            "      tel: string(20) @encrypt @s(eq)",
            "");

    /**
     * Kotlin writes a parent's method again only as an override: the class that inherits a searched encrypted field
     * has none of its own, and one with a field of its own beside it calls the parent's first.
     */
    @Test
    public void kotlinIndexesAnInheritedFieldInItsOwnClass() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                String at = mode + "-" + architecture;
                File project =
                        run("elcore-enc-frames-" + at, architecture, "kotlin", mode, FRAMES, false, 0, new String[1]);
                String person = found(project, "EnPerson.kt");
                assertTrue(
                        section(person, "    open fun indexEncrypted() {")
                                .contains("this.phoneBidx = io.elasticore.springboot3.crypto.Bidx.of(this.phone)"),
                        at + "\n" + person);
                assertEquals(0, occurrences(found(project, "EnNamed.kt"), "fun indexEncrypted"), at);
                assertEquals(0, occurrences(found(project, "EnGuest.kt"), "fun indexEncrypted"), at);
                for (String[] own : new String[][] {
                    {"EnVip", "this.cardBidx = io.elasticore.springboot3.crypto.Bidx.ofDigits(this.card)"},
                    {"EnPatron", "this.telBidx = io.elasticore.springboot3.crypto.Bidx.of(this.tel)"}
                }) {
                    String text = found(project, own[0] + ".kt");
                    String method = section(text, "    override fun indexEncrypted() {");
                    assertTrue(method.contains("super.indexEncrypted()"), at + "\n" + text);
                    assertTrue(method.contains(own[1]), at + "\n" + text);
                    assertEquals(1, occurrences(method, "Bidx."), at + "\n" + text);
                }
                // The row's write asks for it wherever the field is declared.
                if ("mybatis".equals(mode) && "layered".equals(architecture)) {
                    String core = found(project, "EnGuestCoreService.kt");
                    assertEquals(2, occurrences(core, "entity.indexEncrypted()"), core);
                }
            }
        }
    }

    /** In Java each class writes every index it has: an override needs no word there. */
    @Test
    public void javaIndexesEveryFieldInTheEntity() throws Exception {
        File project = run("elcore-enc-frames-java", "layered", "java", "jpa", FRAMES, false, 0, new String[1]);
        String patron = section(found(project, "EnPatron.java"), "public void indexEncrypted() {");
        assertEquals(3, occurrences(patron, "Bidx.of"), patron);
        assertFalse(patron.contains("super."), patron);
    }

    /** An @dto member's fields are searched by the loader's word, not the model's: kept encrypted, with no index. */
    @Test
    public void anAggregateMembersFieldIsEncryptedWithoutASearch() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnShelf:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      shelfId: long @id @sequence",
                "      books: List<EnBook> @OneToMany(mappedBy=\"shelf\") @dtype(List<EnBookDTO>)",
                "  EnBook:",
                "    meta: entity @aggregate(EnShelf) @dto",
                "    fields:",
                "      bookId: long @id @sequence",
                "      shelf: EnShelf @ManyToOne",
                "      title: string(50)",
                "      tel: string(20) @encrypt%s",
                "");
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                String ext = "kotlin".equals(language) ? ".kt" : ".java";
                String at = mode + "-" + language;
                String[] log = new String[1];
                File project = run(
                        "elcore-enc-dto-member-" + at,
                        "layered",
                        language,
                        mode,
                        String.format(model, ""),
                        false,
                        0,
                        log);
                assertFalse(log[0].contains("EnBook.tel"), log[0]);
                assertTrue(filesNaming(project, "telBidx").isEmpty(), at + filesNaming(project, "telBidx"));
                // Its search DTO has the plain field and not the encrypted one, which nothing could find.
                String srch = found(project, "EnBookSrchDTO" + ext);
                assertTrue(srch.contains("title"), at + "\n" + srch);
                assertFalse(srch.contains("tel"), at + "\n" + srch);
                assertTrue(found(project, "EnBookDTO" + ext).contains("tel"), at);
            }
        }
        // A search the model says still stops the build, and names where to put it.
        for (String said : new String[] {" @s(eq)", " @search"}) {
            assertRefused(
                    "elcore-enc-dto-member-said",
                    String.format(model, said),
                    "EnBook.tel: an encrypted field searched by equality keeps a blind index written with its row, and"
                            + " EnBook is saved through EnShelf");
        }
    }

    @Test
    public void aMemberOrAValueObjectIsRefusedWhereTheServiceCannotIndex() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnMember:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      memberId: long @id @sequence",
                "  EnCard:",
                "    meta: entity @aggregate(EnMember)",
                "    fields:",
                "      cardId: long @id @sequence",
                "      number: string(20) @encrypt @search(eq)",
                "      holder: string(20) @encrypt",
                "  EnAddress:",
                "    meta: entity @embeddable",
                "    fields:",
                "      street: string(50) @encrypt",
                "      zip: string(10) @encrypt @s(eq)",
                "");
        String[] log = new String[1];
        run("elcore-enc-member", "layered", "java", "jpa", model, false, 1, log);
        assertTrue(
                log[0].contains("EnCard.number: an encrypted field searched by equality keeps a blind index written"
                        + " with its row, and EnCard is saved through EnMember"),
                log[0]);
        assertFalse(log[0].contains("EnCard.holder:"), log[0]);
        // A value object's encrypted field is kept encrypted; searched, it has no index to be found by yet.
        assertFalse(log[0].contains("EnAddress.street:"), log[0]);
        assertTrue(
                log[0].contains(
                        "EnAddress.zip: a search (@s(eq)) of an encrypted field of a value object is not written"
                                + " yet - its blind index is written with an entity's row only - do not search it, or put"
                                + " the searched field on the entity"),
                log[0]);
    }

    @Test
    public void aDeclaredSearchOfAnEncryptedFieldIsByItsIndexOrRefused() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnMember:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      memberId: long @id @sequence",
                "      phone:    string(20) @encrypt",
                "dto:",
                "  EnMemberFind:",
                "    meta: dto @searchable(entity=EnMember)",
                "    fields:",
                "      phone: string @search(like)",
                "");
        String[] log = new String[1];
        run("elcore-enc-declared", "layered", "java", "jpa", model, false, 1, log);
        assertTrue(
                log[0].contains("EnMemberFind.phone: @search(like) on phone, which is encrypted - an encrypted"
                        + " column is searched by equality only (@search(eq))"),
                log[0]);

        // By equality it is the blind index - there is none without the entity's own @search(eq).
        String eq = model.replace("phone: string @search(like)", "phone: string @search(eq)");
        run("elcore-enc-declared-eq", "layered", "java", "jpa", eq, false, 1, log);
        assertTrue(
                log[0].contains("EnMemberFind.phone: phone is encrypted and has no blind index to search by - mark"
                        + " it @search(eq) on the entity"),
                log[0]);
        String indexed = eq.replace("phone:    string(20) @encrypt", "phone:    string(20) @encrypt @search(eq)");
        File project = run("elcore-enc-declared-ok", "layered", "java", "jpa", indexed, false, 0, log);
        String mapper = found(project, "EnforumMapper.java");
        assertEquals(
                2,
                occurrences(mapper, "c.equal(r.get(\"phoneBidx\"),io.elasticore.springboot3.crypto.Bidx.of("),
                mapper);
        assertFalse(mapper.contains("r.get(\"phone\")"), mapper);

        // MyBatis says the same.
        run("elcore-enc-declared-mybatis", "layered", "java", "mybatis", model, false, 1, log);
        assertTrue(
                log[0].contains("EnMemberFind.phone: phone is encrypted, and an encrypted column is searched by"
                        + " equality only"),
                log[0]);
    }

    @Test
    public void mongoAndTheTwoXCompatibleOutputStopTheBuild() throws Exception {
        String model = MODEL.substring(0, MODEL.indexOf("    states:"));
        String[] log = new String[1];
        run("elcore-enc-mongo", "layered", "java", "mongo", model, false, 1, log);
        assertTrue(log[0].contains("EnMember.phone: @encrypt is not written for mode: mongodb yet"), log[0]);
        run("elcore-enc-v2", "layered", "java", "jpa", model, true, 1, log);
        assertTrue(
                log[0].contains("EnMember.phone: an @encrypt field is kept encrypted by the 3.0 code; the"
                        + " 2.x-compatible output would store it as sent"),
                log[0]);
    }

    // ---- a value object's encrypted field (issue 554, step 1) -------------------------------------------------

    /** A value object with two encrypted fields of different lengths and a plain one, embedded twice. */
    private static final String VALUE_MODEL = String.join(
            "\n",
            "entity:",
            "  EnContact:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      phone: string(20) @encrypt(digits)",
            "      email: string(100) @encrypt",
            "      city:  string(30)",
            "  EnOrder:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      orderId:  long @id @sequence",
            "      buyer:    EnContact @Embedded",
            "      receiver: EnContact @embedded(rcv)",
            "");

    private static final String HANDLER = "typeHandler=io.elasticore.springboot3.crypto.EncryptTypeHandler";

    /**
     * An encrypted field of a value object is kept encrypted like an entity's own, under both of its embeddings, in
     * every mode an entity's is: the converter or the type handler, the column as long as the ciphertext - also under
     * the prefix of {@code @embedded(rcv)} - and no blind index, since nothing searches it. The value object's own
     * search DTO leaves the field out, and so does the sort of the entity that embeds it.
     */
    @Test
    public void aValueObjectsEncryptedFieldsAreKeptEncryptedWithoutAnIndex() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                    String at = mode + "-" + language + "-" + architecture;
                    boolean kotlin = "kotlin".equals(language);
                    String ext = kotlin ? ".kt" : ".java";
                    File project = run(
                            "elcore-enc-vo-" + at, architecture, language, mode, VALUE_MODEL, false, 0, new String[1]);
                    String contact = found(project, "EnContact" + ext);
                    String order = foundOne(project, "EnOrderBase" + ext, "EnOrder" + ext);

                    if ("jpa".equals(mode)) {
                        String convert = kotlin ? "EncryptConverter::class)" : "EncryptConverter.class)";
                        assertEquals(2, occurrences(contact, convert), at + "\n" + contact);
                        assertTrue(contact.contains("@Column(name = \"phone\", length = 147)"), at + "\n" + contact);
                        assertTrue(contact.contains("@Column(name = \"email\", length = 575)"), at + "\n" + contact);
                        assertTrue(contact.contains("@Column(name = \"city\", length = 30)"), at + "\n" + contact);
                        // The prefixed value: the column's name as before, and the length of the ciphertext - an
                        // override replaces the field's @Column, and Hibernate's 255 would cut a longer one.
                        String at_ = kotlin ? "" : "@";
                        assertTrue(
                                order.contains("AttributeOverride(name = \"phone\", column = " + at_
                                        + "Column(name = \"rcv_phone\", length = 147))"),
                                at + "\n" + order);
                        assertTrue(
                                order.contains("AttributeOverride(name = \"email\", column = " + at_
                                        + "Column(name = \"rcv_email\", length = 575))"),
                                at + "\n" + order);
                        assertTrue(
                                order.contains("AttributeOverride(name = \"city\", column = " + at_
                                        + "Column(name = \"rcv_city\", length = 30))"),
                                at + "\n" + order);
                        String mapper = found(project, "EnforumMapper" + ext);
                        assertFalse(mapper.contains("get(\"phone\")"), at + "\n" + mapper);
                        assertFalse(mapper.contains("get(\"email\")"), at + "\n" + mapper);
                        assertFalse(mapper.contains("Bidx"), at + "\n" + mapper);
                    } else {
                        assertFalse(contact.contains("Convert"), at + "\n" + contact);
                        String xml = found(project, "EnOrderRepository.xml");
                        for (String part : new String[] {"phone", "email"}) {
                            for (String holder : new String[] {"buyer", "receiver"}) {
                                String column = ("buyer".equals(holder) ? "" : "rcv_") + part;
                                assertTrue(xml.contains("#{" + holder + "." + part + "," + HANDLER), at + "\n" + xml);
                                assertTrue(
                                        xml.contains("<result property=\"" + part + "\" column=\"" + column + "\" "
                                                + HANDLER.replace("=", "=\"") + "\"/>"),
                                        at + "\n" + xml);
                                assertTrue(
                                        xml.contains(column + " = #{" + holder + "." + part + "," + HANDLER),
                                        at + "\n" + xml);
                                // A condition on the encrypted column would find nothing.
                                assertFalse(xml.contains("t." + column + " = #{"), at + "\n" + xml);
                            }
                        }
                    }

                    // The DDL: the length of the ciphertext in both embeddings, the plain one as declared.
                    String ddl = read(new File(project, "src/main/resources/db/schema-postgresql.sql"));
                    for (String column : new String[] {"", "rcv_"}) {
                        assertTrue(ddl.contains(column + "phone VARCHAR(147)"), at + "\n" + ddl);
                        assertTrue(
                                ddl.contains(column + "email VARCHAR(" + EncryptRules.columnLength(100) + ")"),
                                at + "\n" + ddl);
                        assertTrue(ddl.contains(column + "city VARCHAR(30)"), at + "\n" + ddl);
                    }
                    String schema = read(new File(project, "src/main/resources/blueprint/schema.yml"));
                    assertTrue(
                            schema.contains("phone: string(20) @Column(name = \"phone\", length = 147)"),
                            at + "\n" + schema);

                    // Nothing searches it, so there is no index: in no file the run wrote, nor the DDL.
                    assertEquals(new ArrayList<String>(), filesNaming(project, "bidx"), at);
                    assertEquals(new ArrayList<String>(), filesNaming(project, "indexEncrypted"), at);

                    // The value object's own search DTO has no field that would be ignored, and no sort names one.
                    String srch = found(project, "EnContactSrchDTO" + ext);
                    assertFalse(srch.contains("phone"), at + "\n" + srch);
                    assertFalse(srch.contains("email"), at + "\n" + srch);
                    assertTrue(srch.contains("city"), at + "\n" + srch);
                    List<String> listed = sortable(found(project, "EnOrderSrchDTO" + ext));
                    java.util.Collections.sort(listed);
                    assertEquals(
                            "jpa".equals(mode) && "layered".equals(architecture)
                                    ? Arrays.asList("orderId")
                                    : Arrays.asList("buyer.city", "orderId", "receiver.city"),
                            listed,
                            at);
                }
            }
        }
    }

    @Test
    public void theTypeScriptClientOfAValueObjectHasNoSearchOfItsEncryptedFields() throws Exception {
        File project = run("elcore-enc-vo-ts", "layered", "typescript", "jpa", VALUE_MODEL, false, 0, new String[1]);
        String search = found(project, "EnContactSrchDTO.ts");
        assertFalse(search.contains("phone"), search);
        assertFalse(search.contains("email"), search);
        assertTrue(search.contains("city?: string;"), search);
        String dto = found(project, "EnContactDTO.ts");
        assertTrue(dto.contains("phone?: string;"), dto);
        assertTrue(dto.contains("email?: string;"), dto);
        assertEquals(new ArrayList<String>(), filesNaming(project, "bidx"));
    }

    /** The migration writes the columns as long as the ciphertext, the Ossie model neither them nor an index. */
    @Test
    public void theMigrationHasTheLongColumnsAndTheOssieModelLeavesThemOut() throws Exception {
        File project = run(
                "elcore-enc-vo-migration",
                "hexagonal",
                "java",
                "jpa",
                VALUE_MODEL,
                false,
                0,
                new String[1],
                new String[] {"migration"});
        File[] migrations = new File(project, "src/main/resources/db/migration/postgresql").listFiles();
        assertEquals(1, migrations.length, Arrays.toString(migrations));
        String migration = read(migrations[0]);
        for (String column : new String[] {"", "rcv_"}) {
            assertTrue(migration.contains(column + "phone VARCHAR(147)"), migration);
            assertTrue(migration.contains(column + "email VARCHAR(575)"), migration);
            assertTrue(migration.contains(column + "city VARCHAR(30)"), migration);
        }
        assertFalse(migration.toLowerCase(java.util.Locale.ROOT).contains("bidx"), migration);

        File export = run(
                "elcore-enc-vo-ossie", "hexagonal", "java", "jpa", VALUE_MODEL, false, 0, new String[1], new String[] {
                    "ossie"
                });
        String ossie = read(new File(export, "src/main/resources/blueprint/semantic_model.yml"));
        for (String column : new String[] {"phone", "email", "rcv_phone", "rcv_email"}) {
            assertFalse(ossie.contains("name: " + column + "\n"), column + "\n" + ossie);
        }
        assertTrue(ossie.contains("name: city\n"), ossie);
        assertTrue(ossie.contains("name: rcv_city\n"), ossie);
        assertFalse(ossie.toLowerCase(java.util.Locale.ROOT).contains("bidx"), ossie);
    }

    /**
     * Under {@code @embedded(prefix)} an override replaces the field's own column, so it says what that one says: an
     * encrypted field's length is the ciphertext's, a long text's the definition, any other field's what it declares.
     */
    @Test
    public void anEncryptedFieldsOverrideIsAsLongAsTheCiphertext() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnContact:",
                "    meta: entity @embeddable",
                "    fields:",
                "      phone: string(20) @encrypt",
                "      note:  text @encrypt",
                "      memo:  text @encrypt @columndef(MEDIUMTEXT)",
                "      label: string(40) @db(lbl)",
                "      city:  string(30)",
                "      text:  text",
                "  EnOrder:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      orderId:  long @id @sequence",
                "      receiver: EnContact @embedded(rcv)",
                "");
        for (String architecture : new String[] {"layered", "hexagonal"}) {
            File project = run(
                    "elcore-enc-vo-text-" + architecture, architecture, "java", "jpa", model, false, 0, new String[1]);
            String order = foundOne(project, "EnOrderBase.java", "EnOrder.java");
            assertTrue(
                    order.contains(
                            "@AttributeOverride(name = \"phone\", column = @Column(name = \"rcv_phone\", length = 147))"),
                    order);
            assertTrue(
                    order.contains(
                            "@AttributeOverride(name = \"note\", column = @Column(name = \"rcv_note\", columnDefinition = \"TEXT\"))"),
                    order);
            assertTrue(
                    order.contains(
                            "@AttributeOverride(name = \"memo\", column = @Column(name = \"rcv_memo\", columnDefinition = \"MEDIUMTEXT\"))"),
                    order);
            assertTrue(
                    order.contains(
                            "@AttributeOverride(name = \"label\", column = @Column(name = \"rcv_label\", length = 40))"),
                    order);
            assertTrue(
                    order.contains(
                            "@AttributeOverride(name = \"city\", column = @Column(name = \"rcv_city\", length = 30))"),
                    order);
            assertTrue(
                    order.contains(
                            "@AttributeOverride(name = \"text\", column = @Column(name = \"rcv_text\", columnDefinition = \"TEXT\"))"),
                    order);
            String contact = found(project, "EnContact.java");
            assertTrue(contact.contains("@Column(name = \"note\", columnDefinition = \"TEXT\")"), contact);
        }

        // Not encrypted, the same fields have the length they declare.
        String plain = model.replace(" @encrypt", "");
        File project = run("elcore-enc-vo-plain", "layered", "java", "jpa", plain, false, 0, new String[1]);
        String order = found(project, "EnOrder.java");
        assertEquals(6, occurrences(order, "@AttributeOverride(name = "), order);
        assertTrue(order.contains("column = @Column(name = \"rcv_phone\", length = 20))"), order);
    }

    /** A value object that is exposed has a search DTO of its fields too: not of an encrypted one, which nothing could search. */
    @Test
    public void anExposedValueObjectsSearchDtoLeavesOutItsEncryptedFields() throws Exception {
        String model =
                VALUE_MODEL.replace("meta: entity @embeddable @dto", "meta: entity @embeddable @dto @expose(10)");
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project = run("elcore-enc-vo-expose-" + mode, "layered", "java", mode, model, false, 0, new String[1]);
            String srch = found(project, "EnContactSrchDTO.java");
            assertFalse(srch.contains("phone"), mode + "\n" + srch);
            assertFalse(srch.contains("email"), mode + "\n" + srch);
            assertTrue(srch.contains("private String city;"), mode + "\n" + srch);
            if ("jpa".equals(mode)) {
                String mapper = found(project, "EnforumMapper.java");
                assertTrue(mapper.contains("setSpec(sp, \"city\", searchDTO.getCity());"), mapper);
                assertFalse(mapper.contains("Bidx"), mapper);
            }
        }
    }

    /** A search the model writes on a value object's encrypted field stops the build, in whatever words it is written. */
    @Test
    public void aSearchWrittenOnAValueObjectsEncryptedFieldStopsTheBuild() throws Exception {
        String[] searches = {
            "@s(eq)",
            "@search(eq)",
            "@search",
            "@s",
            "@filter(eq)",
            "@searchable(eq)",
            "@srch(eq)",
            "@search(like)",
            "@s(%_%)"
        };
        for (String search : searches) {
            for (String mode : new String[] {"jpa", "mybatis"}) {
                String model = VALUE_MODEL.replace(
                        "phone: string(20) @encrypt(digits)", "phone: string(20) @encrypt(digits) " + search);
                String[] log = new String[1];
                run(
                        "elcore-enc-vo-search-" + mode + Math.abs(search.hashCode()),
                        "layered",
                        "java",
                        mode,
                        model,
                        false,
                        1,
                        log);
                assertTrue(
                        log[0].contains(
                                "EnContact.phone: a search (" + search + ") of an encrypted field of a value object"
                                        + " is not written yet - its blind index is written with an entity's row only - do not"
                                        + " search it, or put the searched field on the entity"),
                        search + "\n" + log[0]);
                // One field said it: the other, not searched, is not named.
                assertFalse(log[0].contains("EnContact.email:"), search + "\n" + log[0]);
            }
        }
        // A model that does not say @dto on the value object says the same.
        String[] log = new String[1];
        run(
                "elcore-enc-vo-search-plain",
                "hexagonal",
                "kotlin",
                "jpa",
                VALUE_MODEL
                        .replace(" @embeddable @dto", " @embeddable")
                        .replace("email: string(100) @encrypt", "email: string(100) @encrypt @s(eq)"),
                false,
                1,
                log);
        assertTrue(log[0].contains("EnContact.email: a search (@s(eq)) of an encrypted field"), log[0]);
        assertFalse(log[0].contains("EnContact.phone:"), log[0]);
    }

    /**
     * The loader marks every field of an {@code @dto} entity that says no search as searched (autosearch). An entity's
     * own encrypted string gets its blind index that way, as before; a value object's does not - nothing searches it.
     */
    @Test
    public void anEntityDtoStillIndexesItsEncryptedFieldAndAValueObjectDoesNot() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  EnClient:",
                "    meta: entity @root @expose(20) @dto",
                "    fields:",
                "      clientId: long @id @sequence",
                "      phone:    string(20) @encrypt",
                "      home:     EnContact @Embedded",
                "  EnContact:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      phone: string(20) @encrypt",
                "      city:  string(30)",
                "");
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project =
                    run("elcore-enc-autosearch-" + mode, "layered", "java", mode, model, false, 0, new String[1]);
            String ddl = read(new File(project, "src/main/resources/db/schema-postgresql.sql"));
            // The entity's own field: an index column, once; the value object's: none.
            assertEquals(1, occurrences(ddl, "phone_bidx VARCHAR(22)"), mode + "\n" + ddl);
            assertTrue(ddl.contains("phone VARCHAR(147)"), mode + "\n" + ddl);
            assertEquals(1, occurrences(ddl, "CREATE INDEX"), mode + "\n" + ddl);
            String entity = found(project, "EnClient.java");
            assertTrue(entity.contains("private String phoneBidx;"), mode + "\n" + entity);
            assertTrue(
                    entity.contains("this.setPhoneBidx(io.elasticore.springboot3.crypto.Bidx.of(this.getPhone()));"),
                    entity);
            String contact = found(project, "EnContact.java");
            assertFalse(contact.contains("Bidx"), mode + "\n" + contact);
            if ("jpa".equals(mode)) {
                String mapper = found(project, "EnforumMapper.java");
                assertTrue(
                        mapper.contains(
                                "c.equal(r.get(\"phoneBidx\"),io.elasticore.springboot3.crypto.Bidx.of(phone))"),
                        mapper);
                assertEquals(1, occurrences(mapper, "Bidx.of("), mapper);
            } else {
                String xml = found(project, "EnClientRepository.xml");
                assertTrue(xml.contains("t.phone_bidx = #{"), xml);
                assertFalse(xml.contains("t.home_phone_bidx"), xml);
            }
        }
    }

    /**
     * What a search could take of a value object's encrypted field is refused or left out: a path through the embedded
     * value ({@code @ref(buyer.phone)}), words over it, and the value as a whole (its columns compared one by one,
     * the encrypted ones with a ciphertext no other equals).
     */
    @Test
    public void aSearchCannotTakeAValueObjectsEncryptedFieldOrTheWholeValue() throws Exception {
        String ref = VALUE_MODEL
                + String.join(
                        "\n",
                        "dto:",
                        "  EnOrderFind:",
                        "    meta: dto @searchable(entity=EnOrder)",
                        "    fields:",
                        "      buyerPhone: string @ref(buyer.phone) @search(eq)",
                        "");
        String words = VALUE_MODEL.replace(
                "orderId:  long @id @sequence",
                "orderId:  long @id @sequence\n      memo:     \"string(50) @search(words: memo, buyer.phone)\"");
        for (String mode : new String[] {"jpa", "mybatis"}) {
            String[] log = new String[1];
            run("elcore-enc-vo-ref-" + mode, "layered", "java", mode, ref, false, 1, log);
            assertTrue(
                    log[0].contains("EnOrderFind.buyerPhone: the search through buyer.phone reaches EnContact.phone,"
                            + " which is encrypted"),
                    mode + "\n" + log[0]);
            run("elcore-enc-vo-words-" + mode, "layered", "java", mode, words, false, 1, log);
            assertTrue(
                    log[0].contains(
                            ".memo: the search through buyer.phone reaches EnContact.phone, which is encrypted"),
                    mode + "\n" + log[0]);
        }

        // The whole value, carried into a declared search by the entity's @dto: left out, with the entity's own fields.
        String carried = VALUE_MODEL.replace("meta: entity @root @expose(20)", "meta: entity @root @expose(20) @dto")
                + String.join(
                        "\n",
                        "dto:",
                        "  EnOrderFind:",
                        "    meta: dto @searchable(entity=EnOrder)",
                        "    fields:",
                        "      orderId: long @search(eq)",
                        "");
        for (String architecture : new String[] {"layered", "hexagonal"}) {
            File project = run(
                    "elcore-enc-vo-whole-" + architecture,
                    architecture,
                    "java",
                    "jpa",
                    carried,
                    false,
                    0,
                    new String[1]);
            String find = found(project, "EnOrderFind.java");
            assertFalse(find.contains("EnContact"), find);
            String mapper = found(project, "EnforumMapper.java");
            assertFalse(mapper.contains("r.get(\"buyer\")"), mapper);
            assertFalse(mapper.contains("r.get(\"receiver\")"), mapper);
            assertTrue(mapper.contains("r.get(\"orderId\")"), mapper);
        }

        // A value object with no encrypted field is carried in and compared as it was.
        String plainValue = carried.replace("phone: string(20) @encrypt(digits)", "phone: string(20)")
                .replace("email: string(100) @encrypt", "email: string(100)");
        File plainProject =
                run("elcore-enc-vo-whole-plain", "layered", "java", "jpa", plainValue, false, 0, new String[1]);
        assertTrue(found(plainProject, "EnOrderFind.java").contains("EnContact buyer"));
        assertTrue(found(plainProject, "EnforumMapper.java").contains("c.equal(r.get(\"buyer\"),buyer)"));

        // The model that writes it - a search on the value, or a declared field of its type - is refused.
        String onEntity = VALUE_MODEL.replace("buyer:    EnContact @Embedded", "buyer:    EnContact @Embedded @s(eq)")
                + String.join(
                        "\n",
                        "dto:",
                        "  EnOrderFind:",
                        "    meta: dto @searchable(entity=EnOrder)",
                        "    fields:",
                        "      orderId: long @search(eq)",
                        "");
        String inDto = VALUE_MODEL
                + String.join(
                        "\n",
                        "dto:",
                        "  EnOrderFind:",
                        "    meta: dto @searchable(entity=EnOrder)",
                        "    fields:",
                        "      buyer: EnContact @search(eq)",
                        "");
        for (String model : new String[] {onEntity, inDto}) {
            String[] log = new String[1];
            run("elcore-enc-vo-whole-said", "layered", "java", "jpa", model, false, 1, log);
            assertTrue(
                    log[0].contains("EnOrderFind.buyer: a search by the whole EnContact compares its encrypted"
                            + " columns (phone, email), whose text differs each time, and finds nothing - search"
                            + " another field"),
                    log[0]);
            // Only the field the model searches is refused: receiver says no search.
            assertFalse(log[0].contains("EnOrderFind.receiver"), log[0]);
        }
    }

    /**
     * A declared search DTO of an entity that embeds an encrypted value object, and names none of it, builds as the
     * same model without {@code @encrypt} does: the value is left out of the DTO, and nothing is said.
     */
    @Test
    public void aDeclaredSearchThatDoesNotNameTheValueObjectBuildsAsThePlainModelDoes() throws Exception {
        String base = VALUE_MODEL.replace(
                "orderId:  long @id @sequence", "orderId:  long @id @sequence\n      memo:     string(50) @editable");
        String plain = base.replace("phone: string(20) @encrypt(digits)", "phone: string(20)")
                .replace("email: string(100) @encrypt", "email: string(100)");
        String declared = String.join(
                "\n",
                "dto:",
                "  EnOrderFind:",
                "    meta: dto @searchable(entity=EnOrder)",
                "    fields:",
                "      memo: string @search(like)",
                "");
        String templated = String.join(
                "\n",
                "dto:",
                "  EnOrderFind:",
                "    meta: dto @searchable(entity=EnOrder) @template(EnOrder)",
                "    fields:",
                "      memo: string @search(like)",
                "");
        for (String dto : new String[] {declared, templated}) {
            for (String mode : new String[] {"jpa", "mybatis"}) {
                for (String language : new String[] {"java", "kotlin"}) {
                    String name = "EnOrderFind." + ("java".equals(language) ? "java" : "kt");
                    String said = mode + " " + language + " " + dto;
                    File encrypted = run(
                            "elcore-enc-vo-decl-" + mode,
                            "layered",
                            language,
                            mode,
                            base + dto,
                            false,
                            0,
                            new String[1]);
                    File twin = run(
                            "elcore-enc-vo-decl-plain-" + mode,
                            "layered",
                            language,
                            mode,
                            plain + dto,
                            false,
                            0,
                            new String[1]);
                    String find = found(encrypted, name);
                    // The one difference is the sort: an encrypted value is not sorted by (see its own test).
                    String plainFind =
                            found(twin, name).replaceAll("(?m)^\\s*\"(buyer|receiver)\\.(phone|email)\",?\\R", "");
                    assertEquals(plainFind, find, said);
                    assertTrue(find.contains("memo"), said + "\n" + find);
                    assertFalse(find.contains("buyer;") || find.contains("receiver;"), said + "\n" + find);
                }
            }
        }

        // A search the entity says on the value, with no declared search DTO to carry it, builds as a plain value
        // object's does: the generated search of the entity has the entity's own fields only.
        String searchedOnEntity = base.replace("buyer:    EnContact @Embedded", "buyer:    EnContact @Embedded @s(eq)");
        File project = run("elcore-enc-vo-nodto", "layered", "java", "jpa", searchedOnEntity, false, 0, new String[1]);
        String generated = found(project, "EnOrderSrchDTO.java");
        assertTrue(generated.contains("orderId") && generated.contains("memo"), generated);
        assertFalse(generated.contains("EnContact buyer") || generated.contains("EnContact receiver"), generated);
    }

    // What a search DTO of an entity does with a value object that holds an encrypted field, row by row, in JPA and
    // MyBatis, Java and Kotlin. Where the plain twin (the same model without @encrypt) searches nothing, the encrypted
    // model is written as the twin is. Where the twin searches by the value - it compares the columns one by one, the
    // encrypted ones with a ciphertext no other equals - the encrypted model leaves the value out, or stops the build
    // when the model itself wrote the search.

    private static final String[][] SEARCH_MODES = {{"jpa", "java"}, {"jpa", "kotlin"}, {"mybatis", "java"}};

    private static final String ORDER_MEMO = VALUE_MODEL.replace(
            "orderId:  long @id @sequence", "orderId:  long @id @sequence\n      memo:     string(50) @editable");

    private static final String FIND_HEAD = "dto:\n  EnOrderFind:\n    meta: dto @searchable(entity=EnOrder)";

    private static final String FIND_MEMO = "\n    fields:\n      memo: string @search(like)\n";

    private static String withoutEncrypt(String model) {
        return model.replace("phone: string(20) @encrypt(digits)", "phone: string(20)")
                .replace("email: string(100) @encrypt", "email: string(100)");
    }

    /** The encrypted model's DTO and mapper are the twin's, but for the sort lines of the encrypted parts. */
    private static void searchIsTheTwins(String row, String model) throws Exception {
        for (String[] m : SEARCH_MODES) {
            String ext = "java".equals(m[1]) ? "java" : "kt";
            String said = row + " " + m[0] + " " + m[1];
            String[] log = new String[1];
            File encrypted = run("elcore-enc-vo-" + row, "layered", m[1], m[0], model, false, 0, log);
            assertFalse(log[0].contains("EnOrderFind.buyer"), said + "\n" + log[0]);
            assertFalse(log[0].contains("EnOrderFind.receiver"), said + "\n" + log[0]);
            File twin = run(
                    "elcore-enc-vo-" + row + "-plain",
                    "layered",
                    m[1],
                    m[0],
                    withoutEncrypt(model),
                    false,
                    0,
                    new String[1]);
            String sortLines = "(?m)^\\s*\"(buyer|receiver)\\.(phone|email)\",?\\R";
            assertEquals(
                    found(twin, "EnOrderFind." + ext).replaceAll(sortLines, ""),
                    found(encrypted, "EnOrderFind." + ext),
                    said);
            // The value object's own search leaves its encrypted fields out (EnContactSrchDTO), which the twin has.
            String ownSearch = "(?m)^.*setSpec\\(sp, \"(phone|email)\".*\\R";
            assertEquals(
                    found(twin, "EnforumMapper." + ext).replaceAll(ownSearch, ""),
                    found(encrypted, "EnforumMapper." + ext).replaceAll(ownSearch, ""),
                    said);
        }
    }

    /** The twin searches by the value; the encrypted model has neither a property nor a condition for it, and says nothing. */
    private static void searchLeavesTheValueOut(String row, String model) throws Exception {
        for (String[] m : SEARCH_MODES) {
            String ext = "java".equals(m[1]) ? "java" : "kt";
            String said = row + " " + m[0] + " " + m[1];
            String[] log = new String[1];
            File encrypted = run("elcore-enc-vo-" + row, "layered", m[1], m[0], model, false, 0, log);
            assertFalse(log[0].contains("EnOrderFind.buyer"), said + "\n" + log[0]);
            assertFalse(log[0].contains("EnOrderFind.receiver"), said + "\n" + log[0]);
            File twin = run(
                    "elcore-enc-vo-" + row + "-plain",
                    "layered",
                    m[1],
                    m[0],
                    withoutEncrypt(model),
                    false,
                    0,
                    new String[1]);
            // JPA alone compares a whole value with one: what only the loader says is searched, no other store carries
            // over.
            assertEquals(
                    "jpa".equals(m[0]) || !"auto".equals(row),
                    found(twin, "EnOrderFind." + ext).contains("EnContact buyer")
                            || found(twin, "EnOrderFind." + ext).contains("buyer: EnContact"),
                    said + ": the twin searches the value");
            String find = found(encrypted, "EnOrderFind." + ext);
            assertFalse(find.contains("EnContact"), said + "\n" + find);
            assertFalse(
                    java.util.regex.Pattern.compile("\\b(buyer|receiver)\\s*[;:=]")
                            .matcher(find)
                            .find(),
                    said + "\n" + find);
            String mapper = found(encrypted, "EnforumMapper." + ext);
            for (String part : new String[] {"buyer", "receiver"}) {
                String getter = part.substring(0, 1).toUpperCase() + part.substring(1);
                assertFalse(
                        mapper.contains("r.get(\"" + part + "\")")
                                || mapper.contains("r.get<EnContact>(\"" + part + "\")")
                                || mapper.contains("searchDTO.get" + getter + "()")
                                || mapper.contains("searchDTO." + part),
                        said + " " + part + "\n" + mapper);
            }
        }
    }

    private static void searchStopsTheBuild(String row, String model) throws Exception {
        for (String[] m : SEARCH_MODES) {
            String said = row + " " + m[0] + " " + m[1];
            String[] log = new String[1];
            run("elcore-enc-vo-" + row, "layered", m[1], m[0], model, false, 1, log);
            assertTrue(
                    log[0].contains("EnOrderFind.buyer: a search by the whole EnContact compares its encrypted"
                            + " columns (phone, email), whose text differs each time, and finds nothing"),
                    said + "\n" + log[0]);
            // Only the field the model searches is refused: receiver says no search.
            assertFalse(log[0].contains("EnOrderFind.receiver"), said + "\n" + log[0]);
        }
    }

    /** Carried in by the loader (an {@code @dto} entity): left out, as it is for a search nobody wrote. */
    @Test
    public void aValueTheLoaderCarriedIntoASearchDtoIsLeftOut() throws Exception {
        String loader = ORDER_MEMO.replace("meta: entity @root @expose(20)", "meta: entity @root @expose(20) @dto")
                + FIND_HEAD + "\n    fields:\n      orderId: long @search(eq)\n";
        searchLeavesTheValueOut("auto", loader);
    }

    /** Carried in from the entity, no mark, and the DTO is {@code @expose}: the twin derives an equality on it. */
    @Test
    public void aValueCarriedIntoAnExposedSearchDtoIsLeftOut() throws Exception {
        searchLeavesTheValueOut("carried-expose", ORDER_MEMO + FIND_HEAD + " @expose" + FIND_MEMO);
    }

    /** Carried in from the entity, no mark, no {@code @expose}: the twin has no condition, and so has this. */
    @Test
    public void aValueCarriedIntoASearchDtoWithoutAMarkIsAsThePlainTwinHasIt() throws Exception {
        searchIsTheTwins("carried", ORDER_MEMO + FIND_HEAD + FIND_MEMO);
    }

    /** Declared in the DTO, no mark, no {@code @expose}: a plain property of the DTO, no condition, no refusal. */
    @Test
    public void aValueDeclaredInASearchDtoWithoutAMarkIsAsThePlainTwinHasIt() throws Exception {
        searchIsTheTwins("declared", ORDER_MEMO + FIND_HEAD + FIND_MEMO + "      buyer: EnContact\n");
    }

    /** Declared in an {@code @expose} DTO with no mark: the twin derives a search on it - the build stops. */
    @Test
    public void aValueDeclaredInAnExposedSearchDtoStopsTheBuild() throws Exception {
        searchStopsTheBuild(
                "declared-expose", ORDER_MEMO + FIND_HEAD + " @expose" + FIND_MEMO + "      buyer: EnContact\n");
    }

    /** A search mark the model wrote - on the DTO's field, or on the entity's, carried in - stops the build. */
    @Test
    public void aSearchMarkTheModelWroteOnAValueStopsTheBuildInEveryMode() throws Exception {
        searchStopsTheBuild("marked", ORDER_MEMO + FIND_HEAD + FIND_MEMO + "      buyer: EnContact @search(eq)\n");
        searchStopsTheBuild(
                "marked-entity",
                ORDER_MEMO.replace("buyer:    EnContact @Embedded", "buyer:    EnContact @Embedded @s(eq)")
                        + FIND_HEAD
                        + FIND_MEMO);
    }

    /** A sort by an encrypted field of a value object, in either embedding, is refused as an unknown property is. */
    @Test
    public void aSortByAValueObjectsEncryptedFieldIsNotListed() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project =
                    run("elcore-enc-vo-sort-" + mode, "hexagonal", "java", mode, VALUE_MODEL, false, 0, new String[1]);
            List<String> listed = sortable(found(project, "EnOrderSrchDTO.java"));
            for (String path : new String[] {
                "buyer.phone",
                "buyer.email",
                "receiver.phone",
                "receiver.email",
                "buyer.phoneBidx",
                "receiver.emailBidx",
                "rcv_phone",
                "phone",
                "rcv_email"
            }) {
                assertFalse(listed.contains(path), mode + " " + path + " " + listed);
            }
            assertTrue(listed.contains("buyer.city"), listed.toString());
            assertTrue(listed.contains("receiver.city"), listed.toString());
        }
    }

    /** MongoDB and the 2.x-compatible output stop the build for a value object's encrypted field too. */
    @Test
    public void mongoAndTheTwoXCompatibleOutputStillStopForAValueObjectsEncryptedField() throws Exception {
        String[] log = new String[1];
        run("elcore-enc-vo-mongo", "layered", "java", "mongo", VALUE_MODEL, false, 1, log);
        assertTrue(log[0].contains("EnContact.phone: @encrypt is not written for mode: mongodb yet"), log[0]);
        run("elcore-enc-vo-v2", "layered", "java", "jpa", VALUE_MODEL, true, 1, log);
        assertTrue(
                log[0].contains("EnContact.phone: an @encrypt field is kept encrypted by the 3.0 code; the"
                        + " 2.x-compatible output would store it as sent"),
                log[0]);
        assertFalse(log[0].contains("a value object's columns are written with whatever embeds it"), log[0]);
    }

    // ------------------------------------------------------------------

    private static String field(String line) {
        return String.join(
                "\n",
                "entity:",
                "  EnMember:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      memberId: long @id @sequence",
                "      title:    string(100)",
                "      " + line,
                "");
    }

    private static void assertRefused(String name, String model, String said) throws Exception {
        String[] log = new String[1];
        run(name, "layered", "java", "jpa", model, false, 1, log);
        assertTrue(log[0].contains(said), said + "\n---\n" + log[0]);
    }

    private static int occurrences(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) n++;
        return n;
    }

    private static String section(String source, String head) {
        int from = source.indexOf(head);
        assertTrue(from >= 0, head + "\n" + source);
        int to = source.indexOf("\n    }", from);
        return source.substring(from, to < 0 ? source.length() : to);
    }

    /** How many files whose name ends so the run wrote. */
    private static int count(File dir, String ending) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int n = 0;
        for (File f : files) {
            if (f.isDirectory()) n += count(f, ending);
            else if (f.getName().endsWith(ending)) n++;
        }
        return n;
    }

    private static File run(
            String name,
            String architecture,
            String language,
            String mode,
            String model,
            boolean v2,
            Integer exit,
            String[] log)
            throws Exception {
        return run(name, architecture, language, mode, model, v2, exit, log, new String[0]);
    }

    /**
     * As above; "migration" also writes a Flyway migration, "ossie" writes the Ossie model alone, "xml" maps in
     * orm.xml, and "shared:..." is the model of a second domain.
     */
    private static File run(
            String name,
            String architecture,
            String language,
            String mode,
            String model,
            boolean v2,
            Integer exit,
            String[] log,
            String[] more)
            throws Exception {
        boolean migration = Arrays.asList(more).contains("migration");
        boolean ossie = Arrays.asList(more).contains("ossie");
        boolean xml = Arrays.asList(more).contains("xml");
        File project = Files.createTempDirectory(name).toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/enforum");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: enforum",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                xml ? "    mapping: xml" : "",
                                ossie ? "    publisher:\n      rules: [ossie-export]" : "",
                                "  namespace:",
                                "    base: io.acme.enforum",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        for (String said : more) {
            if (!said.startsWith("shared:")) continue;
            File shared = new File(dir.getParentFile(), "shared");
            assertTrue(new File(shared, "model").mkdirs());
            String env = read(new File(dir, "env.yml")).replace("enforum", "shared");
            Files.write(new File(shared, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
            Files.write(
                    new File(shared, "model/model.yml").toPath(),
                    said.substring("shared:".length()).getBytes(StandardCharsets.UTF_8));
        }

        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts",
            DdlConfig.DATABASES,
            DdlConfig.MIGRATION
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", "typescript".equals(language) ? "java" : language);
            System.setProperty("elasticore.rules.force", "true");
            if (v2) System.setProperty("elasticore.rules.v2", "true");
            else if ("layered".equals(architecture)) System.setProperty("elasticore.rules.v3", "true");
            if ("typescript".equals(language)) System.setProperty("elasticore.rules.ts", "true");
            System.setProperty(DdlConfig.DATABASES, "postgresql");
            if (migration) System.setProperty(DdlConfig.MIGRATION, "flyway");
            int code = RulesGenRunner.run(new String[0]);
            if (exit != null) assertEquals(exit.intValue(), code, "the run's exit: " + project);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
            io.elasticore.base.model.pub.rules.ModelCheck.reset();
        }
        log[0] = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log[0]);
        return project;
    }

    /** The text of the first of these files the project has once. */
    private static String foundOne(File project, String... fileNames) throws IOException {
        for (String fileName : fileNames) {
            List<File> hits = new ArrayList<File>();
            collect(project, fileName, hits);
            if (!hits.isEmpty()) return found(project, fileName);
        }
        throw new AssertionError(Arrays.toString(fileNames) + " in " + project);
    }

    /** The files a run wrote - not the guides it copied - whose text names the word, in any case. */
    private static List<String> filesNaming(File project, String word) throws IOException {
        List<String> out = new ArrayList<String>();
        List<File> all = new ArrayList<File>();
        collectAll(new File(project, "src"), all);
        for (File f : all) {
            if (f.getName().endsWith(".md") || f.getName().endsWith(".zip")) continue;
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            if (text.toLowerCase(java.util.Locale.ROOT).contains(word.toLowerCase(java.util.Locale.ROOT)))
                out.add(f.getName());
        }
        java.util.Collections.sort(out);
        return out;
    }

    private static void collectAll(File dir, List<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collectAll(f, out);
            else out.add(f);
        }
    }

    private static String read(File file) throws IOException {
        assertTrue(file.isFile(), file + " was not written");
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return read(hits.get(0));
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, fileName, hits);
            else if (f.getName().equals(fileName)) hits.add(f);
        }
    }

    private static void delete(File root) throws IOException {
        if (!root.exists()) return;
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
