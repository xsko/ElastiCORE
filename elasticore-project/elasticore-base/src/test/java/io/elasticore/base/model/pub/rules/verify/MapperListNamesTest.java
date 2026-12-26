package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The list methods of an entity's second DTO have a number, toItem2List, which an entity called Item2 has for its first.
 * Every method the mapper declares is read off the output, as a compiler tells them apart: the name and the types without
 * their arguments.
 */
class MapperListNamesTest {

    private static final Pattern METHOD =
            Pattern.compile("(?m)^\\s*(?:public|private|protected)? ?static [^=;(]*?(\\w+)\\(([^)]*)\\)\\s*\\{");

    private static String entity(String name, String meta) {
        return "  " + name + ":\n    meta: entity " + meta + " @dto\n    fields:\n      id: long @id @sequence\n"
                + "      name: string(20)\n";
    }

    private static String dto(String name, String entity) {
        return "  " + name + ":\n    meta: dto @template(" + entity + ")\n    fields:\n      name: string(20)\n";
    }

    private static String model(String... names) {
        StringBuilder entities = new StringBuilder("entity:\n");
        StringBuilder dtos = new StringBuilder("dto:\n");
        for (String name : names) {
            entities.append(entity(name, "@root @editable @expose(20)"));
            dtos.append(dto(name + "BriefDTO", name)).append(dto(name + "LongDTO", name));
        }
        return entities.toString() + dtos;
    }

    /** The methods, how often each is declared. */
    private static Map<String, Integer> declared(String mapper) {
        Map<String, Integer> methods = new TreeMap<String, Integer>();
        Matcher m = METHOD.matcher(mapper);
        while (m.find()) {
            String types = m.group(2)
                    .replaceAll("<[^<>]*(?:<[^<>]*>[^<>]*)*>", "")
                    .replaceAll("\\s+\\w+\\s*(?=,|$)", "")
                    .replaceAll("\\s", "");
            methods.merge(m.group(1) + "(" + types + ")", 1, Integer::sum);
        }
        return methods;
    }

    private static void eachOnce(String mapper, String at) {
        Map<String, Integer> methods = declared(mapper);
        assertTrue(methods.size() > 20, at + ": " + methods);
        for (Map.Entry<String, Integer> method : methods.entrySet())
            assertEquals(1, method.getValue(), at + " " + method.getKey());
    }

    @Test
    @DisplayName("no mapper has a method twice, where an entity is called as another with a number")
    void noMethodTwice() throws Exception {
        String[][] models = {{"Item", "Item2"}, {"Item2", "Item", "Item3"}, {"Plan1", "Plan12", "Plan"}};
        for (String[] names : models) {
            String model = model(names);
            for (String store : new String[] {"jpa", "mybatis", "mongo"}) {
                for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                    try (GeneratedProject p = GeneratedProject.ok(architecture, "java", store, "", model)) {
                        eachOnce(p.file("CrmMapper"), String.join(" ", names) + " " + store + " " + architecture);
                    }
                }
            }
            try (GeneratedProject p = GeneratedProject.twoX("jpa", "", model)) {
                eachOnce(p.file("CrmMapper"), String.join(" ", names) + " 2.x");
            }
        }
    }

    @Test
    @DisplayName(
            "a number nothing else has stays, an entity without a DTO and an embeddable of the 2.x output included")
    void aFreeNumberStays() throws Exception {
        String second = "  Item2:\n    meta: entity %s\n    fields:\n      id: long%s\n";
        String[] free = {
            model("Item", "Other"),
            model("Item").replace("dto:\n", String.format(second, "@root", " @id @sequence") + "dto:\n"),
            model("Item").replace("dto:\n", String.format(second, "@embeddable @dto", "") + "dto:\n")
        };
        for (int i = 0; i < free.length; i++) {
            try (GeneratedProject p = GeneratedProject.twoX("jpa", "", free[i])) {
                Map<String, Integer> methods = declared(p.file("CrmMapper"));
                assertTrue(methods.containsKey("toItem2List(List)"), i + ": " + methods);
                assertTrue(methods.containsKey("toItem3List(List)"), i + ": " + methods);
            }
            if (i == 2) continue;
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", free[i])) {
                Map<String, Integer> methods = declared(p.file("CrmMapper"));
                assertTrue(methods.containsKey("toItem2List(List)"), i + ": " + methods);
                assertTrue(methods.containsKey("toItem3List(List)"), i + ": " + methods);
            }
        }
    }
}
