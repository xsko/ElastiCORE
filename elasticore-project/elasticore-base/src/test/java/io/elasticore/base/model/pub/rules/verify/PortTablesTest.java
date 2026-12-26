package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The tables a database port's SQL names: the port guide's first example reads orders, which is no entity. */
class PortTablesTest {

    private static String model(String more) {
        return "entity:\n  PurchaseOrder:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      orderId: long @id @sequence\n      name: string(20)\n"
                + "port:\n  OrderDbService:\n    meta: dbms @datasource(\"order\")\n    methods:\n"
                + "      names:\n        params:\n          status: string\n        return: List<string>\n"
                + "        query: SELECT order_name FROM legacy_orders WHERE status = :status\n" + more
                + "      own:\n        params:\n          name: string\n        return: long\n"
                + "        query: SELECT COUNT(*) FROM purchase_order WHERE name = :name\n" + more;
    }

    @Test
    @DisplayName(
            "a table that is no entity, and one whose entity is called otherwise, are read where nothing says JPQL")
    void aTableNeedBeNoEntity() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String more : new String[] {"", "        nativeQuery: true\n"}) {
                    try (GeneratedProject p = GeneratedProject.of("layered", language, mode, "3", "", model(more))) {
                        assertEquals(0, p.code, mode + language + p.log);
                        assertTrue(p.file("OrderDbService").contains("names("), p.file("OrderDbService"));
                    }
                }
            }
        }
    }

    /** The types of the DSL guide's table, and the class each is in Java. */
    private static final String[][] VALUES = {
        {"string", "String"},
        {"text", "String"},
        {"longtext", "String"},
        {"clob", "String"},
        {"html", "String"},
        {"json", "String"},
        {"int", "Integer"},
        {"long", "Long"},
        {"biginteger", "java.math.BigInteger"},
        {"quantity", "io.elasticore.springboot3.domain.Quantity"},
        {"decimal", "java.math.BigDecimal"},
        {"bigdecimal", "java.math.BigDecimal"},
        {"money", "io.elasticore.springboot3.domain.Money"},
        {"float", "Float"},
        {"double", "Double"},
        {"boolean", "Boolean"},
        {"date", "java.time.LocalDate"},
        {"time", "java.time.LocalTime"},
        {"datetime", "java.time.LocalDateTime"},
        {"timestamp", "java.time.Instant"},
        {"blob", "byte[]"},
    };

    @Test
    @DisplayName("a list of each value type of the DSL, and one value of it, is written as the class a field of it has")
    void everyValueInAList() throws Exception {
        StringBuilder methods = new StringBuilder();
        for (String[] value : VALUES) {
            for (String type : new String[] {value[0], "List<" + value[0] + ">"}) {
                methods.append("      ")
                        .append(type.equals(value[0]) ? "one" : "all")
                        .append(value[0]);
                methods.append(":\n        params:\n          name: string\n        return: ")
                        .append(type);
                methods.append("\n        query: SELECT a FROM legacy_orders WHERE name = :name\n");
            }
        }
        for (String mode : new String[] {"jpa", "mybatis"}) {
            try (GeneratedProject p = GeneratedProject.of("layered", "java", mode, "3", "", model("") + methods)) {
                assertEquals(0, p.code, p.log);
                String port = p.file("OrderDbService");
                for (String[] value : VALUES) {
                    assertTrue(port.contains(value[1] + " one" + value[0] + "("), value[0] + "\n" + port);
                    assertTrue(port.contains("List<" + value[1] + "> all" + value[0] + "("), value[0] + "\n" + port);
                }
            }
        }
    }

    @Test
    @DisplayName("JPQL names entities: one the domain does not have is said with its line")
    void jpqlNamesEntities() throws Exception {
        try (GeneratedProject p =
                GeneratedProject.of("layered", "java", "jpa", "3", "", model("        nativeQuery: false\n"))) {
            assertEquals(1, p.code, p.log);
            assertTrue(p.log.contains("OrderDbService.names: its query reads legacy_orders"), p.log);
        }
    }
}
