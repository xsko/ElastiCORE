package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Code of the developer's that sets a @readonly / @noinput field on a DTO, which
 * the 2.x mapper copied to the entity and the 3.0 mapper does not (issue 487):
 * said with its line, on a variable of the DTO's type only, and never on the
 * lines 2.x generated.
 */
public class ServerSetWritesTest {

    private static Map<String, Set<String>> fields() {
        Map<String, Set<String>> out = new TreeMap<String, Set<String>>();
        out.put("DeptDTO", new TreeSet<String>(Arrays.asList("deptCd")));
        out.put("EmpDTO", new TreeSet<String>(Arrays.asList("grade")));
        return out;
    }

    private static List<String> writes(String path, String text, String base) {
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put(path, text);
        Map<String, String> bases = new TreeMap<String, String>();
        if (base != null) bases.put(path, base);
        return RulesGenRunner.serverSetWrites(fields(), sources, bases);
    }

    private static final String REGISTRAR = String.join(
            "\n",
            "package a.service;",
            "",
            "public class DeptRegistrar {",
            "    /** Registers a department,",
            "     *  numbering it. */",
            "    public DeptDTO register(DeptDTO input, Dept entity) {",
            "        entity.setDeptCd(\"0000\"); // the entity: what the 3.0 code wants",
            "        input.setDeptCd(next());",
            "        if (input.getDeptCd() == null) return null;",
            "        input.setDeptNm(\"Sales\");",
            "        return service.save(input);",
            "    }",
            "}",
            "");

    @Test
    public void aSetterOnAVariableOfTheDtosTypeIsSaidWithItsLine() {
        List<String> out = writes("src/main/java/a/service/DeptRegistrar.java", REGISTRAR, null);
        assertEquals(1, out.size(), out.toString());
        assertEquals(
                "[elcore3] src/main/java/a/service/DeptRegistrar.java: sets deptCd (line 8) on a DeptDTO - @readonly"
                        + " / @noinput, which the 3.0 code does not copy from a DTO to the entity: save and update no"
                        + " longer store what is set there. Check each; a value the server decides goes on the entity,"
                        + " in the service's beforeSave(entity, request) (elasticore-migration-guide.md).",
                out.get(0));
    }

    @Test
    public void javaAndKotlinDeclarationsAndAssignments() {
        // var, a for loop, a Kotlin parameter, a Kotlin val: each a DTO variable.
        String java = "class A {\n void a() {\n  var d = new DeptDTO();\n  d.setDeptCd(\"1\");\n"
                + "  for (EmpDTO e : all) e . setGrade ( \"A\" );\n }\n}\n";
        List<String> out = writes("A.java", java, null);
        assertEquals(2, out.size(), out.toString());
        assertTrue(out.get(0).contains("A.java: sets deptCd (line 4) on a DeptDTO"), out.get(0));
        assertTrue(out.get(1).contains("A.java: sets grade (line 5) on a EmpDTO"), out.get(1));
        String kotlin = "class K {\n fun k(dto: DeptDTO) {\n  dto.deptCd = \"1\"\n  if (dto.deptCd == \"2\") return\n"
                + "  val e = EmpDTO()\n  e.grade = \"A\"\n }\n}\n";
        out = writes("K.kt", kotlin, null);
        assertEquals(2, out.size(), out.toString());
        assertTrue(out.get(0).contains("K.kt: sets deptCd (line 3) on a DeptDTO"), out.get(0));
        assertTrue(out.get(1).contains("K.kt: sets grade (line 6) on a EmpDTO"), out.get(1));
    }

    @Test
    public void everyFieldOfTheDtoInOnePassAndOnlyWhereItIsNamed() {
        Map<String, Set<String>> fields = new TreeMap<String, Set<String>>();
        fields.put("DeptDTO", new TreeSet<String>(Arrays.asList("deptCd", "code")));
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put(
                "C.java",
                "class C {\n void c(DeptDTO d) {\n  d.setCode(\"1\"); d.setDeptCd(\"2\");\n  d.code = \"3\";\n }\n}\n");
        // Never names DeptDTO: not read, whatever it sets.
        sources.put("Other.java", "class Other { void o(EmpDTO d) { d.setCode(\"1\"); } }\n");
        List<String> out = RulesGenRunner.serverSetWrites(fields, sources, new TreeMap<String, String>());
        assertEquals(1, out.size(), out.toString());
        assertTrue(
                out.get(0)
                        .startsWith(
                                "[elcore3] C.java: sets code (line 3), deptCd (line 3), code (line 4) on a DeptDTO"),
                out.get(0));
    }

    @Test
    public void notOnOtherObjectsFieldsOrGeneratedLines() {
        // The entity's setter, a field the DTO keeps, another DTO's field, a type the source never names.
        String other = "class B {\n void b(Dept entity, DeptDTO dto, EmpDTO emp) {\n  entity.setDeptCd(\"1\");\n"
                + "  dto.setDeptNm(\"x\");\n  emp.setDeptCd(\"1\");\n  item.setGrade(\"A\");\n }\n}\n";
        assertTrue(writes("B.java", other, null).isEmpty());
        // A file 2.x generated: its own lines are not the developer's; one added to it is, its declaration generated.
        String base = "public class DeptCoreService {\n    public DeptDTO save(DeptDTO dto) {\n"
                + "        dto.setDeptCd(dto.getDeptCd());\n        return dto;\n    }\n}\n";
        assertTrue(writes("DeptCoreService.java", base, base).isEmpty());
        String edited = base.replace("        return dto;", "        dto.setDeptCd(next());\n        return dto;");
        List<String> out = writes("DeptCoreService.java", edited, base);
        assertEquals(1, out.size(), out.toString());
        assertTrue(out.get(0).contains("sets deptCd (line 4) on a DeptDTO"), out.get(0));
    }
}
