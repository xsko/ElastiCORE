package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.extract.ModelExtractor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An {@code @Embedded} value in the DTO an {@code @expose} entity gets (issues 467 and 484).
 *
 * The nested DTO of a relation ({@code branch: Branch @ManyToOne}) is the response's: a request sets the
 * relation through the flattened key, {@code branchBranchId}, so the schema documents the nested DTO as
 * READ_ONLY. An embedded value has no key - its nested DTO is the only way a request sends it. The 2.x
 * generator documented it READ_ONLY as well, so Swagger UI left it out of the request body and client
 * generators made it read-only; an entity that inherited the field through {@code @extend} did not get the
 * mark. The rule engine never wrote it. A value whose {@code @dtype} names no DTO the model has (none, a bare
 * {@code @dto} or {@code @dtype}, or a misspelled name) keeps the mark: the 2.x mapper never copies it back into the
 * entity, so a request cannot set it.
 *
 * Without {@code @dtype}, 2.x writes the value as its embeddable's DTO (BusinessInfoDTO) toward the DTO only. The
 * rule engine left it out of a layered JPA DTO and its mapper, in the 3.0 code and in the 2.x-compatible output alike,
 * without a word (issue 484). The 3.0 code now holds it as that DTO, as {@code @dtype} would declare it, mapped both
 * ways, and says when the embeddable has no DTO; the 2.x-compatible output writes what 2.x writes.
 */
public class EmbeddedDtoFieldTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  BusinessInfo:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      bizNo: string(13)",
            "      bizNm: string(100)",
            "",
            "  Branch:",
            "    meta: entity @expose",
            "    fields:",
            "      branchId: string(10) @id",
            "      branchNm: string(50)",
            "",
            "  Customer:",
            "    meta: entity @expose",
            "    fields:",
            "      custId: string(15) @id @genid",
            "      bizInfo: BusinessInfo @Embedded @dtype(BusinessInfoDTO)",
            "      branch: Branch @ManyToOne",
            "",
            "  Plain:",
            "    meta: entity @expose",
            "    fields:",
            "      plainId: string(15) @id",
            "      bizInfo: BusinessInfo @Embedded",
            "",
            "  PlainChild:",
            "    meta: entity @dto @extend(Plain)",
            "    fields:",
            "      extra: string(10)",
            "",
            "  BareDto:",
            "    meta: entity @expose",
            "    fields:",
            "      bareDtoId: string(15) @id",
            "      bizInfo: BusinessInfo @Embedded @dto",
            "",
            "  BareDtype:",
            "    meta: entity @expose",
            "    fields:",
            "      bareDtypeId: string(15) @id",
            "      bizInfo: BusinessInfo @Embedded @dtype",
            "",
            "  TypoDtype:",
            "    meta: entity @expose",
            "    fields:",
            "      typoDtypeId: string(15) @id",
            "      bizInfo: BusinessInfo @Embedded @dtype(BizInfoDTO)",
            "",
            "  Company:",
            "    meta: entity @expose",
            "    fields:",
            "      companyId: string(15) @id",
            "      bizInfo: BusinessInfo @Embedded @dtype(BusinessInfoDTO)",
            "",
            "  Supplier:",
            "    meta: entity @expose @extend(Company)",
            "    fields:",
            "      grade: string(10)",
            "",
            "  Address:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      zipCode: string(6)",
            "      street: string(100)",
            "",
            "  GeoPoint:",
            "    meta: entity @embeddable",
            "    fields:",
            "      lat: double",
            "      lng: double",
            "",
            "  Shipment:",
            "    meta: entity @expose @searchResult",
            "    fields:",
            "      shipmentId: string(15) @id",
            "      fromAddr: Address @Embedded",
            "      toAddr: Address! @Embedded(prefix=to) -- ship-to address",
            "      billAddr: Address @Embedded(prefix=bill) @dtype(AddressDTO)",
            "      point: GeoPoint @Embedded",
            "      memo: string(100) @search(like)",
            "");

    private static final String BIZ_INFO = "private BusinessInfoDTO bizInfo;";

    private static final String READ_ONLY_BIZ_INFO =
            "@Schema(description = \"bizInfo\" , accessMode = Schema.AccessMode.READ_ONLY )";

    private static final String NO_DTO_WARNING =
            "[crm] Shipment.point is left out of ShipmentDTO: GeoPoint has no @dto";

    private final List<File> projects = new ArrayList<File>();

    @Test
    public void the2xDtoLeavesTheEmbeddedValueWritable() throws Exception {
        File project = project();
        extract(project);

        assertWritableEmbeddedNextToReadOnlyRelation(found(project, "CustomerDTO.java"));
    }

    @Test
    public void theV3DtoLeavesTheEmbeddedValueWritable() throws Exception {
        File project = project();
        assertEquals(0, run(project, "elasticore.rules.v3"));

        assertWritableEmbeddedNextToReadOnlyRelation(found(project, "CustomerDTO.java"));
    }

    /**
     * Without {@code @dtype} the 2.x mapper copies the value into the DTO but not back: toward the entity it looks for
     * a DTO named BusinessInfo, finds none and skips the field. A request could not set it, so it stays READ_ONLY.
     */
    @Test
    public void the2xDtoKeepsAnEmbeddedValueWithoutDtypeReadOnly() throws Exception {
        File project = project();
        extract(project);

        String bizInfo = block(found(project, "PlainDTO.java"), BIZ_INFO);
        assertTrue(bizInfo.contains(READ_ONLY_BIZ_INFO), bizInfo);
    }

    /**
     * A bare @dto or @dtype, or one that names a DTO the model does not have (BizInfoDTO), names no DTO: the mapper
     * finds none and skips the field as above.
     */
    @Test
    public void the2xDtoKeepsAnEmbeddedValueWhoseDtypeNamesNoDtoReadOnly() throws Exception {
        File project = project();
        extract(project);

        for (String name : new String[] {"BareDtoDTO.java", "BareDtypeDTO.java", "TypoDtypeDTO.java"}) {
            String bizInfo = block(found(project, name), BIZ_INFO);
            assertTrue(bizInfo.contains(READ_ONLY_BIZ_INFO), name + ": " + bizInfo);
        }
    }

    /** The entity that declares the field and the one that inherits it document it alike. */
    @Test
    public void the2xDtoOfTheDeclaringEntityMatchesTheInheritingOne() throws Exception {
        File project = project();
        extract(project);

        String company = block(found(project, "CompanyDTO.java"), BIZ_INFO);
        assertFalse(company.contains("accessMode"), company);
        assertEquals(block(found(project, "SupplierDTO.java"), BIZ_INFO), company);
    }

    /**
     * The rule engine's 2.x-compatible output is the 2.x generator's, but for the generation stamp. The template has
     * no embeddable with a DTO (its Address has no @dto), so elcoreRulesCheck and elcoreTreeCheck never see this field.
     * An embedded value without a @dtype value (Plain, BareDto, BareDtype, Shipment.fromAddr) is the entity's own DTO's
     * BusinessInfoDTO / AddressDTO, read-only, as 2.x writes it (issue 484); the one a child inherits that way
     * (PlainChild) is left out, and so is one whose embeddable has no DTO (Shipment.point). TypoDtypeDTO is not
     * compared: that output writes the misspelled type as named.
     */
    @Test
    public void the2xDtosAreTheCompatibleOutput() throws Exception {
        File legacy = project();
        extract(legacy);
        File compatible = project();
        assertEquals(0, run(compatible, "elasticore.rules.v2"));

        for (String name : new String[] {
            "CustomerDTO.java",
            "CompanyDTO.java",
            "SupplierDTO.java",
            "PlainDTO.java",
            "PlainKeyDTO.java",
            "PlainChildDTO.java",
            "BareDtoDTO.java",
            "BareDtypeDTO.java",
            "ShipmentDTO.java"
        }) {
            assertEquals(unstamped(found(legacy, name)), unstamped(found(compatible, name)), name);
        }
        String shipment = found(compatible, "ShipmentDTO.java");
        assertTrue(block(shipment, "private AddressDTO fromAddr;")
                .contains("@Schema(description = \"fromAddr\" , accessMode = Schema.AccessMode.READ_ONLY )"));
        assertTrue(block(shipment, "private AddressDTO toAddr;").contains("ship-to address"), shipment);
        assertFalse(shipment.contains(" point;"), shipment);
        assertFalse(found(compatible, "PlainChildDTO.java").contains("bizInfo"));
        // 2.x leaves a DTO type out of an entity's @searchResult DTO (isEnableInDTO).
        String result = found(compatible, "ShipmentResultDTO.java");
        assertFalse(result.contains("fromAddr") || result.contains("toAddr"), result);
        assertFalse(lastLog.contains("has no @dto"), lastLog);
    }

    /** As 2.x: the value is copied into the DTO, never back into the entity. */
    @Test
    public void the2xMapperCopiesAnEmbeddedValueTowardTheDtoOnly() throws Exception {
        File legacy = project();
        extract(legacy);
        File compatible = project();
        assertEquals(0, run(compatible, "elasticore.rules.v2"));
        String legacyMapper = found(legacy, "CrmMapper.java");
        String mapper = found(compatible, "CrmMapper.java");

        for (String header : new String[] {
            "mapping(Plain from, PlainDTO to, boolean isSkipNull, MappingContext c)",
            "mapping(PlainDTO from, Plain to, boolean isSkipNull, MappingContext c)",
            "mapping(PlainDTO from, Plain to, boolean isSkipNull, MappingContext c, EntityManager em)",
            "mapping(Shipment from, ShipmentDTO to, boolean isSkipNull, MappingContext c)",
            "mapping(ShipmentDTO from, Shipment to, boolean isSkipNull, MappingContext c)",
            "mapping(ShipmentDTO from, Shipment to, boolean isSkipNull, MappingContext c, EntityManager em)"
        }) {
            assertEquals(body(legacyMapper, header), body(mapper, header), header);
        }
        assertTrue(body(mapper, "mapping(Shipment from, ShipmentDTO to, boolean isSkipNull, MappingContext c)")
                .contains("setVal(from.getFromAddr(), to::setFromAddr, isSkipNull, e->toDTO(e,c));"));
        assertFalse(body(mapper, "mapping(ShipmentDTO from, Shipment to, boolean isSkipNull, MappingContext c)")
                .contains("getFromAddr()"));
    }

    /**
     * The 3.0 layered JPA DTO holds an embedded value whose embeddable has @dto as that DTO, as
     * {@code @dtype(AddressDTO)} declares billAddr: validated with it, writable, and mapped both ways - a create or an
     * update stores what it sends. A required one (toAddr: Address!) is required. A child's DTO holds the one it
     * inherits (PlainChild).
     */
    @Test
    public void theV3LayeredDtoHoldsTheValueAsItsDtoBothWays() throws Exception {
        File project = project();
        assertEquals(0, run(project, "layered", "java", "elasticore.rules.v3"));

        String dto = found(project, "ShipmentDTO.java");
        String from = block(dto, "private AddressDTO fromAddr;");
        assertTrue(from.contains("@Schema(description = \"fromAddr\"  )"), from);
        assertTrue(from.contains("@Valid"), from);
        String to = block(dto, "private AddressDTO toAddr;");
        assertTrue(to.contains("requiredMode=Schema.RequiredMode.REQUIRED"), to);
        assertTrue(to.contains("@NotNull"), to);
        assertFalse(to.contains("accessMode"), to);
        // As @dtype(AddressDTO) writes billAddr, which this does not change.
        assertEquals(
                block(dto, "private AddressDTO billAddr;").replace("billAddr", "fromAddr"),
                from.replace("billAddr", "fromAddr"));

        String mapper = found(project, "CrmMapper.java");
        String toDto = body(mapper, "mapping(Shipment from, ShipmentDTO to, boolean isSkipNull, MappingContext c)");
        String toEntity = body(mapper, "mapping(ShipmentDTO from, Shipment to, boolean isSkipNull, MappingContext c)");
        String toEntityEm = body(
                mapper,
                "mapping(ShipmentDTO from, Shipment to, boolean isSkipNull, MappingContext c, EntityManager em)");
        // The explicit @dtype field (billAddr) is written back the same way: both are values, not relations.
        for (String field : new String[] {"FromAddr", "ToAddr", "BillAddr"}) {
            String read = "setVal(from.get" + field + "(), to::set" + field + ", isSkipNull, ";
            assertTrue(toDto.contains(read + "e->toDTO(e,c!=null?c.forValue():null));"), toDto);
            assertMergedInto(toEntity, field, "Address", "", false);
            assertMergedInto(toEntityEm, field, "Address", "", true);
        }

        assertTrue(found(project, "PlainChildDTO.java").contains(BIZ_INFO));
        String child = body(mapper, "mapping(PlainChildDTO from, PlainChild to, boolean isSkipNull, MappingContext c)");
        assertMergedInto(child, "BizInfo", "BusinessInfo", "", false);
        // Every DTO of the entity holds it: its @searchResult DTO too.
        assertTrue(found(project, "ShipmentResultDTO.java").contains("private AddressDTO fromAddr;"));
    }

    @Test
    public void theV3KotlinDtoHoldsTheValueAsItsDtoBothWays() throws Exception {
        File project = project();
        assertEquals(0, run(project, "layered", "kotlin", null));

        String dto = found(project, "ShipmentDTO.kt");
        assertTrue(block(dto, "var fromAddr: AddressDTO? = null").contains("@Valid"), dto);
        assertTrue(block(dto, "var toAddr: AddressDTO? = null").contains("@NotNull"), dto);

        String mapper = found(project, "CrmMapper.kt");
        String toDto =
                body(mapper, "fun mapping(from: Shipment?, to: ShipmentDTO?, isSkipNull: Boolean, c: MappingContext?)");
        String toEntity =
                body(mapper, "fun mapping(from: ShipmentDTO?, to: Shipment?, isSkipNull: Boolean, c: MappingContext?)");
        String toEntityEm = body(
                mapper,
                "fun mapping(from: ShipmentDTO?, to: Shipment?, isSkipNull: Boolean, c: MappingContext?, em: EntityManager?)");
        for (String field : new String[] {"fromAddr", "toAddr"}) {
            String read = "setVal(from." + field + ", { v -> to." + field + " = v }, isSkipNull, ";
            assertTrue(toDto.contains(read + "{ e -> toDTO(e,c?.forValue()) })"), toDto);
            assertKotlinMergedInto(toEntity, field, "", false);
            assertKotlinMergedInto(toEntityEm, field, "", true);
        }
    }

    /**
     * An update writes the value into the row's own (issue 484, review): a part the request leaves out - a skip-null
     * update, a @writeonly part the response did not show - is kept, where a new value made from the DTO dropped it.
     */
    private static void assertMergedInto(
            String method, String field, String value, String mapper, boolean withEntityManager) {
        assertTrue(method.contains("if(from.get" + field + "() != null){"), method);
        assertTrue(
                method.contains("if(to.get" + field + "() == null) to.set" + field + "(new " + value + "());"), method);
        assertTrue(
                method.contains(mapper + "mapping(from.get" + field + "(), to.get" + field
                        + "(), isSkipNull, c!=null?c.forValue().getChild():null" + (withEntityManager ? ", em" : "")
                        + ");"),
                method);
        assertFalse(method.contains("to::set" + field + ", isSkipNull, e->"), method);
    }

    private static void assertKotlinMergedInto(String method, String field, String mapper, boolean withEntityManager) {
        assertTrue(method.contains("if(from." + field + " != null){"), method);
        assertTrue(method.contains("if(to." + field + " == null) to." + field + " = Address()"), method);
        assertTrue(
                method.contains(mapper + "mapping(from." + field + ", to." + field
                        + ", isSkipNull, c?.forValue()?.getChild()" + (withEntityManager ? ", em" : "") + ")"),
                method);
        assertFalse(method.contains("{ v -> to." + field + " = v }, isSkipNull, { e -> toEntity"), method);
    }

    /** An embeddable without @dto cannot be held by a layered JPA DTO: left out, as before, and now said once. */
    @Test
    public void anEmbeddableWithoutDtoIsLeftOutWithAWarning() throws Exception {
        String[][] outputs = {{"java", "elasticore.rules.v3", "ShipmentDTO.java"}, {"kotlin", null, "ShipmentDTO.kt"}};
        for (String[] output : outputs) {
            File project = project();
            assertEquals(0, run(project, "layered", output[0], output[1]));
            assertFalse(found(project, output[2]).contains("point"), output[0]);
            assertEquals(1, lastLog.split(java.util.regex.Pattern.quote(NO_DTO_WARNING), -1).length - 1, lastLog);
        }
    }

    /** The client describes the server's DTO, and leaves the warning to the server's run. */
    @Test
    public void theTypeScriptClientHoldsTheValueAsTheServerDoes() throws Exception {
        File project = project();
        assertEquals(0, run(project, "layered", "typescript", "elasticore.rules.v3"));

        String dto = found(project, "ShipmentDTO.ts");
        assertTrue(dto.contains("fromAddr?: AddressDTO;"), dto);
        assertTrue(dto.contains("toAddr: AddressDTO;"), dto);
        assertFalse(dto.contains("point"), dto);
        assertFalse(lastLog.contains("has no @dto"), lastLog);
    }

    /** A search DTO searches by no embedded value, before and after. */
    @Test
    public void theSearchDtosHoldNoEmbeddedValue() throws Exception {
        File project = project();
        assertEquals(0, run(project, "layered", "java", "elasticore.rules.v3"));

        for (String name : new String[] {"ShipmentSrchDTO.java", "PlainSrchDTO.java", "PlainChildSrchDTO.java"}) {
            String search = found(project, name);
            for (String field : new String[] {"fromAddr", "toAddr", "point", "bizInfo"}) {
                assertFalse(search.contains(" " + field + ";"), name + ": " + search);
            }
        }
        // What a sort may name is another matter: the parts the answer shows.
        String shipment = found(project, "ShipmentSrchDTO.java");
        for (String part : new String[] {"fromAddr.zipCode", "toAddr.street", "billAddr.street"}) {
            assertTrue(shipment.contains("\"" + part + "\""), shipment);
        }
        assertFalse(shipment.contains("\"point"), "left out of the answer: " + shipment);
    }

    /** DDD and hexagonal keep the value class in the DTO, copied as it is. */
    @Test
    public void hexagonalKeepsTheValueClass() throws Exception {
        File project = project();
        assertEquals(0, run(project, "hexagonal", "java", null));

        String dto = found(project, "ShipmentDTO.java");
        assertTrue(dto.contains("private Address fromAddr;"), dto);
        assertTrue(dto.contains("private GeoPoint point;"), dto);
        assertTrue(found(project, "PlainDTO.java").contains("private BusinessInfo bizInfo;"));
        assertTrue(
                found(project, "CrmMapper.java").contains("setVal(from.getFromAddr(), to::setFromAddr, isSkipNull);"));
        assertFalse(lastLog.contains("has no @dto"), lastLog);
    }

    /** The client of a 2.x-compatible server describes that server's DTO too: the field, as 2.x writes it. */
    @Test
    public void theTypeScriptClientOfA2xServerHoldsTheValueToo() throws Exception {
        File project = project();
        assertEquals(0, run(project, "layered", "typescript", "elasticore.rules.v2"));

        String dto = found(project, "ShipmentDTO.ts");
        assertTrue(dto.contains("fromAddr?: AddressDTO;"), dto);
        assertFalse(dto.contains("point"), dto);
        assertFalse(lastLog.contains("has no @dto"), lastLog);
    }

    // ------------------------------------------------------------------
    // An @embeddable @dto of another domain (common's Address in shop's Shipment): a DTO spec registers its own
    // domain's embeddables alone, so the mapper wrote such a value toward the DTO only (layered JPA) or not at all
    // (DDD, hexagonal).

    private static final String COMMON_MODEL = String.join(
            "\n",
            "entity:",
            "  Address:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      zipCode: string(6)",
            "      street: string(100)",
            "      phone: string(20) @env:maskphone",
            "      secret: string(20) @writeonly",
            "      geo: GeoPoint @Embedded",
            "",
            "  GeoPoint:",
            "    meta: entity @embeddable",
            "    fields:",
            "      lat: double",
            "      lng: double",
            "");

    private static final String SHOP_MODEL = String.join(
            "\n",
            "entity:",
            "  Shipment:",
            "    meta: entity @expose",
            "    fields:",
            "      shipmentId: string(15) @id",
            "      fromAddr: Address @Embedded",
            "      memo: string(100)",
            "",
            "  Spot:",
            "    meta: entity @embeddable",
            "    fields:",
            "      x: int",
            "      y: int",
            "",
            "dto:",
            "  ShipRequest:",
            "    meta: dto",
            "    fields:",
            "      addr: Address",
            "      spot: Spot",
            "");

    @Test
    public void aValueOfAnotherDomainIsWrittenBackInLayeredJava() throws Exception {
        File project = twoDomainProject();
        assertEquals(0, run(project, "layered", "java", "elasticore.rules.v3"));

        String mapper = found(project, "ShopMapper.java");
        assertTrue(mapper.contains("import com.example.common.dto.*;"), mapper);
        assertTrue(
                body(mapper, "mapping(Shipment from, ShipmentDTO to, boolean isSkipNull, MappingContext c)")
                        .contains(
                                "setVal(from.getFromAddr(), to::setFromAddr, isSkipNull, e->CommonMapper.toDTO(e,c!=null?c.forValue():null));"),
                mapper);
        assertMergedInto(
                body(mapper, "mapping(ShipmentDTO from, Shipment to, boolean isSkipNull, MappingContext c)"),
                "FromAddr",
                "Address",
                "CommonMapper.",
                false);
        assertMergedInto(
                body(
                        mapper,
                        "mapping(ShipmentDTO from, Shipment to, boolean isSkipNull, MappingContext c, EntityManager em)"),
                "FromAddr",
                "Address",
                "CommonMapper.",
                true);
        // A masked part sent back as the response showed it keeps the stored part.
        assertTrue(found(project, "ShipmentCoreService.java")
                .contains("if (entity.getFromAddr() != null && entity.getFromAddr().getPhone() != null"
                        + " && dto.getFromAddr() != null && io.elasticore.springboot3.mask.MaskType.PHONE"
                        + ".apply(entity.getFromAddr().getPhone()).equals(dto.getFromAddr().getPhone()))"
                        + " dto.getFromAddr().setPhone(entity.getFromAddr().getPhone());"));
        // A DTO of no entity holds it too; a value without @dto is said, naming the DTO once; and so is one inside
        // an embeddable's own DTO.
        assertTrue(found(project, "ShipRequest.java").contains("private AddressDTO addr;"));
        assertTrue(lastLog.contains("[shop] ShipRequest.spot is left out: Spot has no @dto"), lastLog);
        assertTrue(lastLog.contains("[common] Address.geo is left out of AddressDTO: GeoPoint has no @dto"), lastLog);
    }

    @Test
    public void aValueOfAnotherDomainIsWrittenBackInKotlin() throws Exception {
        File project = twoDomainProject();
        assertEquals(0, run(project, "layered", "kotlin", null));

        String mapper = found(project, "ShopMapper.kt");
        assertTrue(mapper.contains("import com.example.common.dto.*"), mapper);
        assertKotlinMergedInto(
                body(mapper, "fun mapping(from: ShipmentDTO?, to: Shipment?, isSkipNull: Boolean, c: MappingContext?)"),
                "fromAddr",
                "CommonMapper.",
                false);
        assertKotlinMergedInto(
                body(
                        mapper,
                        "fun mapping(from: ShipmentDTO?, to: Shipment?, isSkipNull: Boolean, c: MappingContext?,"
                                + " em: EntityManager?)"),
                "fromAddr",
                "CommonMapper.",
                true);
        assertTrue(found(project, "ShipmentCoreService.kt")
                .contains("entity.fromAddr?.phone?.let { stored -> dto.fromAddr?.let { sent -> if"
                        + " (io.elasticore.springboot3.mask.MaskType.PHONE.apply(stored) == sent.phone)"
                        + " sent.phone = stored } }"));
    }

    /** Hexagonal holds the value class, of another domain too, and copies it both ways (it copied it neither way). */
    @Test
    public void aValueOfAnotherDomainIsCopiedBothWaysInHexagonal() throws Exception {
        File project = twoDomainProject();
        assertEquals(0, run(project, "hexagonal", "java", null));

        String mapper = found(project, "ShopMapper.java");
        assertTrue(
                body(mapper, "mapping(Shipment from, ShipmentDTO to, boolean isSkipNull, MappingContext c)")
                        .contains("setVal(from.getFromAddr(), to::setFromAddr, isSkipNull);"),
                mapper);
        assertTrue(
                body(mapper, "mapping(ShipmentDTO from, Shipment to, boolean isSkipNull, MappingContext c)")
                        .contains("setVal(from.getFromAddr(), to.creation()::setFromAddr, isSkipNull);"),
                mapper);
    }

    private File twoDomainProject() throws IOException {
        File project = Files.createTempDirectory("elcore-embedded").toFile();
        projects.add(project);
        domain(
                project,
                "common",
                "      maskphone: \"@dto:io.elasticore.springboot3.mask.Mask("
                        + "io.elasticore.springboot3.mask.MaskType.PHONE)\"",
                COMMON_MODEL);
        domain(project, "shop", null, SHOP_MODEL);
        return project;
    }

    private static void domain(File project, String name, String annotation, String model) throws IOException {
        File dir = new File(project, "src/main/resources/blueprint/" + name);
        assertTrue(new File(dir, "model").mkdirs());
        String base = "com.example." + name;
        List<String> env = new ArrayList<String>(java.util.Arrays.asList(
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: " + name,
                "    framework: springboot",
                "    mode: jpa",
                "    j2ee: jakarta"));
        if (annotation != null) {
            env.add("    annotations:");
            env.add(annotation);
        }
        env.addAll(java.util.Arrays.asList(
                "  namespace:",
                "    entity: " + base + ".entity",
                "    dto: " + base + ".dto",
                "    repository: " + base + ".repository",
                "    service: " + base + ".service",
                "    control: " + base + ".controller",
                ""));
        Files.write(new File(dir, "env.yml").toPath(), String.join("\n", env).getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertWritableEmbeddedNextToReadOnlyRelation(String dto) {
        String bizInfo = block(dto, BIZ_INFO);
        assertTrue(bizInfo.contains("@Schema(description = \"bizInfo\"  )"), bizInfo);
        assertFalse(bizInfo.contains("accessMode"), bizInfo);

        String branch = block(dto, "private BranchDTO branch;");
        assertTrue(
                branch.contains("@Schema(description = \"branch\" , accessMode = Schema.AccessMode.READ_ONLY )"),
                branch);
        String branchKey = block(dto, "private String branchBranchId;");
        assertFalse(branchKey.contains("accessMode"), branchKey);
    }

    // ------------------------------------------------------------------

    /** A declaration's line with the annotation lines right above it. */
    private static String block(String src, String declaration) {
        String[] lines = src.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].contains(declaration)) continue;
            int start = i;
            while (start > 0 && lines[start - 1].trim().startsWith("@")) start--;
            StringBuilder out = new StringBuilder();
            for (int j = start; j <= i; j++) out.append(lines[j]).append('\n');
            return out.toString();
        }
        throw new AssertionError("no \"" + declaration + "\" in:\n" + src);
    }

    /** A mapper method's text, from its declaration to its closing brace. */
    private static String body(String mapper, String header) {
        int from = mapper.indexOf(header + " {");
        if (from < 0) from = mapper.indexOf(header + "{");
        if (from < 0) throw new AssertionError("no \"" + header + "\" in:\n" + mapper);
        int to = mapper.indexOf("\n    }", from);
        return mapper.substring(from, to < 0 ? mapper.length() : to);
    }

    /** The source without its "//ecd:" line, which carries the time it was written. */
    private static String unstamped(String src) {
        return src.replaceAll("(?m)^//ecd:.*\n", "");
    }

    private File project() throws IOException {
        File project = Files.createTempDirectory("elcore-embedded").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/crm");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: crm",
                                "    framework: springboot",
                                "    mode: jpa",
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    entity: io.acme.crm.entity",
                                "    dto: io.acme.crm.dto",
                                "    repository: io.acme.crm.repository",
                                "    service: io.acme.crm.service",
                                "    control: io.acme.crm.controller",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), MODEL.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    /** The rule engine, in this JVM, writing layered Java in the output named. */
    private static int run(File project, String output) {
        return run(project, "layered", "java", output);
    }

    /** What the last run printed. */
    private static String lastLog = "";

    /** The rule engine, in this JVM; a TypeScript run writes the client of a Java server. */
    private static int run(File project, String architecture, String language, String output) {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try {
            for (String k : keys) System.clearProperty(k);
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", "typescript".equals(language) ? "java" : language);
            System.setProperty("elasticore.rules.force", "true");
            if (output != null) System.setProperty(output, "true");
            if ("typescript".equals(language)) System.setProperty("elasticore.rules.ts", "true");
            return CheckedRun.run();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        } finally {
            System.setOut(out);
            lastLog = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            out.print(lastLog);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
    }

    /** The 2.x generator, in this JVM: an exception it throws fails the test. */
    private static void extract(File project) throws Exception {
        // The generator writes under the working directory unless told the project: told both ways here.
        String basePath = System.getProperty("elasticore.base.path");
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        Object[] context = saveContext();
        try {
            new ModelExtractor(new File(project, "src/main/resources/blueprint").getAbsolutePath())
                    .extract(new io.elasticore.base.extract.FileBasedSourceFileAccessFactory(
                            new File(project, "src/main/java").getAbsolutePath()));
        } finally {
            restoreContext(context);
            if (basePath == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", basePath);
        }
    }

    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    /** The generator's model context is static; a run leaves its domains there for the tests after it. */
    private static Object[] saveContext() throws Exception {
        Object[] saved = new Object[CONTEXT.length];
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            Object value = f.get(null);
            saved[i] = value instanceof java.util.Map
                    ? new java.util.HashMap<Object, Object>((java.util.Map<?, ?>) value)
                    : value;
        }
        return saved;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restoreContext(Object[] saved) throws Exception {
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            if (saved[i] instanceof java.util.Map) {
                java.util.Map map = (java.util.Map) f.get(null);
                map.clear();
                map.putAll((java.util.Map) saved[i]);
            } else {
                f.set(null, saved[i]);
            }
        }
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, fileName, hits);
            else if (f.getName().equals(fileName)) hits.add(f);
        }
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.embeddedDtos(SpecFactory.EmbeddedDtos.TOWARD_DTO, false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
        for (File project : projects) delete(project);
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
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
