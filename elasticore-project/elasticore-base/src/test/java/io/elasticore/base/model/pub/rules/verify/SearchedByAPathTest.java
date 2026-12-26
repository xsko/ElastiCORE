package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** A field of a search DTO that reads a column by a path of its own: @search(eq) @ref(keeper.keeperId). */
public class SearchedByAPathTest {

    private static final String MODEL = "enumeration:\n  Grade:\n    meta: enumeration\n    fields:\n"
            + "      code: string(2)\n      label: string(20)\n    enum:\n      HIGH: H, High\n      LOW: L, Low\n"
            + "entity:\n  Spot:\n    meta: entity @embeddable\n    fields:\n      rank: Grade\n"
            + "  Boss:\n    meta: entity @root @editable @dto @expose(20)\n    fields:\n      bossId: long @id\n"
            + "      rank: Grade\n"
            + "  Keeper:\n    meta: entity @root @editable @dto @expose(20)\n    fields:\n      keeperId: long @id\n"
            + "      rank: Grade\n      boss: Boss @ManyToOne\n"
            + "  Sale:\n    meta: entity @root @editable @dto @expose(20)\n    fields:\n      saleId: long @id\n"
            + "      rank: Grade\n      place: Spot @embedded(place)\n      keeper: Keeper @ManyToOne\n"
            + "dto:\n  SaleSrchDTO:\n    meta: dto @searchable(entity=Sale, pageSize=20)\n    fields:\n      ";

    @ParameterizedTest
    @CsvSource({
        "layered, jpa",
        "ddd, jpa",
        "hexagonal, jpa",
        "layered, mybatis",
        "ddd, mybatis",
        "hexagonal, mybatis",
        "layered, mongo",
        "ddd, mongo",
        "hexagonal, mongo"
    })
    @DisplayName("the key of a relation under a name of its own is in the search DTO, and compared")
    public void keyUnderItsOwnName(String architecture, String mode) throws Exception {
        String model = MODEL + "keeperNo: long @search(eq) @ref(keeper.keeperId)\n";
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", model)) {
            assertTrue(p.file("SaleSrchDTO").contains("private Long keeperNo;"), p.file("SaleSrchDTO"));
            String condition = "mybatis".equals(mode)
                    ? p.named("SaleRepository.xml")
                    : "mongo".equals(mode) ? p.file("SaleRepository") : p.file("CrmMapper");
            assertTrue(condition.contains("eeperNo"), condition);
        }
        // The key the generator flattened itself is searched by the identity, once.
        String derived = MODEL.substring(0, MODEL.indexOf("dto:\n"))
                .replace(
                        "  Sale:\n    meta: entity @root @editable @dto @expose(20)",
                        "  Sale:\n    meta: entity @aggregate(Boss) @dto");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", derived)) {
            String search = p.file("SaleSrchDTO");
            assertEquals("layered".equals(architecture), search.contains("private Long keeperKeeperId;"), search);
            assertEquals(!"layered".equals(architecture), search.contains("private Long keeperId;"), search);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "layered, jpa, keeper.rank, 1",
        "ddd, jpa, keeper.rank, 1",
        "layered, mybatis, keeper.rank, 1",
        "layered, jpa, rank, 1",
        "layered, jpa, place.rank, 1",
        "layered, jpa, keeper.boss.rank, 1"
    })
    @DisplayName("what a constant of an enumeration says is no column: the build says to search by the constant")
    public void labelOfAConstant(String architecture, String mode, String path, int times) throws Exception {
        String model = MODEL + "shown: string(20) @search(eq) @ref(" + path + ".label)\n";
        try (GeneratedProject p = GeneratedProject.of(architecture, "java", mode, "3", "", model)) {
            assertEquals(times, p.failures.size(), p.failures.toString());
            String said = p.failures.toString();
            assertTrue(said.contains("model.yml:"), said);
            assertTrue(
                    said.contains("SaleSrchDTO.shown @ref(" + path + ".label): a search cannot compare label"), said);
            assertTrue(said.contains("shown: Grade @search(eq) @ref(" + path + ")"), said);
        }
        String right = MODEL + "shown: Grade @search(eq) @ref(" + path + ")\n";
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", right)) {
            assertFalse(p.log.contains("a search cannot compare"), p.log);
        }
    }
}
