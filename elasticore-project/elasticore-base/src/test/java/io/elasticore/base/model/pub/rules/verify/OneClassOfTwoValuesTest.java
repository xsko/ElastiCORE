package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A class is named after a type of the model, or after a value: a domain's name, an encryption policy, an event. Two
 * values may be one class name, and then one text is left of two. The build says it with both places: it stops where the
 * project does not compile, and warns where it does.
 */
public class OneClassOfTwoValuesTest extends ModulesProject {

    private static final Pattern WROTE = Pattern.compile("(?m)^\\s{2,}\\S+ +(\\S+/(\\w+)\\.java) {2}(?!SKIP)\\S");
    private static final String ONE_FILE = " are written as one file, ";

    private static String entity(String name, String meta, String field) {
        return "entity:\n  " + name + ":\n    meta: entity @root @dto @expose(20)" + meta
                + "\n    fields:\n      id: long @id @sequence\n" + "      note: string(20)" + field + "\n";
    }

    private static String port(String name) {
        return "port:\n  " + name
                + "Check:\n    meta: http @url(\"https://api.example.com\")\n    methods:\n      find:\n"
                + "        meta: method @get(\"/checks/{id}\")\n        params:\n          id: long\n        return: string\n";
    }

    /** A project whose module app has these domains; the domain of a path a/b has the packages of b. */
    private File domains(String mode, String config, String... namesAndModels) throws IOException {
        File project = project(mode, config, config);
        assertTrue(new File(project, "app/" + BLUEPRINT + "shop/env.yml").delete());
        assertTrue(new File(project, "app/" + BLUEPRINT + "shop/model/model.yml").delete());
        for (int i = 0; i < namesAndModels.length; i += 2) {
            String[] name = namesAndModels[i].split("/");
            String env = env(name[0], mode, config)
                    .replace("base: io.acme." + name[0] + "\n", "base: io.acme." + name[1] + "\n")
                    .replaceAll("    (dto|control): .*\n", "");
            for (int j = 2; j < name.length; j++) env += "    " + name[j] + ": io.acme.both\n";
            put(project, "app/" + BLUEPRINT + name[0] + "/env.yml", env);
            put(project, "app/" + BLUEPRINT + name[0] + "/model/model.yml", namesAndModels[i + 1]);
        }
        return project;
    }

    /** What the build says of two values, without its place in front. */
    private static List<String> said(String log) {
        List<String> out = new ArrayList<String>();
        for (String line : log.replaceAll("\u001b\\[\\d*m", "").split("\r?\n")) {
            if (line.contains(ONE_FILE) && !out.contains(line.trim())) out.add(line.trim());
        }
        return out;
    }

