package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A generated ApiErrors and an application's catch-all advice, both last in line, are said. */
public class AdviceOrderTest {

    private static final String GENERATED_LAST = "package a.web;\n"
            + "import io.elasticore.springboot3.validation.RequestShapeErrors;\n"
            + "@Order(Ordered.LOWEST_PRECEDENCE)\n"
            + "@RestControllerAdvice(basePackageClasses = ShopApiErrors.class)\n"
            + "@Import(RequestShapeErrors.class)\n"
            + "public class ShopApiErrors {\n"
            + "    @ExceptionHandler(EntityNotFoundException.class)\n"
            + "    ResponseEntity<?> notFound(EntityNotFoundException e) { return null; }\n"
            + "}\n";

    private static final String CATCH_ALL = "package a.support;\n"
            + "@RestControllerAdvice\n"
            + "public class CustomGlobalExceptionHandler {\n"
            + "    @ExceptionHandler(Throwable.class)\n"
            + "    ResponseEntity<?> any(Throwable t) { return null; }\n"
            + "}\n";

    private static List<String> clashes(String generated, String house) {
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put("src/main/java/a/web/ShopApiErrors.java", generated);
        sources.put("src/main/java/a/support/CustomGlobalExceptionHandler.java", house);
        return RulesGenRunner.adviceOrderClashes(sources);
    }

    @Test
    public void aCatchAllWithNoOrderTiesWithTheGeneratedAdvice() {
        List<String> out = clashes(GENERATED_LAST, CATCH_ALL);
        assertEquals(1, out.size(), out.toString());
        assertTrue(
                out.get(0)
                        .contains("src/main/java/a/support/CustomGlobalExceptionHandler.java answers every"
                                + " exception and is last in line, as src/main/java/a/web/ShopApiErrors.java is"),
                out.get(0));
        assertTrue(out.get(0).contains("@Order(Ordered.LOWEST_PRECEDENCE - 1)"), out.get(0));
        // The guide that says it: the rule guide's section (issue 486), not an env guide section that is not there.
        assertTrue(out.get(0).endsWith("(elasticore-rule-guide.md, API error responses)."), out.get(0));
        // Exception, RuntimeException, and the lowest order written out, tie as well.
        assertEquals(
                1,
                clashes(GENERATED_LAST, CATCH_ALL.replace("Throwable.class", "{Exception.class}"))
                        .size());
        assertEquals(
                1,
                clashes(
                                GENERATED_LAST,
                                CATCH_ALL
                                        .replace("Throwable.class", "value = RuntimeException.class")
                                        .replace(
                                                "@RestControllerAdvice",
                                                "@Order(Ordered.LOWEST_PRECEDENCE)\n@ControllerAdvice"))
                        .size());
    }

    @Test
    public void anOrderSettlesIt() {
        // The generated advice next to last, as it is generated now,
        assertTrue(clashes(GENERATED_LAST.replace("LOWEST_PRECEDENCE)", "LOWEST_PRECEDENCE - 1)"), CATCH_ALL)
                .isEmpty());
        // or the application's advice with an order of its own,
        assertTrue(clashes(GENERATED_LAST, "@Order(10)\n" + CATCH_ALL.substring(CATCH_ALL.indexOf('@')))
                .isEmpty());
        // or one that does not answer every exception.
        assertTrue(clashes(GENERATED_LAST, CATCH_ALL.replace("Throwable.class", "IllegalStateException.class"))
                .isEmpty());
        // A comment that says "class" or "@Order (" before the annotations does not hide them.
        String commented = GENERATED_LAST
                .replace("LOWEST_PRECEDENCE)", "LOWEST_PRECEDENCE - 1)")
                .replace("@Order(", "/** Handle one in this class. */\n// with no @Order (a catch-all)\n@Order(");
        assertTrue(clashes(commented, CATCH_ALL).isEmpty());
        // A project without a generated advice has nothing to say.
        assertTrue(clashes(CATCH_ALL.replace("CustomGlobalExceptionHandler", "ShopApiErrors"), CATCH_ALL)
                .isEmpty());
    }

