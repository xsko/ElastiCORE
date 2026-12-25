package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Two domains that declare a type of one name in one package write the same source files, and one text of each is left.
 * The warning says it once for each type, with the files: those the run wrote twice, read from its own log.
 */
public class OneFileTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.rules.ts",
        "elasticore.merge",
        "elasticore.domain",
        "elasticore.validate",
        "elasticore.modules"
    };

    private static final String PET = entity("Customer", "petName") + entity("Cage", "size");
    private static final String XYZ = entity("Customer", "xyzName") + entity("Desk", "width");
    /** Where a test asks one: a store without the Q of the package, which is of its entities together. */
    private static final String ONE = "mongo/java/layered";

    private static final String UNTIL = " - elcoreValidate does not pass with both";

    private static final String MODEL = "src/main/resources/blueprint/%s/model/model.yml:2";

    private final String[] saved = new String[KEYS.length];

    @TempDir
    Path dir;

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

    private static String entity(String name, String field) {
        return "  " + name + ":\n"
                + "    meta: entity @root @editable @expose(20) @access(*=public)\n"
                + "    fields: { id: long @id @sequence, " + field + ": string(30) }\n";
    }

    static List<String> modes() {
        return OwnDomainFirstTest.someModes();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("modes")
    public void aTypeOfTwoDomainsInOnePackageIsSaidOnceWithTheFilesWrittenTwice(String mode) throws Exception {
        domain("pet", mode, "io.acme.shop", PET);
        domain("xyz", mode, "io.acme.shop", XYZ);
        generate(mode);
        List<String> said = said("written as one file");
        assertEquals(1, said.size(), said.toString());
        assertTrue(
                said.get(0)
                        .startsWith(at("xyz") + ": [xyz] entity Customer here and [pet] entity Customer in " + at("pet")
                                + " are written as one file, io.acme.shop.domain.model.Customer, and only one of them"
                                + " is left; the same goes for "),
                said.get(0));
        assertTrue(said.get(0).endsWith("; rename one" + UNTIL), said.get(0));
        assertEquals(writtenTwice(), named(said.get(0)));
        assertTrue(writtenTwice().size() > 4, writtenTwice().toString());
        assertEquals(new ArrayList<String>(), said("duplicate type"));
    }

    /** Which of the two is left is the one written last: here the first by name. So the sentence names neither. */
    @Test
    public void aRunOfOneDomainSaysItWithoutTheFilesItDidNotWriteTwice() throws Exception {
        domain("pet", ONE, "io.acme.shop", PET);
        domain("xyz", ONE, "io.acme.shop", XYZ);
        generate(ONE);
        Path customer = dir.resolve("src/main/java/io/acme/shop/domain/model/Customer.java");
        assertTrue(read(customer).contains("xyzName"), read(customer));
        System.setProperty("elasticore.domain", "pet");
        generate(ONE);
        assertTrue(read(customer).contains("petName"), read(customer));
        assertEquals(new TreeSet<String>(), writtenTwice());
        assertEquals(
                Arrays.asList(at("xyz") + ": [xyz] entity Customer here and [pet] entity Customer in " + at("pet")
                        + " are written as one file, io.acme.shop.domain.model.Customer, and only one of them is left;"
                        + " rename one"),
                said("written as one file"));
    }

    /** What the warning says of elcoreValidate: 1 after each build, 0 once one is renamed (over JPA the Q of the package stays). */
    @Test
    public void theValidationDoesNotPassUntilOneIsRenamed() throws Exception {
        domain("pet", ONE, "io.acme.shop", PET);
        domain("xyz", ONE, "io.acme.shop", XYZ);
        for (int i = 0; i < 2; i++) {
            generate(ONE);
            assertTrue(said("written as one file").get(0).endsWith(UNTIL), log);
            assertEquals(1, validate(), log);
            assertTrue(said("written as one file").get(0).endsWith(UNTIL), log);
            assertTrue(log.contains("stale: src/main/java/io/acme/shop/domain/model/Customer.java"), log);
        }
        domain("xyz", ONE, "io.acme.shop", XYZ.replace("Customer", "Buyer"));
        generate(ONE);
        assertEquals(0, validate(), log);
        assertEquals(new ArrayList<String>(), said("written as one file"));
    }

    /** CustomerCardService is a file of CustomerCard, which both have too. */
    @Test
    public void eachFileIsNamedWithItsType() throws Exception {
        domain("pet", ONE, "io.acme.shop", PET + entity("CustomerCard", "petCard"));
        domain("xyz", ONE, "io.acme.shop", XYZ + entity("CustomerCard", "xyzCard"));
        generate(ONE);
        List<String> said = said("written as one file");
        assertEquals(2, said.size(), said.toString());
        Set<String> card = named(said.get(said.get(0).contains("CustomerCard ") ? 0 : 1));
        Set<String> customer = named(said.get(said.get(0).contains("CustomerCard ") ? 1 : 0));
        assertTrue(card.contains("CustomerCardService"), said.toString());
        assertTrue(card.stream().allMatch(name -> name.startsWith("CustomerCard")), said.toString());
        assertTrue(customer.stream().noneMatch(name -> name.startsWith("CustomerCard")), said.toString());
        customer.addAll(card);
        assertEquals(writtenTwice(), customer);
    }

    @Test
    public void ofThreeDomainsThoseWithOnePackageAreNamed() throws Exception {
        domain("abc", ONE, "io.acme.shop", entity("Customer", "abcName"));
        domain("pet", ONE, "io.acme.shop", PET);
        domain("xyz", ONE, "io.acme.shop", XYZ);
        generate(ONE);
        List<String> said = said("written as one file");
        assertEquals(1, said.size(), said.toString());
        assertTrue(
                said.get(0)
                        .contains(" here, [abc] entity Customer in " + at("abc") + " and [pet] entity Customer in "
                                + at("pet") + " are"),
                said.get(0));
        assertTrue(said.get(0).endsWith("; rename all but one" + UNTIL), said.get(0));
        assertEquals(writtenTwice(), named(said.get(0)));

        // The one with a package of its own has its files, the other two have not.
        domain("abc", ONE, "io.acme.abc", entity("Customer", "abcName"));
        generate(ONE);
        said = said("written as one file");
        assertEquals(1, said.size(), said.toString());
        assertTrue(said.get(0).contains("[xyz] entity Customer here and [pet] entity"), said.get(0));
        assertTrue(
                said("duplicate type 'Customer' is defined in multiple domains: abc, pet, xyz - a type name")
                                .size()
                        == 1,
                log);
        assertEquals(new ArrayList<String>(), said("uses its own"));
    }

    /** A DTO's package alone in common; an enumeration and a DTO beside what the other has under the name. */
    @Test
    public void whateverHasTheNameIsSaid() throws Exception {
        domain("pet", ONE, "io.acme.pet", PET);
        domain("xyz", ONE, "io.acme.xyz", XYZ);
        for (String name : new String[] {"pet", "xyz"}) {
            Path env = dir.resolve("src/main/resources/blueprint/" + name + "/env.yml");
            write(env, read(env) + "    dto: io.acme.api\n");
        }
        generate(ONE);
        List<String> said = said("written as one file");
        assertEquals(1, said.size(), said.toString());
        assertTrue(said.get(0).contains("[xyz] CustomerDTO of Customer here and [pet] CustomerDTO of"), said.get(0));
        assertEquals(writtenTwice(), named(said.get(0)));
        assertEquals(1, said("duplicate type").size(), log);
        assertEquals(
                1,
                said("duplicate type 'Customer' is defined in multiple domains: pet, xyz - each of")
                        .size(),
                log);

        domain("pet", ONE, "io.acme.shop", PET);
        domain(
                "xyz",
                ONE,
                "io.acme.shop",
                "  Desk:\n    meta: entity\n    fields: { id: long @id }\n"
                        + "dto:\n  CustomerDTO:\n    meta: dto\n    fields: { xyzName: string }\n"
                        + "enumeration:\n  Customer:\n    meta: enum @db(code)\n    fields: { code: string, label: string }\n"
                        + "    enum:\n      A: a, First\n");
        generate(ONE);
        assertEquals(2, said("written as one file").size(), log);
        assertEquals(
                1,
                said("[xyz] enum Customer here and [pet] entity Customer in " + at("pet"))
                        .size(),
                log);
        assertEquals(
                1,
                said("[xyz] DTO CustomerDTO here and [pet] CustomerDTO of Customer in ")
                        .size(),
                log);
        assertEquals(new ArrayList<String>(), said("duplicate type"));
    }

    /** A TypeScript client has every type in one folder, whatever package a domain has. */
    @Test
    public void aClientHasOneFolder() throws Exception {
        domain("pet", ONE, "io.acme.pet", PET);
        domain("xyz", ONE, "io.acme.xyz", XYZ);
        System.setProperty("elasticore.rules.ts", "true");
        generate(ONE);
        List<String> said = said("written as one file");
        assertEquals(1, said.size(), said.toString());
        assertTrue(said.get(0).contains(" are written as one file, CustomerDTO.ts, and"), said.get(0));
        assertEquals(writtenTwice(), named(said.get(0)));
        assertEquals(new ArrayList<String>(), said("duplicate type"));
    }

    /** Domains of two modules have a source folder each, and with it files of their own. */
    @Test
    public void domainsOfTwoModulesHaveFilesOfTheirOwn() throws Exception {
        domain("one/", "pet", ONE, "io.acme.shop", PET);
        domain("two/", "xyz", ONE, "io.acme.shop", XYZ);
        System.setProperty("elasticore.modules", dir.resolve("one") + "," + dir.resolve("two"));
        generate(ONE);
        String customer = "src/main/java/io/acme/shop/domain/model/Customer.java";
        assertTrue(read(dir.resolve("one/" + customer)).contains("petName"));
        assertTrue(read(dir.resolve("two/" + customer)).contains("xyzName"));
        assertEquals(new ArrayList<String>(), said("written as one file"));
        assertEquals(
                1,
                said("duplicate type 'Customer' is defined in multiple domains: pet, xyz - each of")
                        .size(),
                log);
    }

    private static String at(String domain) {
        return String.format(MODEL, domain);
    }

    /** The warnings with a text, without the indent the log has. */
    private List<String> said(String text) {
        return Arrays.stream(log.split("\n"))
                .map(String::trim)
                .filter(line -> line.contains(text))
                .distinct()
                .collect(Collectors.toList());
    }

    /** "    entity       src/main/java/com/acme/Order.java  WROTE": the files a run wrote twice with two texts. */
    private Set<String> writtenTwice() {
        Map<String, Integer> writes = new TreeMap<String, Integer>();
        Set<String> out = new TreeSet<String>();
        Matcher m = Pattern.compile("(?m)^\\s{2,}\\S+ +(\\S+/(\\S+)\\.(?:java|kt|ts|xml)) {2}(\\S.*)$")
                .matcher(log);
        while (m.find()) {
            // Q is of the package's entities together, not of one type. A file taken back has a line before its own.
            if (m.group(3).matches("(?:SKIP|REGENERATED).*") || "Q".equals(m.group(2))) continue;
            if (writes.merge(m.group(1), 1, Integer::sum) > 1 && !m.group(3).startsWith("UNCHANGED"))
                out.add(m.group(2));
        }
        return out;
    }

    /** The files a warning names. */
    private static Set<String> named(String warning) {
        Set<String> out = new TreeSet<String>();
        Matcher file =
                Pattern.compile("one file, (?:\\S+\\.)??(\\w+)(?:\\.ts)?,").matcher(warning);
        assertTrue(file.find(), warning);
        out.add(file.group(1));
        Matcher also = Pattern.compile("the same goes for (.*?);").matcher(warning);
        if (also.find()) out.addAll(Arrays.asList(also.group(1).split(", ")));
        return out;
    }

    private void domain(String name, String mode, String base, String entities) throws IOException {
        domain("", name, mode, base, entities);
    }

    private void domain(String module, String name, String mode, String base, String entities) throws IOException {
        Path at = dir.resolve(module + "src/main/resources/blueprint/" + name);
        Files.createDirectories(at.resolve("model"));
        write(
                at.resolve("env.yml"),
                "elasticore:\n  enable: true\n  config:\n    domainName: " + name + "\n    framework: springboot\n"
                        + "    mode: " + mode.split("/")[0] + "\n    j2ee: jakarta\n  namespace:\n    base: " + base
                        + "\n");
        write(at.resolve("model/model.yml"), "entity:\n" + entities);
    }

    private int validate() throws Exception {
        System.setProperty("elasticore.validate", "true");
        try {
            return run(ONE);
        } finally {
            System.clearProperty("elasticore.validate");
        }
    }

    private void generate(String mode) throws Exception {
        assertEquals(0, run(mode), log);
    }

    private int run(String mode) throws Exception {
        String[] parts = mode.split("/");
        System.setProperty("elasticore.base.path", dir.toString());
        System.setProperty("elasticore.language", parts[1]);
        System.setProperty("elasticore.architecture", parts[2]);
        System.setProperty("elasticore.rules.v3", "true");
        reset();
        PrintStream out = System.out;
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        int code;
        try {
            System.setOut(new PrintStream(said, true, "UTF-8"));
            code = mode.startsWith("jpa")
                    ? CheckedRun.runWithout(
                            CheckedRun.Rule.NO_FILE_TWICE, "Q.java, which each domain of a package writes")
                    : CheckedRun.run();
        } finally {
            System.setOut(out);
        }
        log = said.toString("UTF-8").replaceAll("\u001B\\[[\\d;]+m", "").replace("\r\n", "\n");
        return code;
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static void write(Path file, String text) throws IOException {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }
}
