package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What a Kotlin class has to say of the class it extends, which Java leaves out: the models did not compile. */
class KotlinInheritedClassTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Base:",
            "    meta: entity @abstract",
            "    fields:",
            "      rank: int! @default(5)",
            "      memo: string(9)!",
            "  Sale:",
            "    meta: entity @root @expose(20) @extend(Base)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      name: string(9)",
            "");

    /**
     * rank is an Int, memo a String?: the creation writer hands both a value that may be null. It has them where nothing of
     * the root's own is @editable; one that has such a field goes on taking them in a PUT (DeclaredBesideInheritedTest).
     */
    @ParameterizedTest
    @ValueSource(strings = {"jpa", "mybatis"})
    void aRequiredFieldWithADefaultIsNotNullable(String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", mode, "", MODEL)) {
            assertTrue(p.file("Base").contains("var rank: Int = 5"), p.file("Base"));
            String sale = p.file("SaleBase");
            assertTrue(sale.contains("            value?.let { this@SaleBase.rank = it }"), sale);
            assertTrue(sale.contains("            this@SaleBase.memo = value"), sale);
        }
    }
}