    /** The generated ApiErrors a first 3.0 build writes, next to last, in the control package. */
    private static final String GENERATED = GENERATED_LAST
            .replace("package a.web;", "package com.acme.shop.control;")
            .replace("LOWEST_PRECEDENCE)", "LOWEST_PRECEDENCE - 1)");

    /** An envelope of the application's: no @Order, every controller (issue 486). */
    private static final String HOUSE = "package com.acme.web;\n"
            + "import org.springframework.web.bind.annotation.RestControllerAdvice;\n"
            + "/** With no @Order (written when it was the only advice). */\n"
            + "@RestControllerAdvice\n"
            + "public class HouseErrors {\n"
            + "    @ExceptionHandler(EntityNotFoundException.class)\n"
            + "    ResponseEntity<?> notFound(EntityNotFoundException e) { return null; }\n"
            + "}\n";

    private static List<String> answeredBefore(String house) {
        Map<String, String> written = new TreeMap<String, String>();
        written.put("src/main/java/com/acme/shop/control/ShopApiErrors.java", GENERATED);
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put("src/main/java/com/acme/web/HouseErrors.java", house);
        return RulesGenRunner.answeredBefore(written, sources);
    }

    /** A new generated ApiErrors answers before an advice of the application's that covers its package. */
    @Test
    public void aNewGeneratedAdviceAnswersBeforeOneWithNoOrder() {
        List<String> out = answeredBefore(HOUSE);
        assertEquals(1, out.size(), out.toString());
        assertEquals(
                "[elcore3] src/main/java/com/acme/web/HouseErrors.java: an advice of yours with no @Order (or the"
                        + " lowest) that covers com.acme.shop.control. This build adds ShopApiErrors there"
                        + " (src/main/java/com/acme/shop/control/ShopApiErrors.java) at"
                        + " @Order(Ordered.LOWEST_PRECEDENCE - 1): for the controllers in com.acme.shop.control and"
                        + " below, yours too, it answers first, so the exceptions it handles - not found, conflicts,"
                        + " invalid values - get its status and problem body, not yours. To keep yours, give"
                        + " HouseErrors @Order(Ordered.LOWEST_PRECEDENCE - 2), or switch the generated file off with"
                        + " suppress: [spring-api-errors] (elasticore-migration-guide.md).",
                out.get(0));
        // The lowest written out, a @ControllerAdvice, and one scoped over the package or under it: the same.
        for (String house : new String[] {
            HOUSE.replace("@RestControllerAdvice\n", "@Order(Ordered.LOWEST_PRECEDENCE)\n@ControllerAdvice\n"),
            HOUSE.replace("@RestControllerAdvice", "@RestControllerAdvice(\"com.acme\")"),
            HOUSE.replace(
                    "@RestControllerAdvice", "@RestControllerAdvice(basePackages = {\"com.acme.shop\", \"x.y\"})"),
            HOUSE.replace(
                    "@RestControllerAdvice", "@RestControllerAdvice(basePackages = [\"com.acme.shop.control.admin\"])"),
            HOUSE.replace("@RestControllerAdvice", "@RestControllerAdvice(basePackageClasses = com.acme.Root.class)"),
            HOUSE.replace("import org", "import com.acme.shop.ShopApp;\nimport org")
                    .replace("@RestControllerAdvice", "@RestControllerAdvice(basePackageClasses = [ShopApp::class])"),
            HOUSE.replace("@RestControllerAdvice", "@RestControllerAdvice(annotations = RestController.class)"),
            HOUSE.replace("package com.acme.web;", "package com.acme;")
                    .replace("@RestControllerAdvice", "@RestControllerAdvice(basePackageClasses = HouseErrors.class)")
        }) {
            assertEquals(1, answeredBefore(house).size(), house);
        }
    }

