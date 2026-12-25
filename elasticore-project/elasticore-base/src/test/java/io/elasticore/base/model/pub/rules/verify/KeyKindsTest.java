package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What names a row by its key - ports, adapters, services, controllers - for keys that are no long and no string. */
public class KeyKindsTest {

    private static final String[] MODES = {"jpa", "mybatis", "mongo"};
    private static final String[] ARCHITECTURES = {"layered", "ddd", "hexagonal"};

    private static String entity(String name, String key) {
        return String.join(
                "\n",
                "  " + name + ":",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      " + key,
                "      label: string(20)",
                "");
    }

    @Test
    @DisplayName("Kotlin: an int key is an Int in the port and its adapter, as it is in the service that calls them")
    public void anIntKeyInKotlinPorts() throws Exception {
        String model = "entity:\n" + entity("Coin", "coinId: int @id @sequence") + entity("Bag", "bagNo: int @id");
        for (String mode : MODES) {
            for (String architecture : new String[] {"ddd", "hexagonal"}) {
                String at = mode + " " + architecture;
                try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", mode, "", model)) {
                    for (String[] key : new String[][] {{"Coin", "coinId"}, {"Bag", "bagNo"}}) {
                        String port = p.file(key[0] + "RepositoryPort");
                        assertTrue(
                                port.contains("fun findById(" + key[1] + ": Int): Optional<" + key[0] + ">"),
                                at + port);
                        assertTrue(port.contains("fun existsById(" + key[1] + ": Int): Boolean"), at + port);
                        String adapter = p.file(key[0] + "RepositoryAdapter");
                        assertTrue(
                                adapter.contains(
                                        "override fun findById(" + key[1] + ": Int): Optional<" + key[0] + ">"),
                                at + adapter);
                        assertTrue(
                                adapter.contains("override fun existsById(" + key[1] + ": Int): Boolean"),
                                at + adapter);
                        assertFalse((port + adapter).contains("Integer"), at + port + adapter);
                    }
                }
            }
            // Java names the wrapper, as it did.
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", mode, "", model)) {
                assertTrue(
                        p.file("CoinRepositoryPort").contains("Optional<Coin> findById(Integer coinId);"),
                        p.file("CoinRepositoryPort"));
                assertTrue(
                        p.file("CoinRepositoryAdapter").contains("public boolean existsById(Integer coinId) {"),
                        p.file("CoinRepositoryAdapter"));
            }
        }
    }

    @Test
    @DisplayName("Kotlin: the generated service test asks its repository for a key of its type")
    public void aKeyInAServiceTest() throws Exception {
        String deleted = "      goneAt: datetime @deleted\n      ver: long @jpa:Version\n";
        String[][] keys = {
            {"Coin", "int @id @sequence", "Int", "1"},
            {"Feast", "date @id", "java.time.LocalDate", "java.time.LocalDate.now()"},
            {"Census", "biginteger @id", "java.math.BigInteger", "java.math.BigInteger(\"1\")"},
            {"Rung", "Level @id", "Level", "Level.values().first()"},
            {"Bag", "string(20) @id", "String", "\"SampleKeyOf\""},
        };
        StringBuilder model = new StringBuilder("entity:\n");
        for (String[] key : keys)
            model.append(entity(key[0], "keyOf: " + key[1])).append(deleted);
        model.append(LEVELS.substring(LEVELS.indexOf("enumeration:")));
        for (String architecture : ARCHITECTURES) {
            try (GeneratedProject p =
                    GeneratedProject.ok(architecture, "kotlin", "jpa", "    testCode: \"true\"\n", model.toString())) {
                for (String[] key : keys) {
                    String test = p.file(key[0] + "ServiceTest");
                    assertTrue(
                            test.contains("`when`(repository.findById((any(" + key[2] + "::class.javaObjectType) ?: "
                                    + key[3] + ")))"),
                            architecture + "\n" + test);
                    assertFalse(test.contains("any(Integer::class"), architecture + "\n" + test);
                }
                String rung = p.file("RungServiceTest");
                assertTrue(known(rung, "io.acme.crm.domain.model", "Level"), rung);
            }
        }
    }

    private static final String LEVELS = String.join(
            "\n",
            "entity:",
            entity("Grade", "level: Level @id") + "enumeration:",
            "  Level:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(1) @code",
            "      name: string(10)",
            "    enum:",
            "      HIGH: H, high",
            "      LOW: L, low",
            "");

    /** Whether the file reaches the type: its own package, a wildcard, or one import of it. */
    private static boolean known(String text, String pkg, String type) {
        int imports = 0;
        for (String line : text.split("\n", -1)) {
            String l = line.replace(";", "").trim();
            if (l.equals("package " + pkg) || l.equals("import " + pkg + ".*")) return true;
            if (l.equals("import " + pkg + "." + type)) imports++;
        }
        return imports == 1;
    }

}
