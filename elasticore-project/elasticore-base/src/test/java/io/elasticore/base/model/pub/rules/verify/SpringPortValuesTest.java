package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** httpPort: spring - a date, an enumeration or a UUID goes where the port runtime sends it, as the text it sends. */
public class SpringPortValuesTest {

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  Grade:",
            "    meta: enum @json(code)",
            "    fields:",
            "      code: string(6)",
            "    enum:",
            "      GOLD: gold",
            "      SILVER: silver",
            "dto:",
            "  VisitDTO:",
            "    meta: dto",
            "    fields:",
            "      word: string(9)",
            "port:",
            "  DayPort:",
            "    meta: http @url(\"http://localhost:1\")",
            "    methods:",
            "      find:",
            "        meta: method @get(\"/days/{day}/{grade}/{id}\")",
            "        params:",
            "          day: date",
            "          grade: Grade",
            "          id: java.util.UUID",
            "        return: VisitDTO",
            "      search:",
            "        meta: method @get(\"/days\")",
            "        params:",
            "          day: date",
            "          at: timestamp",
            "          word: string",
            "          cond: VisitDTO",
            "        return: VisitDTO",
            "      send:",
            "        meta: method @post(\"/days\")",
            "        params:",
            "          day: date",
            "          body: VisitDTO @body",
            "        return: VisitDTO",
            "      two:",
            "        meta: method @post(\"/two\")",
            "        params:",
            "          day: date",
            "          grade: Grade",
            "        return: VisitDTO",
            "      one:",
            "        meta: method @post(\"/one\")",
            "        params:",
            "          grade: Grade",
            "        return: VisitDTO",
            "      drop:",
            "        meta: method @delete(\"/days/{day}\")",
            "        params:",
            "          day: date",
            "        return: void",
            "      all:",
            "        meta: method @post(\"/all\")",
            "        params:",
            "          days: List<date>",
            "        return: VisitDTO",
            "");

    private static String port(String language) throws Exception {
        try (GeneratedProject p =
                GeneratedProject.of("hexagonal", language, "jpa", "4", "    httpPort: spring\n", MODEL)) {
            assertEquals(0, p.code, p.log);
            assertFalse(p.log.contains("stays on the ElastiCORE port runtime"), p.log);
            return p.file("DayPort").replaceAll("\\s+", " ");
        }
    }

    private static void has(String port, String... lines) {
        for (String line : lines) assertTrue(port.contains(line), line + "\n" + port);
    }

    @Test
    @DisplayName("in Java")
    public void java() throws Exception {
        String port = port("java");
        has(
                port,
                "default VisitDTO find(java.time.LocalDate day, Grade grade, java.util.UUID id) {"
                        + " return findExchange(HttpQuery.text(day), HttpQuery.text(grade), HttpQuery.text(id)); }",
                "VisitDTO findExchange(@PathVariable(\"day\") String day, @PathVariable(\"grade\") String grade,"
                        + " @PathVariable(\"id\") String id);",
                "return searchExchange(HttpQuery.text(day), HttpQuery.text(at), word, HttpQuery.of(cond));",
                "VisitDTO searchExchange(@RequestParam(name = \"day\", required = false) String day,"
                        + " @RequestParam(name = \"at\", required = false) String at,"
                        + " @RequestParam(name = \"word\", required = false) String word,"
                        + " @RequestParam MultiValueMap<String, String> ecQuery);",
                "return sendExchange(HttpQuery.text(day), body);",
                "VisitDTO sendExchange(@RequestParam(name = \"day\", required = false) String day,"
                        + " @RequestBody(required = false) VisitDTO body);",
                "return twoExchange(HttpQuery.text(day), HttpQuery.text(grade));",
                // The one thing a POST has to send is its body, and a list is an object.
                "VisitDTO one(@RequestBody(required = false) Grade grade);",
                "VisitDTO all(@RequestBody(required = false) List<",
                "\"drop\", dropExchange(HttpQuery.text(day)));",
                "dropExchange(@PathVariable(\"day\") String day);");
    }

    @Test
    @DisplayName("in Kotlin")
    public void kotlin() throws Exception {
        String port = port("kotlin");
        has(
                port,
                "= findExchange(HttpQuery.text(day), HttpQuery.text(grade), HttpQuery.text(id))",
                "fun findExchange(@PathVariable(\"day\") day: String, @PathVariable(\"grade\") grade: String,"
                        + " @PathVariable(\"id\") id: String): VisitDTO?",
                "= searchExchange(HttpQuery.text(day), HttpQuery.text(at), word, HttpQuery.of(cond))",
                "= sendExchange(HttpQuery.text(day), body)",
                "= twoExchange(HttpQuery.text(day), HttpQuery.text(grade))",
                "fun one(@RequestBody(required = false) grade: Grade): VisitDTO?",
                "\"drop\", dropExchange(HttpQuery.text(day)))");
    }
}