    @Test
    public void anOrderOfItsOwnOrAnotherPackageIsNotSaid() {
        // Ordered before the generated one, as the guide says to,
        assertTrue(answeredBefore(HOUSE.replace(
                        "@RestControllerAdvice", "@Order(Ordered.LOWEST_PRECEDENCE - 2)\n" + "@RestControllerAdvice"))
                .isEmpty());
        // scoped to other packages, or to types, or to another annotation,
        for (String scope : new String[] {
            "(\"com.acme.billing\")",
            "(basePackageClasses = HouseErrors.class)",
            "(assignableTypes = BillingController.class)",
            "(annotations = Internal.class)"
        }) {
            assertTrue(
                    answeredBefore(HOUSE.replace("@RestControllerAdvice", "@RestControllerAdvice" + scope))
                            .isEmpty(),
                    scope);
        }
        // or the generated file already there - nothing new is written.
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put("src/main/java/com/acme/web/HouseErrors.java", HOUSE);
        sources.put("src/main/java/com/acme/shop/control/ShopApiErrors.java", GENERATED);
        assertTrue(RulesGenRunner.answeredBefore(new TreeMap<String, String>(), sources)
                .isEmpty());
        // Another domain's generated ApiErrors is not the application's advice.
        Map<String, String> written = new TreeMap<String, String>();
        written.put("src/main/java/com/acme/shop/control/ShopApiErrors.java", GENERATED);
        Map<String, String> other = new TreeMap<String, String>();
        other.put(
                "src/main/java/com/acme/billing/control/BillingApiErrors.java",
                GENERATED_LAST
                        .replace("package a.web;", "package com.acme;")
                        .replace("ShopApiErrors", "BillingApiErrors"));
        assertTrue(RulesGenRunner.answeredBefore(written, other).isEmpty());
    }

    /** What Spring reads of the advice decides: its selectors, its handlers, its order, where it is. */
    @Test
    public void whatSpringReadsOfTheAdviceDecides() {
        // name selects nothing, and an empty selector neither: every controller.
        for (String scope : new String[] {"(name = \"houseErrors\")", "(basePackages = {})", "(basePackages = [])"}) {
            assertEquals(
                    1,
                    answeredBefore(HOUSE.replace("@RestControllerAdvice", "@RestControllerAdvice" + scope))
                            .size(),
                    scope);
        }
        // A scope written as a constant cannot be read: it may cover the package.
        List<String> may = answeredBefore(
                HOUSE.replace("@RestControllerAdvice", "@RestControllerAdvice(basePackages = AppPackages.WEB)"));
        assertEquals(1, may.size(), may.toString());
        assertTrue(
                may.get(0)
                        .contains(
                                "an advice of yours with no @Order (or the lowest) that may cover com.acme.shop.control"
                                        + " (its scope is not written out as package or class names). This build adds"),
                may.get(0));
        // A body envelope or a binder answers no exception; a ResponseEntityExceptionHandler does.
        String envelope = HOUSE.replace(
                        "    @ExceptionHandler(EntityNotFoundException.class)\n"
                                + "    ResponseEntity<?> notFound(EntityNotFoundException e) { return null; }\n",
                        "    @InitBinder void bind(WebDataBinder b) { }\n")
                .replace(
                        "public class HouseErrors {",
                        "public class HouseErrors implements ResponseBodyAdvice<Object> {");
        assertTrue(answeredBefore(envelope).isEmpty());
        assertEquals(
                1,
                answeredBefore(envelope.replace("implements", "extends ResponseEntityExceptionHandler implements"))
                        .size());
        // An order the source gives another way: Ordered implemented, @Priority.
        assertTrue(answeredBefore(
                        HOUSE.replace("public class HouseErrors {", "public class HouseErrors implements Ordered {"))
                .isEmpty());
        assertTrue(answeredBefore(HOUSE.replace("@RestControllerAdvice", "@Priority(1)\n@RestControllerAdvice"))
                .isEmpty());
        // The generated one's own order: a tie, which Spring settles in no set order.
        List<String> tied = answeredBefore(
                HOUSE.replace("@RestControllerAdvice", "@Order(Ordered.LOWEST_PRECEDENCE - 1)\n@RestControllerAdvice"));
        assertEquals(1, tied.size(), tied.toString());
        assertTrue(
                tied.get(0)
                                .contains("an advice of yours at @Order(Ordered.LOWEST_PRECEDENCE - 1), the generated"
                                        + " advice's own order, that covers com.acme.shop.control.")
                        && tied.get(0)
                                .contains("Spring consults the advice in no set order, so the exceptions it"
                                        + " handles - not found, conflicts, invalid values - may get its status"),
                tied.get(0));
        // A test's advice is not scanned by the application.
        Map<String, String> written = new TreeMap<String, String>();
        written.put("src/main/java/com/acme/shop/control/ShopApiErrors.java", GENERATED);
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put("src/test/java/com/acme/web/HouseErrors.java", HOUSE);
        assertTrue(RulesGenRunner.answeredBefore(written, sources).isEmpty());
    }

