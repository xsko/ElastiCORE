package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@code @primitive} is of the DTO: its key and version are 0 where the request has none. The row's own are objects, and a
 * create that left the 0 in them stored a row under 0, or was refused as a change of a row that is not there.
 */
public class PrimitiveKeyTest {

    @ParameterizedTest
    @CsvSource({
        "layered, java, jpa",
        "hexagonal, java, jpa",
        "layered, kotlin, jpa",
        "hexagonal, kotlin, jpa",
        "layered, java, mybatis",
        "hexagonal, java, mybatis",
        "layered, kotlin, mybatis",
        "hexagonal, kotlin, mybatis",
        "layered, java, mongo",
        "hexagonal, java, mongo",
        "layered, kotlin, mongo",
        "hexagonal, kotlin, mongo"
    })
    public void theRowIsWrittenAsWithoutTheMark(String architecture, String language, String mode) throws Exception {
        String[] services = new String[2];
        String[] adapters = new String[2];
        for (int i = 0; i < 2; i++) {
            String mark = i == 0 ? "" : " @primitive";
            String model = String.join(
                    "\n",
                    "entity:",
                    "  Bill:",
                    "    meta: entity @root @editable @expose(20)",
                    "    fields:",
                    "      billId: long @id @sequence" + mark,
                    "      rev: long @jpa:Version" + mark,
                    "      name: string(40)",
                    "      lines: List<BillLine> @OneToMany(mappedBy=\"bill\")",
                    "  BillLine:",
                    "    meta: entity @aggregate(Bill)",
                    "    fields:",
                    "      lineId: long @id @sequence" + mark,
                    "      rev: long @jpa:Version" + mark,
                    "      bill: Bill @ManyToOne",
                    "      text: string(40)",
                    "");
            try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", "", model)) {
                assertEquals(0, p.code, p.log);
                String service = p.file("BillCoreService");
                String create = service.substring(service.indexOf("Mapper.toEntity(dto"));
                services[i] = create.substring(0, create.indexOf("return "));
                adapters[i] =
                        "layered".equals(architecture) || "jpa".equals(mode) ? "" : p.file("BillRepositoryAdapter");
            }
        }
        assertEquals(services[0], services[1]);
        assertEquals(adapters[0], adapters[1]);
        assertTrue(services[1].contains("ersion") || services[1].contains("ev"), services[1]);
        boolean drawn = "layered".equals(architecture) && "mongo".equals(mode);
        String reset = "kotlin".equals(language) ? "entity.billId = null" : "entity.setBillId(null)";
        assertTrue(services[1].contains(drawn ? "next(" : reset), services[1]);
    }
}
