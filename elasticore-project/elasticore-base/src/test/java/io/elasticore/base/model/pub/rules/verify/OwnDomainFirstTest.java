package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.util.ConsoleLog;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Two domains that each declare a type of one name: each domain's code is written from its own. The code of a domain
 * beside such a one is held against the code it has alone, file by file, in every mode and with the other before it and
 * after it by name - so whatever is looked up by a name is covered, not what a test thought of.
 */
public class OwnDomainFirstTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.merge",
        "elasticore.ddl.databases",
        "elasticore.naming.dictionary",
        "elasticore.naming.unknownWord"
    };

    private final String[] saved = new String[KEYS.length];

    @TempDir
    Path dir;

    private int runs;
    private String log;

    @BeforeEach
    void settings() {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        for (String key : KEYS) System.clearProperty(key);
    }

    @AfterEach
    void clean() throws Exception {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        reset();
    }

    private static void reset() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
        SourceCode.resetWarnings();
        ConsoleLog.clear();
    }

    /** What pet has that the other has not, under names the other uses for something else. */
    private static final String PET = lines(
            "entity:",
            "  Kept:",
            "    meta: entity @abstract",
            "    fields: { mark: string(9)! @search(eq), createdAt: datetime @jpa:org.springframework.data.annotation.CreatedDate }",
            "  Address:",
            "    meta: entity @embeddable",
            "    fields:",
            "      street: string(50)!",
            "      zip: string(9) @pattern('^[0-9]+$')",
            "  Customer:",
            "    meta: entity @root @editable @expose(20) @extend(Kept) @owner(login) @access(read=owner, create=user, update=owner, delete=admin)",
            "    fields:",
            "      customerId: long @id @sequence",
            "      login: string(20)! @search(eq)",
            "      name: string(30)! @search(like)",
            "      grade: Grade @access(admin) @search(eq)",
            "      password: string(100) @password",
            "      card: string(30) @writeonly",
            "      home: Address @embedded",
            "  Purchase:",
            "    meta: entity @root @editable @expose(20) @access(*=public)",
            "    fields:",
            "      purchaseId: long @id @sequence",
            "      customer: Customer! @ManyToOne",
            "      note: Note @ManyToOne",
            "      items: List<Item> @OneToMany(mappedBy=\"purchase\") @cascade(ALL)",
            "  Item:",
            "    meta: entity @dto",
            "    fields: { itemId: long @id @sequence, qty: int! @min(1), purchase: Purchase @ManyToOne }",
            "  Note:",
            "    meta: entity @root @editable @expose(20) @access(*=public)",
            "    fields: { noteId: string(12) @id, text: string(99)! @search(like), stars: int @default(3) }",
            "  Topic:",
            "    meta: entity @root @editable @expose(20) @access(*=public)",
            "    fields: { kind: Grade @id, words: string(20) }",
            "dto:",
            "  CustomerCardDTO:",
            "    meta: dto @template(Customer)",
            "  CustomerFindDTO:",
            "    meta: dto @searchable(entity=Customer, pageSize=20)",
            "    fields: { name: string @search(like) }",
            "enumeration:",
            "  Grade:",
            "    meta: enum @db(code)",
            "    fields: { code: string(3), words: string }",
            "    enum:",
            "      GOLD: G, Gold",
            "      IRON: I, Iron",
            "repository:",
            "  Customer:",
            "    methods:",
            "      - { name: findByLogin, return: List<Customer>, params: { login: string } }",
            "port:",
            "  MailApi:",
            "    meta: http @url(\"http://a\")",
            "    methods:",
            "      send:",
            "        meta: method @post(\"/a\")",
            "        params: { body: CustomerCardDTO }");

    /** The same names for other things: other fields, other types. */
    private static final String PLAIN = lines(
            "entity:",
            "  Kept:",
            "    meta: entity @abstract",
            "    fields: { size: int }",
            "  Address:",
            "    meta: entity @embeddable",
            "    fields: { planet: string(5) }",
            "  Customer:",
            "    meta: entity @root @editable @expose(20) @extend(Kept) @access(*=public)",
            "    fields:",
            "      customerId: string(36) @id @genid",
            "      login: int",
            "      name: string(10)",
            "      grade: string(5)",
            "      password: string(7)",
            "      card: string(8)",
            "      home: Address @embedded",
            "  Purchase:",
            "    meta: entity @root @editable @expose(50) @access(*=public)",
            "    fields: { purchaseId: string(5) @id, customer: string(9), note: int }",
            "  Item:",
            "    meta: entity @root @editable @expose(20) @access(*=public)",
            "    fields: { itemId: string(8) @id, qty: string(5) }",
            "  Note:",
            "    meta: entity @embeddable",
            "    fields: { noteId: int, text: int }",
            "  Topic:",
            "    meta: entity @root @editable @expose(20) @access(*=public)",
            "    fields: { kind: Grade @id, words: int }",
            "dto:",
            "  CustomerCardDTO:",
            "    meta: dto",
            "    fields: { number: string(16) }",
            "  CustomerFindDTO:",
            "    meta: dto @searchable(entity=Customer, pageSize=5)",
            "    fields: { planet: string @search(eq) @ref(home.planet) }",
            "enumeration:",
            "  Grade:",
            "    meta: enum",
            "    fields: { label: string }",
            "    enum: { FIRST: a, SECOND: b }",
            "port:",
            "  MailApi:",
            "    meta: http @url(\"http://b\")",
            "    methods:",
            "      send:",
            "        meta: method @post(\"/b\")",
            "        params: { body: CustomerCardDTO }");

    /** The same names with next to nothing in them: what the domain's own has and this one has not is still written. */
    private static final String BARE = lines(
            "entity:",
            "  Customer:",
            "    meta: entity @root @editable @expose(20) @access(*=public)",
            "    fields: { customerId: long @id @sequence, name: string(30) }",
            "  Note:",
            "    meta: entity @root @editable @expose(20) @access(*=public)",
            "    fields: { noteId: string(12) @id }",
            "dto:",
            "  CustomerCardDTO:",
            "    meta: dto @template(Customer)");

    /** Every store, language and architecture, for what does not change with all three. */
    static List<String> someModes() {
        return java.util.Arrays.asList(
                "jpa/java/layered",
                "jpa/kotlin/hexagonal",
                "mybatis/java/ddd",
                "mybatis/kotlin/layered",
                "mongo/java/hexagonal",
                "mongo/kotlin/ddd");
    }

    static List<String> modes() {
        List<String> out = new ArrayList<String>();
        for (String store : new String[] {"jpa", "mybatis", "mongo"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                    out.add(store + "/" + language + "/" + architecture);
                }
            }
        }
        return out;
    }

    /** Each of the two before it and after it by name; three domains to a run, as each run is one of a whole project. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("modes")
    public void eachDomainIsWrittenFromItsOwn(String mode) throws Exception {
        Map<String, String> pet = of("pet", generate(mode, "pet", PET));
        assertTrue(pet.size() > 15, pet.keySet().toString());
        Map<String, String> first = generate(mode, "abc", PLAIN, "pet", PET, "xyz", BARE);
        assertTrue(log.contains("duplicate type 'Customer'"), log);
        same(mode + ", pet with a bare one after it", pet, of("pet", first));
        same(mode + ", abc with pet", of("abc", generate(mode, "abc", PLAIN)), of("abc", first));
        same(mode + ", xyz with pet", of("xyz", generate(mode, "xyz", BARE)), of("xyz", first));
        Map<String, String> second = generate(mode, "abc", BARE, "pet", PET, "xyz", PLAIN);
        same(mode + ", pet with one of other types after it", pet, of("pet", second));
    }

    /** Where only an entity can stand, a name the domain has for a DTO is another domain's entity. A template may be a DTO. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("someModes")
    public void aNameTheDomainHasForADtoIsAnothersEntityWhereOnlyAnEntityCanStand(String mode) throws Exception {
        String theirs = lines(
                "entity:",
                "  Base:",
                "    meta: entity @abstract",
                "    fields: { mark: string(9)!, seen: datetime }",
                "  Buyer:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
                "    fields: { buyerId: long @id @sequence, name: string(30) }");
        String asks = lines(
                "entity:",
                "  Visit:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public) @extend(Base)",
                "    fields: { visitId: long @id @sequence, buyer: Buyer @ManyToOne }",
                "dto:",
                "  OwnBase:",
                "    meta: dto",
                "    fields: { note: string }",
                "  OwnBuyer:",
                "    meta: dto",
                "    fields: { remark: string }",
                "  VisitFindDTO:",
                "    meta: dto @searchable(entity=Buyer, pageSize=20)",
                "    fields: { name: string @search(eq) }");
        for (String other : new String[] {"abc", "xyz"}) {
            Map<String, String> free = new TreeMap<String, String>();
            for (Map.Entry<String, String> e :
                    of("pet", generate(mode, "pet", asks, other, theirs)).entrySet())
                free.put(called(e.getKey()), called(e.getValue()));
            Map<String, String> taken = generate(mode, "pet", called(asks), other, theirs);
            // Not "each uses its own": the field's Buyer is the other domain's.
            assertTrue(
                    Pattern.compile(
                                    "duplicate type 'Buyer' is defined in multiple domains: \\w+, \\w+ - a type name is")
                            .matcher(log)
                            .find(),
                    log);
            same(mode + " with " + other, free, of("pet", taken));
        }
        String templated = called(asks.replace(" @extend(Base)", "").replace(", buyer: Buyer @ManyToOne", ""))
                + "  ShortDTO:\n    meta: dto @template(Base)\n";
        for (Map.Entry<String, String> e :
                generate(mode, "pet", templated, "xyz", theirs).entrySet()) {
            if (e.getKey().contains("/ShortDTO.")) assertTrue(e.getValue().contains("note"), e.getValue());
        }
    }

    /** With the DTOs called as the other domain's entities are. */
    private static String called(String text) {
        return text.replace("OwnBase", "Base").replace("OwnBuyer", "Buyer");
    }

    /** What the others are for: a type the domain does not have is taken from the one that does. */
    @Test
    public void aTypeOfAnotherDomainIsFoundWhereTheDomainHasNone() throws Exception {
        String asks = lines(
                "entity:",
                "  Visit:",
                "    meta: entity @root @editable @expose(20) @access(*=public)",
                "    fields: { visitId: long @id @sequence, customer: Customer! @ManyToOne, grade: Grade }");
        for (String asking : new String[] {"abc", "xyz"}) {
            Map<String, String> files = generate("jpa/java/layered", "pet", PET, asking, asks);
            String visit = files.get("src/main/java/io/acme/" + asking + "/domain/model/Visit.java");
            assertTrue(visit.contains("import io.acme.pet.domain.model.Customer;"), visit);
            assertTrue(visit.contains("import io.acme.pet.domain.model.Grade;"), visit);
            same(asking, of("pet", generate("jpa/java/layered", "pet", PET)), of("pet", files));
        }
    }

    /** A domain that names four types it has none of: a parent, an enumeration, a value object and a relation. */
    private static final String ASKS = lines(
            "entity:",
            "  Visit:",
            "    meta: entity @root @editable @dto @expose(20) @extend(Kept) @access(*=public)",
            "    fields:",
            "      visitId: long @id @sequence",
            "      grade: Grade @search(eq)",
            "      at: Spot @embedded",
            "      client: Client @ManyToOne");

    /** The four types, in two ways. */
    private static final String ONE = lines(
            "entity:",
            "  Kept:",
            "    meta: entity @abstract",
            "    fields: { mark: string(9)! }",
            "  Spot:",
            "    meta: entity @embeddable",
            "    fields: { x: int }",
            "  Client:",
            "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
            "    fields: { clientId: long @id @sequence, name: string(30) }",
            "enumeration:",
            "  Grade:",
            "    meta: enum",
            "    fields: { label: string }",
            "    enum: { FIRST: a, SECOND: b }");

    private static final String TWO = lines(
            "entity:",
            "  Kept:",
            "    meta: entity @abstract",
            "    fields: { size: int, seen: datetime }",
            "  Spot:",
            "    meta: entity @embeddable",
            "    fields: { y: string(7)!, z: date }",
            "  Client:",
            "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
            "    fields: { code: string(12) @id, title: string(10) @search(like) }",
            "enumeration:",
            "  Grade:",
            "    meta: enum @db(code) @json(code)",
            "    fields: { code: string(3) @code }",
            "    enum: { GOLD: G, IRON: I }");

    /** Two others have the type: a domain without one takes everything of it from the same one, which the warning names. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("someModes")
    public void aThirdDomainTakesOneOfTheTwoWhole(String mode) throws Exception {
        for (String[] pair : new String[][] {{ONE, TWO}, {TWO, ONE}}) {
            Map<String, String> beside = generate(mode, "mmm", ASKS, "pet", pair[0], "xyz", pair[1]);
            String of = null;
            for (String type : new String[] {"Kept", "Spot", "Client", "Grade"}) {
                Matcher said = Pattern.compile(
                                "duplicate type '" + type + "' is defined in multiple domains: pet, xyz -"
                                        + " each of these domains uses its own, and any other domain the one of (\\w+)[ ,;]")
                        .matcher(log);
                assertTrue(said.find(), log);
                if (of != null) assertEquals(of, said.group(1));
                of = said.group(1);
            }
            boolean pet = "pet".equals(of);
            String free = "\\b(Kept|Spot|Client|Grade)\\b";
            same(
                    mode + ", of " + of,
                    of(
                            "mmm",
                            generate(
                                    mode,
                                    "mmm",
                                    ASKS,
                                    "pet",
                                    pet ? pair[0] : pair[0].replaceAll(free, "Other$1"),
                                    "xyz",
                                    pet ? pair[1].replaceAll(free, "Other$1") : pair[1])),
                    of("mmm", beside));
            // The entity it does not mean may be in a store its own cannot reach.
            if (mode.startsWith("jpa")) {
                generate(mode, "mmm", ASKS, pet ? "pet" : "pet=mybatis", pair[0], pet ? "xyz=mybatis" : "xyz", pair[1]);
            }
        }
    }

    private static final String FREE = "\\b(Kept|Spot|Client|Grade)\\b";

    static List<String> javaModes() {
        List<String> out = new ArrayList<String>();
        for (String mode : modes()) if (mode.contains("/java/")) out.add(mode);
        return out;
    }

    /** The domain before a type says which of two is meant: the code is what it is where only that domain has one. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("javaModes")
    public void theDomainBeforeATypeSaysWhichIsMeant(String mode) throws Exception {
        String other = ONE.replaceAll(FREE, "Other$1");
        Map<String, String> alone = of("mmm", generate(mode, "mmm", ASKS, "pet", other, "xyz", TWO));
        String[][] kinds = {{"@extend(", "Kept"}, {"grade: ", "Grade"}, {"at: ", "Spot"}, {"client: ", "Client"}};
        String all = ASKS;
        for (String[] kind : kinds) all = all.replace(kind[0] + kind[1], kind[0] + "xyz:" + kind[1]);
        same(mode, alone, of("mmm", generate(mode, "mmm", all, "pet", ONE, "xyz", TWO)));
        assertFalse(log.contains("since 3.1.0-rc6"), log);
        assertFalse(log.contains("is not read"), log);
        // One kind alone, with the others the first domain's.
        for (String[] kind : kinds) {
            String without = ONE.replaceAll("\\b" + kind[1] + "\\b", "Other" + kind[1]);
            String theirs = TWO.replaceAll("\\b(?!" + kind[1] + "\\b)(Kept|Spot|Client|Grade)\\b", "Other$1");
            same(
                    mode + ", " + kind[1],
                    of("mmm", generate(mode, "mmm", ASKS, "pet", without, "xyz", theirs)),
                    of(
                            "mmm",
                            generate(
                                    mode,
                                    "mmm",
                                    ASKS.replace(kind[0] + kind[1], kind[0] + "xyz:" + kind[1]),
                                    "pet",
                                    ONE,
                                    "xyz",
                                    TWO)));
        }
    }

    /** What is said of a domain before a type, and of a type that is another domain's than 3.1.0-rc5 took. */
    @Test
    public void theBuildSaysWhichDomainsTypeItTakes() throws Exception {
        String asks = lines(
                "entity:",
                "  Visit:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
                "    fields: { visitId: long @id @sequence, grade: Grade, second: Grade }");
        String mode = "jpa/java/layered";
        String now =
                "[mmm] Visit.grade: Grade is the one of pet since 3.1.0-rc6, and 3.1.0-rc5 took the one of xyz here"
                        + " and in Visit.second: what is stored there was written with that one."
                        + " The column was 3 long: the migration makes it 3 with xyz:Grade, 255 with pet:Grade."
                        + " To keep it, write xyz:Grade; pet:Grade takes the other one and ends this warning";
        generate(mode, "mmm", asks, "pet", ONE, "xyz", TWO);
        assertTrue(log.contains(now), log);
        for (String domain : new String[] {"pet", "xyz"}) {
            generate(mode, "mmm", asks.replace("grade: ", "grade: " + domain + ":"), "pet", ONE, "xyz", TWO);
            assertFalse(log.contains("since 3.1.0-rc6"), log);
        }
        // The domain loaded last had none: the first of the map, which is the first by name here.
        generate(
                mode,
                "mmm",
                asks,
                "billing",
                TWO,
                "pet",
                ONE,
                "zzz",
                "entity:\n  Own:\n    meta: entity @embeddable\n    fields: { a: int }\n");
        assertTrue(log.contains("3.1.0-rc5 took the one of pet here"), log);
        // Two that contradict each other change nothing.
        String both = asks.replace("grade: ", "grade: xyz:").replace("second: ", "second: pet:");
        Map<String, String> plain = of("mmm", generate(mode, "mmm", asks, "pet", ONE, "xyz", TWO));
        same("two domains", plain, of("mmm", generate(mode, "mmm", both, "pet", ONE, "xyz", TWO)));
        assertTrue(
                log.contains("two are written: Visit.grade (xyz:Grade), Visit.second (pet:Grade); neither is read"),
                log);
        assertTrue(log.contains(now), log);
        // A domain that has none, one there is not, and one's own.
        generate(
                mode,
                "mmm",
                asks.replace("grade: ", "grade: pet:"),
                "pet",
                ONE.replaceAll(FREE, "Other$1"),
                "xyz",
                TWO);
        assertTrue(
                log.contains(
                        "[mmm] Visit.grade: pet:Grade - pet has no Grade, so the domain is not read, and Grade is the one of xyz"),
                log);
        generate(mode, "mmm", asks.replace("grade: ", "grade: nowhere:"), "xyz", TWO);
        assertTrue(log.contains("nowhere:Grade - there is no domain nowhere, so the domain is not read"), log);
        generate(mode, "mmm", asks.replace("grade: ", "grade: xyz:"), "xyz", TWO);
        assertFalse(log.contains("is not read"), log);
        String own = asks
                + lines(
                        "",
                        "enumeration:",
                        "  Grade:",
                        "    meta: enum",
                        "    fields: { label: string }",
                        "    enum: { MINE: m }");
        plain = of("mmm", generate(mode, "mmm", own, "xyz", TWO));
        same("its own", plain, of("mmm", generate(mode, "mmm", own.replace("grade: ", "grade: xyz:"), "xyz", TWO)));
        assertTrue(log.contains("[mmm] Visit.grade: xyz:Grade - mmm has a Grade of its own"), log);
    }

    /**
     * Which of the two a third domain takes is the first by name: a domain more, or another name for one, turns nothing.
     * By the order of a map it was pet beside billing, and billing as soon as ten more domains were there.
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"jpa/java/layered", "mybatis/java/ddd", "mongo/java/hexagonal"})
    public void aDomainMoreDoesNotTurnTheChoice(String mode) throws Exception {
        String asks = lines(
                "entity:",
                "  Visit:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
                "    fields: { visitId: long @id @sequence, grade: Grade }");
        String grade = lines(
                "enumeration:",
                "  Grade:",
                "    meta: enum @db(code)",
                "    fields: { code: string(3) }",
                "    enum: { %s: %s }");
        String[][] models = {
            {"billing", "pet", "0"},
            {"billing", "pet", "9"},
            {"billing", "pet", "10"},
            {"pet", "sales", "0"},
            {"pet", "sales", "10"}
        };
        for (String[] each : models) {
            List<String> domains = new ArrayList<String>(java.util.Arrays.asList(
                    "mmm",
                    asks,
                    each[1],
                    String.format(grade, "LAST", "L"),
                    each[0],
                    String.format(grade, "FIRST", "F")));
            for (int i = 0; i < Integer.parseInt(each[2]); i++) {
                domains.add("more" + i);
                domains.add(asks.replace("Visit", "More" + i).replace("Grade", "string(3)"));
            }
            String visit = of("mmm", generate(mode, domains.toArray(new String[0]))).entrySet().stream()
                    .filter(e -> e.getKey().endsWith("/Visit.java"))
                    .findFirst()
                    .get()
                    .getValue();
            String what = mode + ", " + String.join(" and ", each) + " more";
            assertTrue(log.contains("any other domain the one of " + each[0]), what + ": " + log);
            assertTrue(
                    visit.contains("." + each[0] + ".") && !visit.contains("." + each[1] + "."), what + ": " + visit);
        }
    }

    /** Where one application of both does not start, by runs of each: JPA takes an entity name once, Spring a bean name. */
    @Test
    public void theWarningSaysWhereOneApplicationOfBothDoesNotStart() throws Exception {
        String entity =
                "entity:\n  Client:\n    meta: entity @root%s\n    fields: { id: long @id @sequence, name: string }\n";
        String exposed = String.format(entity, " @editable @expose(20) @access(*=public)");
        String plain = String.format(entity, "");
        String value = "entity:\n  Client:\n    meta: entity @embeddable\n    fields: { name: string }\n";
        String start = "one application of both does not start";
        String named = start + " (two JPA entities called Client); a type name is unique";
        String beans = start + " with Spring's own bean names (two beans clientController); a type name is unique";
        for (String[] each : new String[][] {
            {"jpa", exposed, named}, {"jpa", plain, named}, {"jpa", value, null},
            {"mybatis", exposed, beans}, {"mybatis", plain, null}, {"mybatis", value, null},
            {"mongo", exposed, beans}, {"mongo", plain, null}, {"mongo", value, null}
        }) {
            generate(each[0] + "/java/layered", "pet", each[1], "xyz", each[1]);
            assertTrue(log.contains("duplicate type 'Client'"), log);
            assertEquals(each[2] != null, log.contains(start), log);
            if (each[2] != null) assertTrue(log.contains(each[2]), log);
        }
    }

    /** The example of a field in the API description is of the type it has here, not of another domain's enumeration. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("someModes")
    public void theExampleOfAFieldIsOfItsOwnType(String mode) throws Exception {
        String pet = lines(
                "entity:",
                "  Address:",
                "    meta: entity @embeddable",
                "    fields: { street: string(50) }",
                "  Buyer:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
                "    fields: { buyerId: long @id @sequence, home: Address @embedded }");
        String other = lines(
                "enumeration:",
                "  Address:",
                "    meta: enum @db(code)",
                "    fields: { code: string(3), words: string }",
                "    enum:",
                "      ZED: z, Zed",
                "      ZOO: y, Zoo");
        Map<String, String> alone = of("pet", generate(mode, "pet", pet));
        for (String name : new String[] {"abc", "xyz"})
            same(mode + " with " + name, alone, of("pet", generate(mode, "pet", pet, name, other)));
    }

    /** An entity of another domain has the relations of its own domain, also where the one that relates to it has the name. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("someModes")
    public void aRelatedEntityOfAnotherDomainKeepsItsOwnRelations(String mode) throws Exception {
        String visits = lines(
                "entity:",
                "  Client:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
                "    fields: { clientId: long @id @sequence, title: string(30)! @search(like) }",
                "  Visit:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
                "    fields: { visitId: long @id @sequence, order: Trade! @ManyToOne, who: Client! @ManyToOne }",
                "dto:",
                "  VisitRowDTO:",
                "    meta: dto @template(Visit)",
                "    fields: { amount: int @ref(order.amount) }");
        String trades = lines(
                "entity:",
                "  Buyer:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
                "    fields: { code: string(12) @id, name: string(10) }",
                "  Trade:",
                "    meta: entity @root @editable @dto @expose(20) @access(*=public)",
                "    fields: { tradeId: string(9) @id, amount: int, buyer: Buyer! @ManyToOne }");
        for (String other : new String[] {"abc", "xyz"}) {
            Map<String, String> once = renamed(generate(mode, "pet", visits, other, trades));
            Map<String, String> twice = renamed(generate(mode, "pet", visits, other, renamed(trades)));
            same(mode + ", pet with " + other, of("pet", once), of("pet", twice));
            same(mode + ", " + other + " with pet", of(other, once), of(other, twice));
        }
    }

    /** A contract test that makes rows of both calls the other domain's AbcClient. */
    private static String renamed(String text) {
        return text.replace("Buyer", "Client")
                .replace("buyer", "client")
                .replace("BUYER", "CLIENT")
                .replaceAll("(?:Abc|Xyz)Client", "Client")
                .replaceAll("(?:ABC|XYZ)_CLIENT", "CLIENT");
    }

    /** With the names of the other domain's Buyer written Client, as if the model called it so. */
    private static Map<String, String> renamed(Map<String, String> files) {
        Map<String, String> out = new TreeMap<String, String>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            // The longer name breaks a line elsewhere.
            String unbroken =
                    renamed(e.getValue()).replaceAll("\\s*\\n\\s*", "\n").replaceAll("([(,=])\n", "$1 ");
            out.put(renamed(e.getKey()), unbroken.replace("( ", "("));
        }
        return out;
    }

    /** The schema is read from the classes of all domains: an enumeration kept as a number is one beside another with a code. */
    @ParameterizedTest
    @ValueSource(strings = {"jpa/java/layered", "jpa/kotlin/ddd", "mybatis/java/layered"})
    public void theSchemaHasEachDomainsColumns(String mode) throws Exception {
        String coded = lines(
                "entity:",
                "  Topic:",
                "    meta: entity @root @editable @expose(20) @access(*=public)",
                "    fields: { kind: Grade @id, words: string(20) }",
                "enumeration:",
                "  Grade:",
                "    meta: enum @db(code)",
                "    fields: { code: string(3), words: string }",
                "    enum:",
                "      GOLD: G, Gold");
        String plain = coded.replace("Topic", "Subject").replace(" @db(code)", "");
        for (String other : new String[] {"abc", "xyz"}) {
            String beside = schema(mode, "pet", coded, other, plain);
            assertEquals(table("topic", schema(mode, "pet", coded)), table("topic", beside), other);
            assertEquals(table("subject", schema(mode, other, plain)), table("subject", beside), other);
        }
    }

    private String schema(String mode, String... domainAndModel) throws Exception {
        return generate(mode, domainAndModel)
                .get("src/main/resources/db/schema-postgresql.sql")
                .toLowerCase(java.util.Locale.ROOT);
    }

    private static String table(String name, String schema) {
        Matcher m = Pattern.compile("(?s)create table (?:if not exists )?" + name + " \\(.*?;")
                .matcher(schema);
        assertTrue(m.find(), schema);
        return m.group();
    }

    /** A relation's column ends in the key of its own domain's entity, as a naming dictionary writes it. */
    /** Another name the two domains share says nothing of a value type the one takes from the other. */
    @Test
    public void aValueOfAnotherDomainThatMayBeAbsentHasNoRequiredColumn() throws Exception {
        String pet = lines(
                "entity:",
                "  Address:",
                "    meta: entity @embeddable",
                "    fields: { city: string(30)!, spot: Spot }",
                "  Spot:",
                "    meta: entity @embeddable",
                "    fields: { floor: int! }",
                "  Money:",
                "    meta: entity @embeddable",
                "    fields: { amount: long! }",
                "  Cage:",
                "    meta: entity @root",
                "    fields: { id: long @id, price: Money! @embedded, at: Address! @embedded }");
        String xyz = lines(
                "entity:",
                "  Money:",
                "    meta: entity @embeddable",
                "    fields: { cents: long! }",
                "  Desk:",
                "    meta: entity @root",
                "    fields: { id: long @id, price: Money @embedded, home: Address @embedded }");
        Map<String, String> files = generate("jpa/java/layered", "pet", pet, "xyz", xyz);
        String address = files.get("src/main/java/io/acme/pet/domain/model/Address.java");
        String spot = files.get("src/main/java/io/acme/pet/domain/model/Spot.java");
        assertFalse(address.contains("nullable = false"), address);
        assertFalse(spot.contains("nullable = false"), spot);
        // Of the name both have, each domain's own is what its entity embeds: required in pet, not in xyz.
        String petMoney = files.get("src/main/java/io/acme/pet/domain/model/Money.java");
        String xyzMoney = files.get("src/main/java/io/acme/xyz/domain/model/Money.java");
        assertTrue(petMoney.contains("nullable = false"), petMoney);
        assertFalse(xyzMoney.contains("nullable = false"), xyzMoney);
    }

    @Test
    public void aNamingDictionaryReadsEachDomainsOwn() throws Exception {
        Path words = dir.resolve("words.yml");
        write(words, lines("words:", "  customer: CUST", "  code: CD"));
        System.setProperty("elasticore.naming.dictionary", words.toString());
        System.setProperty("elasticore.naming.unknownWord", "snake");
        eachDomainIsWrittenFromItsOwn("jpa/java/layered");
        eachDomainIsWrittenFromItsOwn("mybatis/java/layered");
    }

    /** A relation to an entity of the domain is none to the one of that name another store keeps. */
    @Test
    public void aRelationReachesTheDomainsOwnEntityNotTheOneOfAnotherStore() throws Exception {
        String orders = lines(
                "entity:",
                "  Customer:",
                "    meta: entity @root @editable @expose(20) @access(*=public)",
                "    fields: { customerId: long @id @sequence, name: string(20) }",
                "  Purchase:",
                "    meta: entity @root @editable @expose(20) @access(*=public)",
                "    fields: { purchaseId: long @id @sequence, customer: Customer! @ManyToOne }");
        for (String other : new String[] {"mongo", "mybatis"}) {
            Map<String, String> files = generate("jpa/java/layered", "pet", orders, "xyz=" + other, orders);
            same(other, of("pet", generate("jpa/java/layered", "pet", orders)), of("pet", files));
        }
    }

    /** Two domains, each with a parent the other calls its child: no type extends itself. */
    @Test
    public void aParentOfTheDomainsOwnMakesNoCircle() throws Exception {
        String pet = lines(
                "entity:",
                "  Kept:",
                "    meta: entity @abstract",
                "    fields: { mark: string(9) }",
                "  Base:",
                "    meta: entity @root @editable @expose(20) @extend(Kept) @access(*=public)",
                "    fields: { baseId: long @id @sequence }");
        String other = lines(
                "entity:",
                "  Base:",
                "    meta: entity @abstract",
                "    fields: { size: int }",
                "  Kept:",
                "    meta: entity @root @editable @expose(20) @extend(Base) @access(*=public)",
                "    fields: { keptId: long @id @sequence }");
        Map<String, String> files = generate("jpa/java/layered", "pet", pet, "xyz", other);
        same("pet", of("pet", generate("jpa/java/layered", "pet", pet)), of("pet", files));
        same("xyz", of("xyz", generate("jpa/java/layered", "xyz", other)), of("xyz", files));
    }

    /** The engine goes to a domain in one place, where the lookup learns of it too. */
    @Test
    public void theRunnerGoesToADomainInOnePlace() throws Exception {
        String source = new String(
                Files.readAllBytes(java.nio.file.Paths.get(
                        "src/main/java/io/elasticore/base/model/pub/rules/verify/RulesGenRunner.java")),
                StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\\bcurrentModel = ").matcher(source);
        int set = 0;
        while (m.find()) set++;
        assertEquals(1, set, "currentModel is set by workOn(model), and nowhere else");
    }

    /**
     * A rule finds a type by its name with ECoreModelContext.findModelComponent, which asks the domain at work first.
     * Going through every domain is for what is gathered from all of them: a new place that does it to find one type
     * takes the other domain's, as any did before.
     */
    @Test
    public void aRuleFindsATypeByItsNameInOneWay() throws Exception {
        Map<String, Integer> walks = new TreeMap<String, Integer>();
        try (java.util.stream.Stream<Path> files =
                Files.walk(java.nio.file.Paths.get("src/main/java/io/elasticore/base/model/pub/rules"))) {
            for (Path file :
                    files.filter(f -> f.toString().endsWith(".java")).collect(java.util.stream.Collectors.toList())) {
                String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                Matcher m = Pattern.compile("getAllDomainNames\\(\\)\\) \\{").matcher(source);
                while (m.find()) walks.merge(file.getFileName().toString(), 1, Integer::sum);
            }
        }
        Map<String, Integer> gathering = new TreeMap<String, Integer>();
        gathering.put("LayeredWords.java", 1); // the entities that extend one
        gathering.put("PortRequests.java", 1); // the ports that send a DTO
        gathering.put("SharedPortNames.java", 1); // the domains that have a port of one name
        gathering.put(
                "SpecFactory.java",
                3); // the rows other domains cascade to, the enumerations examples are made of, the entities below one
        assertEquals(gathering, walks);
    }

    // ---- the runs -----------------------------------------------------------------------------

    /** A type without a DTO has none, though another domain has a type and a DTO of these names. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("javaModes")
    public void theDtoOfAnotherDomainsTypeIsNotItsOwn(String mode) throws Exception {
        String pet = lines(
                "entity:",
                "  Address:",
                "    meta: entity @embeddable",
                "    fields: { street: string(50) }",
                "  Line:",
                "    meta: entity",
                "    fields: { lineId: long @id @sequence, name: string(20) }",
                "  Purchase:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields: { purchaseId: long @id @sequence, home: Address @embedded, last: Line @ManyToOne }");
        String xyz = lines(
                "entity:",
                "  Address:",
                "    meta: entity @embeddable @dto",
                "    fields: { city: string(50) }",
                "  Line:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields: { no: long @id @sequence, title: string(20) }",
                "  Shop:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields: { shopId: long @id @sequence, home: Address @embedded }");
        Map<String, String> alone = of("pet", generate(mode, "pet", pet));
        same(mode, alone, of("pet", generate(mode, "pet", pet, "xyz", xyz)));
        same(mode + ", the other first", alone, of("pet", generate(mode, "pet", pet, "abc", xyz)));
    }

    /** What is said of names and words is of the domain that writes them: each alone says nothing, so both do not. */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"jpa/java/layered", "jpa/java/hexagonal", "mybatis/java/layered", "mongo/java/ddd"})
    public void theNamesOfADomainAreLookedUpFromIt(String mode) throws Exception {
        String pet = lines(
                "entity:",
                "  Address:",
                "    meta: entity @embeddable",
                "    fields: { street: string(50)! }",
                "  Customer:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields:",
                "      customerId: long @id @sequence",
                "      login: string(20)! @search(eq)",
                "      code: string(20)",
                "      home: Address @embedded",
                "  Purchase:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields:",
                "      purchaseId: long @id @sequence",
                "      buyer: Customer @ManyToOne",
                "      bill: string(9) @fk(Customer.code)",
                "      state: Status @json(st) @search(eq) @unique",
                "dto:",
                "  CustomerFindDTO:",
                "    meta: dto @searchable(entity=Customer, pageSize=20)",
                "    fields: { login: string @search(like) }",
                "enumeration:",
                "  Status:",
                "    meta: enum",
                "    fields: { code: string(1) }",
                "    enum: { ON: A }");
        String xyz = lines(
                "entity:",
                "  Customer:",
                "    meta: entity @embeddable",
                "    fields: { street: string(20) }",
                "  Address:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields: { addressId: long @id @sequence, name: string(50)! @search(like) }",
                "  Purchase:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields: { no: long @id @sequence, client: string(20), addr: Customer @embedded }",
                "  Status:",
                "    meta: entity @root @expose(20) @access(*=public)",
                "    fields: { id: long @id @sequence, name: string(20) }");
        generate(mode, "pet", pet);
        assertNothingUnread(mode + " pet");
        generate(mode, "xyz", xyz);
        assertNothingUnread(mode + " xyz");
        generate(mode, "pet", pet, "xyz", xyz);
        assertNothingUnread(mode + " both");
        generate(mode, "pet", pet, "abc", xyz);
        assertNothingUnread(mode + " both, the other first");
    }

    private void assertNothingUnread(String at) {
        for (String said :
                new String[] {"has no field", "is an entity of", "is read on", "is not read", "belongs to the"})
            assertFalse(log.contains(said), at + ", " + said + ":\n" + log);
    }

    /** The same of a field an entity takes from a parent of the other domain (issue 607). */
    @Test
    public void anInheritedFieldOfATypeBothDeclareIsSaid() throws Exception {
        String house = "  Warehouse:\n    meta: entity @root @editable\n    fields: { %s: long @id @sequence }\n";
        String stock =
                "entity:\n  Shipped:\n    meta: entity @abstract\n    fields: { origin: Warehouse @ManyToOne @readonly }\n"
                        + String.format(house, "warehouseNo");
        String sales = "entity:\n  Invoice:\n    meta: entity @root @editable @expose(20) @extend(Shipped)\n"
                + "    fields: { invoiceId: long @id @sequence }\n";
        String said = "[sales] Invoice.origin: inherited from stock:Shipped, whose Warehouse is the one of stock, and"
                + " Warehouse is the one of sales here: the DTO and the mapper of Invoice do not compile - rename one of the"
                + " two Warehouse";
        generate("mybatis/java/layered", "stock", stock, "sales", sales + String.format(house, "warehouseId"));
        assertTrue(log.contains(said), log);
        generate("mybatis/java/layered", "stock", stock, "sales", sales);
        assertFalse(log.contains("inherited from stock"), log);
    }

    /** A field copied from a model of another domain, whose type both declare, has this domain's: that is said. */
    @Test
    public void aCopiedFieldOfATypeBothDeclareIsSaid() throws Exception {
        String grade = "enumeration:\n  Grade:\n    meta: enum\n    fields: { code: string(3) }\n    enum: { %s: A }\n";
        String crm = "entity:\n  Lead:\n    meta: entity @root @expose(20) @access(*=public)\n"
                + "    fields: { leadId: long @id @sequence, name: string(9), grade: Grade }\n"
                + String.format(grade, "GOLD");
        String shop = "dto:\n  LeadCard:\n    meta: dto @template(crm:Lead%s)\n" + String.format(grade, "IRON");
        String said =
                "[shop] LeadCard.grade: copied from crm:Lead, whose Grade is the one of crm, and Grade is the one of"
                        + " shop here - rename one of the two, or take the field out (grade: --)";
        generate("jpa/java/layered", "crm", crm, "shop", String.format(shop, ""));
        assertTrue(log.contains(said), log);
        generate("jpa/java/layered", "crm", crm, "shop", String.format(shop, "[name]"));
        assertFalse(log.contains("copied from"), log);
    }

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    /** The files of a domain, without what says when they were written. */
    private static Map<String, String> of(String domain, Map<String, String> files) {
        Map<String, String> out = new TreeMap<String, String>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            if (e.getKey().contains("/" + domain + "/") || e.getKey().contains("/" + domain + "-")) {
                out.put(e.getKey(), e.getValue().replaceAll("(?m)^(?:<!-- )?//ecd:.*$", ""));
            }
        }
        return out;
    }

    private static void same(String what, Map<String, String> alone, Map<String, String> beside) {
        assertEquals(alone.keySet().toString(), beside.keySet().toString(), what);
        StringBuilder differ = new StringBuilder();
        for (Map.Entry<String, String> e : alone.entrySet()) {
            String[] a = e.getValue().split("\n");
            String[] b = beside.get(e.getKey()).split("\n");
            for (int i = 0; i < Math.max(a.length, b.length); i++) {
                String x = i < a.length ? a[i] : "(end)";
                String y = i < b.length ? b[i] : "(end)";
                if (x.equals(y)) continue;
                differ.append(e.getKey())
                        .append(':')
                        .append(i + 1)
                        .append("\n   alone:  ")
                        .append(x.trim());
                differ.append("\n   beside: ").append(y.trim()).append('\n');
                break;
            }
        }
        assertEquals("", differ.toString(), what);
    }

    /** What a run over these domains writes, by the path in the project; "xyz=mongo" is a domain with a store of its own. */
    private Map<String, String> generate(String mode, String... domainAndModel) throws Exception {
        String[] parts = mode.split("/");
        Path project = dir.resolve("p" + runs++);
        // Two tables of one name are refused where a dictionary names them.
        boolean named = System.getProperty("elasticore.naming.dictionary") != null;
        for (int i = 0; i < domainAndModel.length; i += 2) {
            String[] domain = domainAndModel[i].split("=");
            Path at = project.resolve("src/main/resources/blueprint/" + domain[0]);
            Files.createDirectories(at.resolve("model"));
            write(
                    at.resolve("env.yml"),
                    lines(
                            "elasticore:",
                            "  enable: true",
                            "  config: { domainName: " + domain[0] + ", framework: springboot, mode: "
                                    + (domain.length > 1 ? domain[1] : parts[0])
                                    + ", j2ee: jakarta, testCode: contract"
                                    + (named ? ", table: { prefix: " + domain[0] + "_ }" : "") + " }",
                            "  namespace: { base: io.acme." + domain[0] + " }"));
            write(at.resolve("model/model.yml"), domainAndModel[i + 1]);
        }
        System.setProperty("elasticore.base.path", project.toString());
        System.setProperty("elasticore.language", parts[1]);
        System.setProperty("elasticore.architecture", parts[2]);
        System.setProperty("elasticore.rules.v3", "true");
        System.setProperty("elasticore.merge", "false");
        System.setProperty("elasticore.ddl.databases", "postgresql");
        reset();
        PrintStream out = System.out;
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(said, true, "UTF-8"));
            assertEquals(0, CheckedRun.run(), said.toString("UTF-8"));
        } finally {
            System.setOut(out);
        }
        List<String> warned = ConsoleLog.storedLogs("DSL_WARN");
        log = said.toString("UTF-8") + (warned == null ? "" : String.join("\n", warned));
        assertFalse(log.contains("LOAD ERROR"), log);
        Map<String, String> files = new TreeMap<String, String>();
        try (java.util.stream.Stream<Path> all = Files.walk(project)) {
            for (Path file : all.filter(Files::isRegularFile).collect(java.util.stream.Collectors.toList())) {
                String path = project.relativize(file).toString().replace('\\', '/');
                if (path.startsWith(".") || path.contains("/blueprint/")) continue;
                files.put(path, new String(Files.readAllBytes(file), StandardCharsets.UTF_8).replace("\r\n", "\n"));
            }
        }
        return files;
    }

    private static void write(Path file, String text) throws IOException {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }
}