    /** One note for an advice, naming every new generated advice it meets. */
    @Test
    public void oneNoteForAnAdviceThatMeetsSeveral() {
        Map<String, String> written = new TreeMap<String, String>();
        written.put("src/main/java/com/acme/shop/control/ShopApiErrors.java", GENERATED);
        written.put(
                "src/main/java/com/acme/billing/control/BillingApiErrors.java",
                GENERATED
                        .replace("com.acme.shop.control", "com.acme.billing.control")
                        .replace("ShopApiErrors", "BillingApiErrors"));
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put("src/main/java/com/acme/web/HouseErrors.java", HOUSE);
        List<String> out = RulesGenRunner.answeredBefore(written, sources);
        assertEquals(1, out.size(), out.toString());
        assertTrue(
                out.get(0)
                        .contains("that covers com.acme.billing.control, com.acme.shop.control. This build adds"
                                + " BillingApiErrors (src/main/java/com/acme/billing/control/BillingApiErrors.java),"
                                + " ShopApiErrors (src/main/java/com/acme/shop/control/ShopApiErrors.java) there at"
                                + " @Order(Ordered.LOWEST_PRECEDENCE - 1): for the controllers in those packages and"
                                + " below, yours too, they answer first, so the exceptions they handle"),
                out.get(0));
        assertTrue(
                out.get(0)
                        .endsWith("switch the generated files off with suppress: [spring-api-errors]"
                                + " (elasticore-migration-guide.md)."),
                out.get(0));
    }

    /** What is generated now, Java and Kotlin, is next to last: no warning, build after build. */
    @Test
    public void theGeneratedAdviceIsNotFlagged() throws Exception {
        for (String tmpl : new String[] {"v3/apiErrors.tmpl", "kt/apiErrors.tmpl"}) {
            java.io.InputStream in = AdviceOrderTest.class.getResourceAsStream("/elasticore-template/" + tmpl);
            assertTrue(in != null, tmpl);
            String text;
            try {
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) bytes.write(buf, 0, n);
                text = new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            } finally {
                in.close();
            }
            String generated =
                    text.replaceAll("\\$\\{className\\}", "ShopApiErrors").replaceAll("\\$\\{[A-Za-z]+\\}", "x");
            assertTrue(clashes(generated, CATCH_ALL).isEmpty(), tmpl);
            // and the same file at the lowest precedence is still said.
            assertEquals(
                    1,
                    clashes(generated.replace("LOWEST_PRECEDENCE - 1", "LOWEST_PRECEDENCE"), CATCH_ALL)
                            .size(),
                    tmpl);
        }
    }
}
