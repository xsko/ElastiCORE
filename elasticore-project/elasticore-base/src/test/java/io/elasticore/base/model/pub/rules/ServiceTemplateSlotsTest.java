package io.elasticore.base.model.pub.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The core service is kept in one template per store and language, and a rule reaches it only through a slot: one that
 * a template lacks is dropped without a word. The port service of MyBatis had lost createIdReset - a @readonly owner
 * was never claimed and a key the client sent was kept, while the rule that wrote both ran.
 *
 * So a slot is in every one of them, or its absence is declared here with the reason.
 */
public class ServiceTemplateSlotsTest {

    private static final String JPA = "v3/service";
    private static final String JPA_KT = "kt/service";
    private static final String MYBATIS = "v3/mybatis_service";
    private static final String MYBATIS_KT = "kt/mybatis_service";
    private static final String MYBATIS_PORTS = "v3/mybatis_port_service";
    private static final String MYBATIS_PORTS_KT = "kt/mybatis_port_service";
    private static final String MONGO = "v3/mongo_service";
    private static final String MONGO_KT = "kt/mongo_service";
    private static final String MONGO_PORTS = "v3/mongo_port_service";
    private static final String MONGO_PORTS_KT = "kt/mongo_port_service";

    private static final Set<String> TEMPLATES = new TreeSet<>(Arrays.asList(
            JPA,
            JPA_KT,
            MYBATIS,
            MYBATIS_KT,
            MYBATIS_PORTS,
            MYBATIS_PORTS_KT,
            MONGO,
            MONGO_KT,
            MONGO_PORTS,
            MONGO_PORTS_KT));

    /** Slot -> the templates that have it, for each one not all of them have. */
    private static final Map<String, Set<String>> ONLY_IN = new LinkedHashMap<>();

    private static void only(String[] slots, String... templates) {
        for (String slot : slots) ONLY_IN.put(slot, new TreeSet<>(Arrays.asList(templates)));
    }

    /** The slots every template but these has. */
    private static void notIn(String[] slots, String... templates) {
        Set<String> others = new TreeSet<>(TEMPLATES);
        others.removeAll(Arrays.asList(templates));
        only(slots, others.toArray(new String[0]));
    }

    private static String[] slots(String... names) {
        return names;
    }

    static {
        // JPA's own: a search is a Specification, a row is fetched and merged through the EntityManager.
        only(
                slots(
                        "accessSpecOpen",
                        "accessSpecClose",
                        "deleteEachOpen",
                        "deleteEachClose",
                        "emRef",
                        "fetchSpec",
                        "j2eePkgName",
                        "joinFetchMethod"),
                JPA,
                JPA_KT);
        // The update by search hands its Specification on, so the check that comes before the application's condition
        // is
        // its own; the others ask both in the one update by search they have.
        only(slots("accessUpdateBySearch"), JPA, JPA_KT);
        // And it tells by the predicate whether the request asks for anything; the others ask hasCondition.
        only(slots("asksNothing"), JPA, JPA_KT);
        // The rows of a batch are read in one statement before they are found one by one.
        only(slots("readAhead"), JPA, JPA_KT);
        // Its merge goes on to the row that has a new member's key: the member is inserted first (DddCollectionRules).
        only(slots("insertMembers", "insertMembersUpdate", "insertMembersEach"), JPA, JPA_KT);
        // The others hand the owner to the store as an argument instead of a Specification.
        notIn(slots("ownerArg"), JPA, JPA_KT);
        // Read back what the store filled in: the layered MyBatis service does it in line, the layered MongoDB one has
        // nothing to read.
        notIn(slots("readBackOpen", "readBackClose"), MYBATIS, MYBATIS_KT, MONGO, MONGO_KT);
        // A repository apart for reading. Layered MongoDB has one for both.
        notIn(slots("qryRef"), MONGO, MONGO_KT);
        // The lifecycle's delete guard over the rows a search found. Behind the ports the aggregate asks it itself,
        // whoever deletes it.
        notIn(slots("deleteFound"), MYBATIS_PORTS, MYBATIS_PORTS_KT, MONGO_PORTS, MONGO_PORTS_KT);

        // What the ports hand in; the services without ports declare their one repository themselves.
        only(slots("dependencyList"), JPA, MYBATIS_PORTS, MONGO_PORTS);
        only(slots("ctorParams"), JPA_KT, MYBATIS_PORTS_KT, MONGO_PORTS_KT);
        notIn(slots("dependencyImportList"), MYBATIS, MYBATIS_KT, MONGO, MONGO_KT);
        only(slots("domainName", "repositoryClassName", "repositoryPackageName"), MYBATIS, MYBATIS_KT, MONGO, MONGO_KT);

        // No callback and no auditing below them: the service stamps the row. Behind the ports the adapter does.
        only(slots("stampCreate", "stampUpdate", "auditorMembers", "pkOfEach"), MYBATIS, MYBATIS_KT, MONGO, MONGO_KT);
        // The statements of a row and its members. Behind the ports the adapter writes them.
        only(
                slots(
                        "encryptBeforeWrite",
                        "loadBody",
                        "memberMethods",
                        "membersBefore",
                        "membersBeforeEach",
                        "membersCreate",
                        "membersDelete",
                        "membersWrite",
                        "membersWriteEach",
                        "pkOfEntity",
                        "writeRow"),
                MYBATIS,
                MYBATIS_KT);
        // A document: its members are in it, and a deleted one is told apart by the service.
        only(
                slots("deleteBody", "deleteNote", "liveFilter", "membersPrepare", "notThere", "pkName", "pkWritten"),
                MONGO,
                MONGO_KT);
        // MongoDB writes in a transaction only where the domain has an outbox: the other stores always do.
        only(slots("transactional"), MONGO_PORTS, MONGO_PORTS_KT);

        // Kotlin's types: an abstract entity it cannot make.
        only(slots("isAbstractEntity"), JPA_KT);
    }

