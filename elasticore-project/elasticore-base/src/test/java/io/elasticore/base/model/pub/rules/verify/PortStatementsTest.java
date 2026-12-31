package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.base.PortStatements;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** A database port's method runs as its SQL says, and SQL that asks for what the method does not have is said. */
public class PortStatementsTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "INSERT INTO t (a) VALUES (:a)",
                "  -- select first\n update t set output = 1",
                "/* if:x */\nDELETE FROM t",
                "MERGE INTO t USING (SELECT 1) s ON (1 = 1) WHEN MATCHED THEN UPDATE SET a = 1",
                "REPLACE INTO t (a) VALUES (1)",
                "WITH old AS (SELECT id FROM t), b(x) AS (SELECT 1) DELETE FROM t WHERE id IN (SELECT id FROM old)"
            })
    public void aWrite(String sql) {
        assertEquals(Boolean.TRUE, PortStatements.writes(sql));
        assertTrue(PortStatements.writes(sql, "find"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "SELECT count(*) FROM t",
                "SELECT a FROM t FOR UPDATE",
                "with x as (select 1) select * from x",
                "SELECT 'insert', updated FROM t -- delete"
            })
    public void aQuery(String sql) {
        assertEquals(Boolean.FALSE, PortStatements.writes(sql));
        assertFalse(PortStatements.writes(sql, "findUpdated"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "INSERT INTO t (a) VALUES (1) RETURNING id",
                "INSERT INTO t (a) OUTPUT inserted.id VALUES (1)",
                "CALL refresh()",
                "${statement}",
                "(SELECT 1) UNION (SELECT 2)",
                ""
            })
    public void theNameDecides(String sql) {
        assertNull(PortStatements.writes(sql));
        assertTrue(PortStatements.writes(sql, "insertIt"));
        assertFalse(PortStatements.writes(sql, "find"));
    }

    private static final String MODEL = String.join(
            "\n",
            "dto:",
            "  ItemInput:",
            "    meta: dto",
            "    fields:",
            "      code: string(20)",
            "      madeOn: date",
            "  ItemRow:",
            "    meta: dto",
            "    fields:",
            "      code: string(20)",
            "port:",
            "  ItemPort:",
            "    meta: dbms",
            "    methods:",
            method("addItem", "input: ItemInput", "int", "INSERT INTO item (code) VALUES (:code)"),
            method("addMany", "items: list<ItemInput>", "long", "INSERT INTO item (code) VALUES (:code)"),
            method("dropAll", "input: ItemInput", "void", "DELETE FROM item WHERE code = :code"),
            method("countUpdated", "code: string", "int", "SELECT COUNT(*) FROM item WHERE code = :code"),
            method(
                    "codes",
                    "input: ItemInput",
                    "List<ItemRow>",
                    "SELECT code FROM item WHERE a = ':x' AND t = '1'::text -- :y ?"),
            "");

    private static String method(String name, String param, String answer, String sql) {
        return "      " + name + ":\n        params:\n          " + param + "\n        return: " + answer
                + "\n        query: |\n          " + sql;
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, java", "layered, kotlin", "ddd, kotlin"})
    @DisplayName("the mapper runs each statement as what it is")
    public void theMapperRunsEachAsItIs(String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "mybatis", "", MODEL)) {
            String xml = p.named("ItemPortMapper.xml");
            assertTrue(xml.contains("<insert id=\"addItem\""), xml);
            assertTrue(xml.contains("<insert id=\"addMany\""), xml);
            assertTrue(xml.contains("<delete id=\"dropAll\""), xml);
            assertTrue(xml.contains("<select id=\"countUpdated\""), xml);
            String adapter = p.file("ItemPortAdapter");
            assertTrue(
                    adapter.contains(
                            "kotlin".equals(language) ? "return portTotal.toLong()" : "return (long) portTotal;"),
                    adapter);
            assertFalse(p.log.contains("[elcore3] port "), p.log);
        }
    }

    @ParameterizedTest
    @CsvSource({"jpa, java", "mybatis, java", "jpa, kotlin"})
    @DisplayName("SQL that asks for what the method does not have is said")
    public void whatIsMissingIsSaid(String mode, String language) throws Exception {
        String wrong = MODEL
                + method("typo", "input: ItemInput", "List<ItemRow>", "SELECT code FROM item WHERE code = :itemCode")
                + "\n" + method("mark", "input: ItemInput", "List<ItemRow>", "SELECT code FROM item WHERE code = ?")
                + "\n"
                + method("line", "input: ItemInput", "List<ItemRow>", "SELECT code FROM item WHERE 1 = 1 /* if:cod */")
                + "\n" + method("answered", "input: ItemInput", "string", "DELETE FROM item WHERE code = :code")
                + "\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", language, mode, "", wrong)) {
            String log = p.log;
            assertTrue(log.contains("ItemPort.typo asks for itemCode in its SQL, and ItemInput has no field"), log);
            assertTrue(log.contains("ItemPort.mark has a ? in its SQL"), log);
            assertTrue(log.contains("ItemPort.line asks for cod in its SQL"), log);
            assertTrue(log.contains("ItemPort.answered changes rows and answers String"), log);
        }
    }

    @Test
    @DisplayName("over MyBatis a method without a return answers as its interface says")
    public void withoutAReturn() throws Exception {
        String model = MODEL + method("moveAll", "code: string", "X", "UPDATE item SET code = :code") + "\n"
                + method("total", "code: string", "X", "SELECT COUNT(*) FROM item WHERE code = :code") + "\n";
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "mybatis", "", model.replace("        return: X\n", ""))) {
            for (String name : new String[] {"moveAll", "total"}) {
                String said = p.lines("ItemPort.java", " " + name + "(").get(0);
                String type = said.substring(0, said.indexOf(' '));
                assertTrue(p.file("ItemPortAdapter").contains("public " + type + " " + name + "("), said);
            }
        }
    }

    @Test
    @DisplayName("a value the method does not take is said over JPA, where NULL would be bound")
    public void aParameterIsMissing() throws Exception {
        String wrong =
                MODEL + method("one", "code: string", "int", "SELECT COUNT(*) FROM item WHERE code = :cod") + "\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", wrong)) {
            assertTrue(p.log.contains("ItemPort.one asks for cod in its SQL, and the method has no parameter"), p.log);
        }
    }
}
