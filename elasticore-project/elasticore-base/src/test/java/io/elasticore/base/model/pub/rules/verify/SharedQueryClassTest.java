package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Q is one class of a package. Domains whose entities are in one package - over mapping: xml, whose repositories are -
 * share it: it names the entities of all of them, and the same ones whichever domain a run generates. CheckedRun asks of
 * every run here that no file is written twice with two texts.
 */
public class SharedQueryClassTest extends ModulesProject {

    private static final String TICKET = String.join(
            "\n",
            "entity:",
            "  Ticket:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      ticketId: long @id @sequence",
            "      title: string(30)",
            "");

    private static final String WITH_TICKET = MEMBER + "      ticket: Ticket @ManyToOne\n";

    private static final String[][] OUTPUTS = {{"java", ""}, {"java", "    mapping: xml\n"}};

    /** A project whose module app has these domains, in one package: name, model, name, model. */
    private File shared(String language, String config, String... domains) throws IOException {
        File project = project("jpa", config, config);
        assertTrue(new File(project, "app/" + BLUEPRINT + "shop/env.yml").delete());
        assertTrue(new File(project, "app/" + BLUEPRINT + "shop/model/model.yml").delete());
        for (int i = 0; i < domains.length; i += 2) {
            domain(project, "app", domains[i], config, "io.acme.all", domains[i + 1]);
        }
        System.setProperty("elasticore.language", language);
        return project;
    }

    private static void domain(File project, String module, String name, String config, String base, String model)
            throws IOException {
        String env = env(name, "jpa", config)
                .replace("base: io.acme." + name + "\n", "base: " + base + "\n")
                .replaceAll("    (dto|control): .*\n", "");
        put(project, module + "/" + BLUEPRINT + name + "/env.yml", env);
        put(project, module + "/" + BLUEPRINT + name + "/model/model.yml", model);
    }

    private static String q(File project, String module, String language) throws IOException {
        return read(find(project, module, language.equals("java") ? "Q.java" : "Q.kt"));
    }

    /** Whether a Q has the nested type of an entity, once. */
    private static boolean names(String q, String entity) {
        return Pattern.compile("class [$Q]" + entity + "\\b").split(q, -1).length == 2;
    }

    /** Runs of some of the domains: -Pdomain. */
    private String only(File project, String domain) throws Exception {
        System.setProperty("elasticore.domain", domain);
        try {
            return run(project, 0, "core", "app");
        } finally {
            System.clearProperty("elasticore.domain");
        }
    }

    @Test
    @DisplayName("one Q names the entities of both domains, a relation goes on from the one's to the other's, and the"
            + " build is as it was built")
    void bothDomainsAreInIt() throws Exception {
        for (String[] out : OUTPUTS) {
            File project = shared(out[0], out[1], "crm", TICKET, "shop", WITH_TICKET);
            String log = run(project, 0, "core", "app");
            String q = q(project, "app", out[0]);
            assertTrue(names(q, "Ticket") && names(q, "Member"), q);
            String on = out[0].equals("java") ? "$Ticket<T> ticket()" : "fun ticket(): QTicket<T>";
            assertTrue(q.contains(on), q);
            // The Club of a package of its own is reached through the Q there.
            assertTrue(
                    Pattern.compile("io\\.acme\\.base\\.\\S*Q\\.[$Q]Club")
                            .matcher(q)
                            .find(),
                    q);
            assertTrue(log.contains("SKIP(written with shop, which shares it)"), log);

            Map<String, String> built = snapshot(project);
            System.setProperty("elasticore.validate", "true");
            log = run(project, 0, "core", "app");
            assertFalse(log.contains("STALE"), log);
            System.clearProperty("elasticore.validate");
            log = run(project, 0, "core", "app");
            assertUnchanged(built, project, log);
            assertTrue(log.contains("=== elcore3: 0 written"), log);
        }
    }

