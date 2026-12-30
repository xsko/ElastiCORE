package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Each write of a service answers the row as stored, and each update asks which row it is for. What an application
 * answers is in the behavior tests (AnswerOfAWriteTest), and what the runtime does in its own (WrittenRowTest).
 */
public class WriteAnswerTest {

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  Stage:",
            "    fields:",
            "      label: string(20)",
            "    enum:",
            "      DRAFT: Draft",
            "      FILED: Filed",
            "entity:",
            "  Deed:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      deedId: long @id @sequence",
            "      title: string(30)! @editable",
            "      fixed: string(10) @updatable(false) @editable",
            "      stage: Stage",
            "    states:",
            "      stage:",
            "        initial: DRAFT",
            "        file: DRAFT -> FILED",
            "");

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    @ParameterizedTest
    @CsvSource({
        "layered,java,helper.getEntityManager()",
        "layered,kotlin,helper.entityManager",
        "ddd,java,entityManager",
        "hexagonal,kotlin,entityManager"
    })
    @DisplayName("JPA: a create, an update and a move answer the row through the runtime, which knows whose it is")
    public void theWrittenRow(String architecture, String language, String em) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", MODEL)) {
            String service = p.file("DeedCoreService");
            String row = "io.elasticore.springboot3.entity.WrittenRow.of(" + em + ", this, ";
            assertEquals(3, count(service, row), service);
            String repository = architecture.equals("layered")
                    ? language.equals("java") ? "helper.getDeed()" : "helper.deed"
                    : "repository";
            assertEquals(2, count(service, row + repository + ".save(entity))"), service);
            assertEquals(1, count(service, row + repository + ".save(entity), \"file\")"), service);
            String end = language.equals("java") ? ";\n" : "\n";
            String ahead = "        io.elasticore.springboot3.validation.RowKey.rows(dtoList)" + end
                    + "        io.elasticore.springboot3.entity.WrittenRow.ahead(" + em
                    + (language.equals("java")
                            ? ", Deed.class, dtoList.stream().map(dto -> dto.getDeedId()).toList());\n        for ("
                            : ", Deed::class.java, dtoList.map { dto -> dto.deedId })\n        for (");
            assertEquals(1, count(service, ahead), service);
            // What an update leaves in the column is not written into the row it has read.
            String setter = language.equals("java")
                    ? "setVal(from.getFixed(), to::setFixed"
                    : "setVal(from.fixed, { v -> to.fixed = v }";
            String mapper = p.file("CrmMapper").replaceAll("\\s+", " ");
            assertEquals(
                    1,
                    count(
                            mapper,
                            "if((c==null || c.fd(\"fixed\").checkEnable()) && (em == null || !em.contains(to))) "
                                    + setter),
                    mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "jpa,layered,java",
        "jpa,hexagonal,kotlin",
        "mybatis,layered,kotlin",
        "mybatis,ddd,java",
        "mongo,layered,java",
        "mongo,hexagonal,kotlin"
    })
    @DisplayName("every store: an update asks for its key before anything else")
    public void askedForItsKey(String mode, String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", MODEL)) {
            String service = p.file("DeedCoreService");
            String asked = language.equals("java")
                    ? "RowKey.required(\"deedId\", dto.getDeedId());\n        BeanValidation.validatePresent(dto);"
                    : "RowKey.required(\"deedId\", dto.deedId)\n        BeanValidation.validatePresent(dto)";
            assertEquals(1, count(service, asked), service);
            // The batch, and the delete of several, which asks each row for its key.
            assertEquals(2, count(service, "RowKey.rows(dtoList)"), service);
            assertEquals(
                    1,
                    count(
                            service,
                            language.equals("java")
                                    ? "RowKey.required(\"deedId\", dto.getDeedId());\n            result.add("
                                    : "RowKey.required(\"deedId\", dto.deedId)\n            result.add("),
                    service);
            assertTrue(
                    p.named("crm-messages.properties")
                            .contains("key.required={0} is missing: it says which row is meant\n"),
                    p.named("crm-messages.properties"));
        }
    }

    @Test
    @DisplayName("each field of a composite key is asked for")
    public void aKeyOfSeveralFields() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Seat:",
                "    meta: entity @expose(20) @dynamicupdate(false)",
                "    fields:",
                "      hall: string(10) @id",
                "      no: int @id",
                "      label: string(20)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String service = p.file("SeatCoreService");
            assertTrue(
                    service.contains("RowKey.required(\"hall\", dto.getHall(), \"no\", dto.getNo());\n"
                            + "        BeanValidation.validate(dto);"),
                    service);
            assertEquals(0, count(service, "WrittenRow.ahead("), service);
        }
    }
}