    /** The classes a run wrote more than once. */
    private static List<String> twice(String log) {
        Map<String, Integer> files = new TreeMap<String, Integer>();
        for (Matcher m = WROTE.matcher(log); m.find(); ) files.merge(m.group(1), 1, Integer::sum);
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, Integer> en : files.entrySet()) {
            String name = en.getKey().replaceAll(".*/|\\.java$", "");
            // One text in every domain.
            if (en.getValue() > 1 && !name.matches("(Page|Sort)ableObject")) out.add(name);
        }
        return out;
    }

    /** Every value a class is named from, twice: each class of the run that is written twice is one the build names. */
    @Test
    @DisplayName("of values that are one class name twice each, every file written twice is named by the build")
    void everyFileWrittenTwiceIsNamed() throws Exception {
        String[][] outputs = {
            {"jpa", "", "layered"},
            {"jpa", "    mapping: xml\n", "ddd"},
            {"jpa", "", "hexagonal"},
            {"mybatis", "", "layered"},
            {"mybatis", "", "hexagonal"},
            {"mongo", "", "layered"},
            {"mongo", "", "hexagonal"}
        };
        for (String[] out : outputs) {
            System.setProperty("elasticore.architecture", out[2]);
            boolean sql = !out[0].equals("mongo");
            File project = domains(
                    out[0],
                    out[1],
                    "shop-order/one",
                    entity("Sale", " @event(LinePlaced)", sql ? " @encrypt(policy=kms-pii)" : "") + port("Sale"),
                    "shopOrder/one",
                    entity("SaleLine", " @event(Placed)", sql ? " @encrypt(policy=kmsPii)" : "") + port("Line"));
            for (String domain : new String[] {"shop-order", "shopOrder"}) {
                File env = new File(project, "app/" + BLUEPRINT + domain + "/env.yml");
                put(
                        env,
                        read(env)
                                .replace(
                                        "  namespace:\n",
                                        "    outbox: true\n    httpPort: spring\n    archTest: true\n  namespace:\n"));
            }
            System.setProperty("elasticore.springBoot", "4");
            String log = run(() -> RulesGenRunner.run(new String[0]), project, 1, "core", "app");
            String said = String.join("\n", said(log));
            List<String> twice = twice(log);
            assertTrue(twice.contains("ShopOrderMapper") && twice.contains("ShopOrderHttpServices"), log);
            assertTrue(twice.contains("ShopOrderArchitectureTest"), log);
            assertEquals(!out[2].equals("layered"), twice.contains("ShopOrderOutboxRelay"), log);
            assertEquals(!out[2].equals("layered"), twice.contains("SaleLinePlacedEvent"), log);
            assertEquals(sql, twice.toString().contains("KmsPiiPolicy"), log);
            for (String name : twice) assertTrue(said.contains(name), name + " is not said: " + said);
        }
    }

    @Test
    @DisplayName(
            "two domain names of one name in Java stop the build where they share the mapper's or the helper's package,"
                    + " warn where they share the error handler's, and are left alone in packages of their own")
    void twoDomainNames() throws Exception {
        String one = entity("Ticket", "", "");
        String two = entity("Member", "", "");
        String[][] cases = {
            {"shop-order/one", "shopOrder/one", "ShopOrderMapper", "ShopOrderRepositoryHelper, ShopOrderApiErrors"},
            {"shopOrder/one", "shop-order/one", "ShopOrderMapper", "ShopOrderRepositoryHelper, ShopOrderApiErrors"},
            {"shop-order/a/dto", "shopOrder/b/dto", "ShopOrderMapper", null},
            {"shop-order/a/repository", "shopOrder/b/repository", "ShopOrderRepositoryHelper", null},
            {"shop-order/a/control", "shopOrder/b/control", "ShopOrderApiErrors", null},
            {"shop-order/a/entity", "shopOrder/b/entity", null, null},
            {"shop-order/a", "shopOrder/b", null, null}
        };
        for (String[] of : cases) {
            File project = domains("jpa", "", of[0], one, of[1], two);
            boolean stops = of[2] != null && !of[2].endsWith("ApiErrors");
            String log = run(() -> RulesGenRunner.run(new String[0]), project, stops ? 1 : 0, "core", "app");
            List<String> said = said(log);
            assertEquals(of[2] == null ? 0 : 1, said.size(), log);
            if (of[2] == null) continue;
            assertTrue(
                    said.get(0)
                            .matches(".*/env\\.yml:4: domainName shop\\S+ here and shop\\S+ in .*/env\\.yml:4"
                                    + ONE_FILE + "io\\.acme\\.[\\w.]+\\." + of[2]
                                    + ", and only one of them is left; .*rename one.*"),
                    said.get(0));
            assertEquals(of[3] != null, said.get(0).contains("the same goes for " + of[3] + "; "), said.get(0));
        }
    }

    @Test
    @DisplayName(
            "two policies of one class stop the build in two domains too, whichever is read first; one policy in both"
                    + " and two that differ do not")
    void twoPolicies() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String first : new String[] {"crm", "yard"}) {
                for (String[] of : new String[][] {{"phone", "phone"}, {"phone", "ssn"}, {"kms-pii", "kmsPii"}}) {
                    File project = domains(
                            mode,
                            "",
                            first + "/one",
                            entity("Ticket", "", " @encrypt(policy=" + of[0] + ")"),
                            "shop/one",
                            entity("Member", "", " @encrypt(policy=" + of[1] + ")"));
                    boolean stops = of[0].equals("kms-pii");
                    String log = run(() -> RulesGenRunner.run(new String[0]), project, stops ? 1 : 0, "core", "app");
                    List<String> said = said(log);
                    assertEquals(stops ? 1 : 0, said.size(), log);
                    if (!stops) continue;
                    // Both places are named: the one read later, and the one before it.
                    assertTrue(
                            said.get(0)
                                    .matches(
                                            ".*/model\\.yml:6: \\[\\w+] \\w+\\.note: @encrypt\\(policy=[\\w-]+\\) here and"
                                                    + " \\[\\w+] \\w+\\.note: @encrypt\\(policy=[\\w-]+\\) in .*/model\\.yml:6"
                                                    + ONE_FILE
                                                    + "io\\.acme\\.one\\.[\\w.]*KmsPiiPolicy\\w+, and only one of them is left; name one bean otherwise"),
                            said.get(0));
                }
            }
        }
    }

    @Test
    @DisplayName("two events of one class: a warning where the class takes the same values, else the build stops")
    void twoEvents() throws Exception {
        System.setProperty("elasticore.architecture", "hexagonal");
        String sale = entity("Sale", " @event(LinePlaced)", "");
        String carrying = entity("Sale", " @event(LinePlaced(note))", "");
        String line = entity("SaleLine", " @event(Placed)", "");
        for (String carries : Arrays.asList(sale, carrying)) {
            int code = carries.equals(sale) ? 0 : 1;
            List<File> projects = Arrays.asList(
                    domains("jpa", "", "shop/shop", carries + line.substring(line.indexOf('\n') + 1)),
                    domains("jpa", "", "crm/one", carries, "shop/one", line),
                    domains("mongo", "", "yard/one", carries, "shop/one", line));
            for (File project : projects) {
                String log = run(() -> RulesGenRunner.run(new String[0]), project, code, "core", "app");
                List<String> said = said(log);
                assertEquals(1, said.size(), log);
                assertTrue(
                        said.get(0).contains("SaleLine: @event(Placed)")
                                && said.get(0).contains("Sale: @event(LinePlaced)"),
                        said.get(0));
                assertEquals(3, said.get(0).split("model\\.yml:|SaleLinePlacedEvent, ", -1).length - 1, said.get(0));
                assertEquals(code == 0, said.get(0).contains("a listener cannot tell them"), said.get(0));
                assertTrue(code == 1 || log.contains("DSL validation warnings"), log);
            }
        }
        // Packages of their own, and the layered code, which writes no event.
        File apart = domains("jpa", "", "crm/crm", carrying, "shop/shop", line);
        String log = run(() -> RulesGenRunner.run(new String[0]), apart, 0, "core", "app");
        assertFalse(log.contains(ONE_FILE), log);
        System.setProperty("elasticore.architecture", "layered");
        File layered = domains("jpa", "", "crm/one", carrying, "shop/one", line);
        log = run(() -> RulesGenRunner.run(new String[0]), layered, 0, "core", "app");
        assertFalse(log.contains(ONE_FILE), log);
    }
}