    @Test
    @DisplayName("a domain that is written last and has an @abstract entity alone leaves the Q of the others")
    void aLastDomainWithoutATable() throws Exception {
        String stamped = "entity:\n  Stamped:\n    meta: entity @abstract\n    fields:\n      note: string(20)\n";
        for (String architecture : new String[] {"layered", "hexagonal"}) {
            for (String[] of : new String[][] {
                {"a", TICKET, "b", WITH_TICKET, "z", stamped}, {"a", TICKET, "z", stamped}, {"a", stamped, "z", TICKET}
            }) {
                System.setProperty("elasticore.architecture", architecture);
                File project = shared("java", "", of);
                run(project, 0, "core", "app");
                String q = q(project, "app", "java");
                assertTrue(names(q, "Ticket"), q);
                assertEquals(of.length == 6, names(q, "Member"), q);
            }
        }
    }

    @Test
    @DisplayName("a run of one domain writes the same Q, with what changed in the other one")
    void oneDomainAloneWritesAll() throws Exception {
        for (String[] out : OUTPUTS) {
            File project = shared(out[0], out[1], "crm", TICKET, "shop", WITH_TICKET);
            run(project, 0, "core", "app");
            put(project, "app/" + BLUEPRINT + "crm/model/model.yml", TICKET + "      phone: string(20)\n");
            only(project, "crm");
            String q = q(project, "app", out[0]);
            assertTrue(names(q, "Member") && q.contains("\"phone\""), q);
            only(project, "shop");
            assertEquals(q, q(project, "app", out[0]));
            run(project, 0, "core", "app");
            assertEquals(q, q(project, "app", out[0]));

            // A domain without an entity has no part in it.
            put(
                    project,
                    "app/" + BLUEPRINT + "crm/model/model.yml",
                    "dto:\n  NoteDTO:\n    meta: dto\n    fields:\n" + "      text: string(30)\n");
            put(project, "app/" + BLUEPRINT + "shop/model/model.yml", MEMBER);
            run(project, 0, "core", "app");
            q = q(project, "app", out[0]);
            assertTrue(names(q, "Member") && !q.contains("Ticket"), q);
        }
    }

    @Test
    @DisplayName(
            "of two entities of one name Q names the one whose class is on disk, whichever domain was generated last")
    void theClassOnDisk() throws Exception {
        String pet = customer("petName", "Cage");
        String xyz = customer("xyzName", "Desk");
        for (String[] of : new String[][] {{"pet", "xyz"}, {"zpet", "xyz"}}) {
            File project = shared(
                    "java",
                    "",
                    of[0],
                    pet,
                    of[1],
                    xyz,
                    "lamp",
                    customer("lamp", "Lamp").replace("  Customer:", "  Shade:").replace("customerId", "shadeId"));
            for (String domain : new String[] {null, of[0], "lamp", of[1], "lamp", null}) {
                if (domain == null) run(SharedQueryClassTest::twoCustomers, project, 0, "core", "app");
                else only(project, domain);
                String entity = read(find(project, "app", "Customer.java"));
                String q = q(project, "app", "java");
                for (String field : new String[] {"petName", "xyzName"}) {
                    assertEquals(
                            entity.contains(" " + field + ";"),
                            q.contains("\"" + field + "\""),
                            String.join("/", of) + " " + domain + "\n" + entity + q);
                }
                assertTrue(names(q, "Customer") && names(q, "Cage") && names(q, "Desk") && names(q, "Lamp"), q);
            }
        }
    }

    private static int twoCustomers() {
        return CheckedRun.runWithout(
                CheckedRun.Rule.NO_FILE_TWICE,
                "two domains have an entity of one name in one package: one class is left");
    }

    private static String customer(String field, String other) {
        String key = other.toLowerCase(java.util.Locale.ROOT) + "Id";
        return "entity:\n  Customer:\n    meta: entity @dto @expose(20)\n    fields:\n      customerId: long @id @sequence\n"
                + "      " + field + ": string(30)\n  " + other + ":\n    meta: entity @dto @expose(20)\n    fields:\n"
                + "      " + key + ": long @id @sequence\n      size: int\n";
    }

