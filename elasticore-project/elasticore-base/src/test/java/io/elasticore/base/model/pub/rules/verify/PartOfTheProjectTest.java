package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * A build of a part of the project leaves the rest alone: of one domain (-Pdomain), of some modules, of both. Which files
 * two parts write into is read off the output, and every file is compared, so that a new one is asked too.
 */
public class PartOfTheProjectTest extends ModulesProject {

    private static final String ORM = "src/main/resources/META-INF/orm.xml";

    /** Types of every kind a mapping has: an enumeration, a value, a parent, an entity and one with a key of two fields. */
    private static String model(String name, String mode) {
        boolean jpa = mode.equals("jpa");
        return String.join(
                "\n",
                "enumeration:",
                "  Grade" + name + ":",
                "    meta: enum",
                "    fields:",
                "      code: string(2)",
                "      label: string(20)",
                "    enum:",
                "      G: g, gold",
                "entity:",
                "  " + name + ":",
                "    meta: entity @dto @expose(20)" + (jpa ? " @extend(Base" + name + ")" : ""),
                "    fields:",
                "      " + name.toLowerCase() + "Id: long @id @sequence",
                "      name: string(20) @notblank @search(like)",
                "      grade: Grade" + name,
                !jpa
                        ? ""
                        : String.join(
                                "\n",
                                "      place: Place" + name + " @embedded",
                                "  Base" + name + ":",
                                "    meta: entity @abstract",
                                "    fields:",
                                "      mark: string(9)",
                                "  Place" + name + ":",
                                "    meta: entity @embeddable",
                                "    fields:",
                                "      city: string(20)",
                                "  Line" + name + ":",
                                "    meta: entity @dto @expose(20)",
                                "    fields:",
                                "      lineCode: string(10) @id",
                                "      lineNo: int @id",
                                "      note: string(20)",
                                ""));
    }

    /** Two domains, one and two, in one module or in a module each; their packages are the same, or each has its own. */
    private File project(String mode, String config, boolean modules, boolean onePackage) throws Exception {
        File project = project(mode, "", "");
        for (String each : new String[] {"core/" + BLUEPRINT + "base", "app/" + BLUEPRINT + "shop"}) {
            for (String file : new String[] {"env.yml", "model/model.yml"}) {
                assertTrue(new File(project, each + "/" + file).delete());
            }
        }
        for (String domain : new String[] {"one", "two"}) {
            String at = (modules && domain.equals("two") ? "app/" : "core/") + BLUEPRINT + domain;
            String pkg = "io.acme" + (onePackage ? "" : "." + domain);
            String env = env(domain, mode, config);
            put(
                    project,
                    at + "/env.yml",
                    env.substring(0, env.indexOf("  namespace:")) + "  namespace:\n    base: "
                            + (modules ? "web://" : "") + pkg + "\n");
            put(project, at + "/model/model.yml", model(domain.equals("one") ? "Aone" : "Btwo", mode));
        }
        return project;
    }

    private static final Pattern WRITTEN =
            Pattern.compile("(?m)(\\S+/\\S+\\.\\w+)  (?:WROTE|REGENERATED|MERGED|UNCHANGED)");

    /** The files a run says it wrote or found as they are. */
    private static Set<String> written(String log) {
        Set<String> out = new TreeSet<String>();
        Matcher m = WRITTEN.matcher(log);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /**
     * The domains of one package have one Q for each of them, and the last one stays: no file of both, but one of each
     * under one name.
     */
    private static int withOneQ() {
        return CheckedRun.runWithout(
                CheckedRun.Rule.NO_FILE_TWICE,
                "each domain writes the Q class of the package, and that of the first one is gone");
    }

    private static Map<String, String> withoutQ(Map<String, String> files) {
        Map<String, String> out = new TreeMap<String, String>(files);
        out.keySet().removeIf(f -> f.endsWith("/Q.java"));
        return out;
    }

    @Test
    public void aBuildOfOneDomainChangesNoFileOfBoth() throws Exception {
        for (String[] kind : new String[][] {
            {"jpa", "    mapping: xml\n"},
            {"jpa", "    graphql:\n      enable: true\n"},
            {"mybatis", ""},
            {"mongo", ""}
        }) {
            for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                for (String merge : new String[] {"true", "false"}) {
                    for (boolean onePackage : new boolean[] {true, false}) {
                        String what = Arrays.toString(kind) + architecture + " merge " + merge + " " + onePackage;
                        File project = project(kind[0], kind[1], false, onePackage);
                        System.setProperty("elasticore.architecture", architecture);
                        System.setProperty("elasticore.merge", merge);
                        boolean q = onePackage && kind[0].equals("jpa");
                        IntSupplier both = q ? PartOfTheProjectTest::withOneQ : CheckedRun::run;
                        run(both, project, 0, "core");
                        // The files both write are found from what a run of each says.
                        run(both, project, 0, "core");
                        Map<String, String> whole = withoutQ(snapshot(project));

                        System.setProperty("elasticore.domain", "one");
                        String log = run(project, 0, "core");
                        Set<String> shared = written(log);
                        assertSame(whole, withoutQ(snapshot(project)), what + log);
                        System.setProperty("elasticore.domain", "two");
                        log = run(project, 0, "core");
                        shared.retainAll(written(log));
                        assertSame(whole, withoutQ(snapshot(project)), what + log);
                        System.clearProperty("elasticore.domain");
                        assertEquals(
                                kind[1].contains("xml"), shared.stream().anyMatch(f -> f.endsWith(ORM)), what + shared);
                    }
                }
            }
        }
    }