    @Test
    @DisplayName("a slot of one core service template is in the others, or its absence is declared")
    public void theServiceTemplatesHaveTheSameSlots() throws Exception {
        Map<String, Set<String>> found = new TreeMap<>();
        for (String template : TEMPLATES) {
            for (String slot : slotsOf(template)) {
                found.computeIfAbsent(slot, k -> new TreeSet<>()).add(template);
            }
        }
        assertTrue(found.containsKey("createIdReset"), found.keySet().toString());

        Map<String, Set<String>> partial = new TreeMap<>();
        for (Map.Entry<String, Set<String>> slot : found.entrySet()) {
            if (!slot.getValue().equals(TEMPLATES)) partial.put(slot.getKey(), slot.getValue());
        }
        assertEquals(
                new TreeMap<>(ONLY_IN),
                partial,
                "a slot was added to, or dropped from, some of the core service templates: put it in all of"
                        + " them, or declare here which have it and why");
    }

    @Test
    @DisplayName("every core service template is compared")
    public void noServiceTemplateIsLeftOut() throws Exception {
        Set<String> there = new TreeSet<>();
        for (String folder : new String[] {"v3", "kt"}) {
            // The folder of a template: the tests' own resources have a folder of that name too.
            File[] files = resource(folder + "/service.tmpl")
                    .getParentFile()
                    .listFiles((dir, name) -> name.matches("([a-z]+_)*service\\.tmpl"));
            assertNotNull(files, folder);
            for (File f : files) there.add(folder + "/" + f.getName().replace(".tmpl", ""));
        }
        assertEquals(TEMPLATES, there);
    }

    private static Set<String> slotsOf(String template) throws Exception {
        String text = new String(Files.readAllBytes(resource(template + ".tmpl").toPath()), StandardCharsets.UTF_8);
        Set<String> slots = new TreeSet<>();
        Matcher m = Pattern.compile("\\$\\{(\\w+)}").matcher(text);
        while (m.find()) slots.add(m.group(1));
        return slots.isEmpty() ? Collections.<String>emptySet() : slots;
    }

    private static File resource(String path) throws Exception {
        URL url = ServiceTemplateSlotsTest.class.getResource("/elasticore-template/" + path);
        assertNotNull(url, path);
        return new File(url.toURI());
    }
}