    @Test
    @DisplayName(
            "a Q that names entities of a module the run was not told about stays, and the build says what is not in it")
    void aModuleLeftOut() throws Exception {
        for (String[] out : OUTPUTS) {
            File project = shared(out[0], out[1], "crm", TICKET + ROOM);
            // Its entities and repositories go where crm's are.
            domain(project, "web", "shop", out[1], "app://io.acme.all", MEMBER);
            run(project, 0, "core", "app", "web");
            String q = q(project, "app", out[0]);
            assertTrue(names(q, "Ticket") && names(q, "Room") && names(q, "Member"), q);

            put(project, "app/" + BLUEPRINT + "crm/model/model.yml", TICKET + "      phone: string(20)\n");
            String log = run(project, 0, "core", "app");
            assertEquals(q, q(project, "app", out[0]), log);
            assertTrue(
                    Pattern.compile("left alone: .*/Q\\.(java|kt) \\(without what changed in crm\\)")
                            .matcher(log)
                            .find(),
                    log);
            // It compiles: what it names is there.
            assertTrue(exists(project, "app", out[0].equals("java") ? "Room.java" : "Room.kt"), log);

            run(project, 0, "core", "app", "web");
            q = q(project, "app", out[0]);
            assertTrue(names(q, "Ticket") && !names(q, "Room") && names(q, "Member") && q.contains("\"phone\""), q);
        }
    }

    @Test
    @DisplayName(
            "a Q of one name in two modules: a relation between them is left out and said, two applications get a note")
    void oneNameInTwoModules() throws Exception {
        for (String[] out : OUTPUTS) {
            File project = shared(out[0], out[1], "crm", TICKET);
            domain(project, "web", "shop", out[1], "io.acme.all", WITH_TICKET);
            String log = run(project, 0, "core", "app", "web");
            String q = q(project, "web", out[0]);
            assertTrue(names(q, "Member") && !names(q, "Ticket"), q);
            // The field is searched by; what is left out is the way on into the ticket's fields.
            assertTrue(
                    q.contains("getTicket()")
                            && !Pattern.compile("[^t]\\bticket\\(\\)")
                                    .matcher(q)
                                    .find(),
                    q);
            String write = out[1].isEmpty() ? "namespace: entity:" : "namespace: persistence:";
            assertTrue(log.contains("shop/model/model.yml:"), log);
            assertTrue(log.contains("Member.ticket: Ticket is of the domain crm in the module app"), log);
            assertTrue(log.contains("Q is written without ticket() of it. Write " + write), log);
            assertFalse(log.contains("if these modules run as one application"), log);
            put(project, "web/" + BLUEPRINT + "shop/model/model.yml", MEMBER);
            log = run(project, 0, "core", "app", "web");
            assertFalse(log.contains("Q is written without"), log);
            assertEquals(1, count(log, "if these modules run as one application"), log);
            assertTrue(log.contains("app (crm), web (shop)"), log);
        }
    }

    @Test
    @DisplayName("Q imports the enumerations' package only where the domain writes an enumeration into it")
    void aDomainWithoutAnEnumeration() throws Exception {
        String config = "    mapping: xml\n";
        for (String language : new String[] {"java"}) {
            File project = shared(language, config, "crm", TICKET, "shop", MEMBER);
            for (String domain : new String[] {"crm", "shop"}) {
                File env = new File(project, "app/" + BLUEPRINT + domain + "/env.yml");
                put(
                        env,
                        read(env)
                                .replace(
                                        "base: io.acme.all\n",
                                        "base: io.acme." + domain + "\n    enumeration: io.acme." + domain
                                                + ".code\n"));
            }
            run(project, 0, "core", "app");
            int found = 0;
            for (Map.Entry<String, String> en : snapshot(project).entrySet()) {
                if (!en.getKey().matches("app/.*/Q\\.(java|kt)")) continue;
                found++;
                assertFalse(en.getValue().contains("import io.acme.crm.code."), en.getValue());
                assertEquals(
                        names(en.getValue(), "Member"),
                        en.getValue().contains("import io.acme.shop.code."),
                        en.getValue());
            }
            assertEquals(2, found);
        }
    }
}