    @Test
    public void aBuildOfAPartOfTheModulesChangesNoFileOfBoth() throws Exception {
        for (String merge : new String[] {"true", "false"}) {
            for (boolean onePackage : new boolean[] {true, false}) {
                File project = project("jpa", "    mapping: xml\n", true, onePackage);
                System.setProperty("elasticore.merge", merge);
                IntSupplier both = onePackage ? PartOfTheProjectTest::withOneQ : CheckedRun::run;
                run(both, project, 0, "core", "app", "web");
                run(both, project, 0, "core", "app", "web");
                Map<String, String> whole = withoutQ(snapshot(project));
                assertEquals(10, mapped(project), whole.get("web/" + ORM));

                String what = "merge " + merge + " " + onePackage + "\n";
                String log = run(project, 0, "core", "web");
                assertSame(whole, withoutQ(snapshot(project)), what + log);
                log = run(project, 0, "app", "web");
                assertSame(whole, withoutQ(snapshot(project)), what + log);
                // One domain, with the other module told and without.
                System.setProperty("elasticore.domain", "one");
                log = run(project, 0, "core", "app", "web");
                assertSame(whole, withoutQ(snapshot(project)), what + log);
                log = run(project, 0, "core", "web");
                assertSame(whole, withoutQ(snapshot(project)), what + log);
                System.clearProperty("elasticore.domain");
            }
        }
    }

    private static int mapped(File project) throws Exception {
        return OrmMapping.classesOf(read(new File(project, "web/" + ORM))).size();
    }

    /** What the domain that is built no longer has goes; what the other one has stays, with what was written in it. */
    @Test
    public void aBuildOfOneDomainChangesItsOwnPartOfTheMapping() throws Exception {
        for (String merge : new String[] {"true", "false"}) {
            File project = project("jpa", "    mapping: xml\n", false, true);
            System.setProperty("elasticore.merge", merge);
            run(PartOfTheProjectTest::withOneQ, project, 0, "core");
            File orm = new File(project, "core/" + ORM);
            String other = "<entity class=\"io.acme.domain.model.Btwo\" access=\"FIELD\">\n";
            String text = read(orm).replace("\r\n", "\n");
            assertTrue(text.contains(other), text);
            put(orm, text.replace(other, other + "        <!-- mine -->\n"));

            File model = new File(project, "core/" + BLUEPRINT + "one/model/model.yml");
            String was = read(model);
            put(model, was.substring(0, was.indexOf("  LineAone:")).replace("mark: string(9)", "stamp: string(9)"));
            System.setProperty("elasticore.domain", "one");
            String log = run(project, 0, "core");
            System.clearProperty("elasticore.domain");

            String now = read(orm).replace("\r\n", "\n");
            assertFalse(now.contains("LineAone"), log + now);
            assertTrue(now.contains("name=\"stamp\""), log + now);
            assertTrue(now.contains(other + "        <!-- mine -->\n"), log + now);
            assertTrue(now.contains("io.acme.domain.model.LineBtwoIdentity"), log + now);
            assertEquals(8, OrmMapping.classesOf(now).size(), now);
        }
    }

    /** Without merge the mapping beside an orm.xml of the developer's own keeps the other parts too. */
    @Test
    public void theMappingBesideTheDevelopersOwnKeepsTheOtherModules() throws Exception {
        for (String merge : new String[] {"true", "false"}) {
            File project = project("jpa", "    mapping: xml\n", true, false);
            System.setProperty("elasticore.merge", merge);
            String mine = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<entity-mappings/>\n";
            put(project, "web/" + ORM, mine);
            run(project, 0, "core", "app", "web");
            Map<String, String> whole = snapshot(project);
            String beside = whole.get("web/" + ORM.replace("orm.xml", "elasticore-orm.xml"));
            assertEquals(10, OrmMapping.classesOf(beside).size(), beside);
            assertUnchanged(whole, project, run(project, 0, "core", "web"));
            assertEquals(mine, read(new File(project, "web/" + ORM)));
        }
    }
}
