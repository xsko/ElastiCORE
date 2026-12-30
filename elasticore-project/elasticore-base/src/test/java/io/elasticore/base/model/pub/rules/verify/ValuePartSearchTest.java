package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A search and a sort by a part of a value object: one it declares, one it inherits (home.auto), one of a value object
 * inside it (box.pin.tel). The path goes on for as many parts as it has, in the JPA criteria, the MongoDB query and what
 * a sort may name.
 */
public class ValuePartSearchTest {

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    /** %s: what the value objects say beside @embeddable. */
    private static final String MODEL = lines(
            "entity:",
            "  Frame:",
            "    meta: entity @abstract",
            "    fields:",
            "      auto: string(10)",
            "  Spot:",
            "    meta: entity @embeddable @extend(Frame)%1$s",
            "    fields:",
            "      city: string(30)",
            "  Pin:",
            "    meta: entity @embeddable%1$s",
            "    fields:",
            "      tel: string(20)",
            "      lat: decimal(9.2)",
            "      live: boolean",
            "  Box:",
            "    meta: entity @embeddable%1$s",
            "    fields:",
            "      label: string(10)",
            "      pin: Pin @embedded(pin)",
            "  Sale:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      name: string(30)",
            "      home: Spot @embedded(home)",
            "      box: Box @embedded(box)");

    private static final String SEARCH = lines(
            "dto:",
            "  SaleSrchDTO:",
            "    meta: dto @searchable(entity=Sale,pageSize=20)",
            "    fields:",
            "      homeAuto: string(10) @ref(home.auto) @search(like)",
            "      bareAuto: string(10) @ref(home.auto) @search",
            "      tel: string(20) @ref(box.pin.tel) @search(eq)",
            "      bareTel: string(20) @ref(box.pin.tel) @search",
            "      lat: decimal(9.2) @ref(box.pin.lat) @search(between)",
            "      tels: List<String> @ref(box.pin.tel) @search(in)",
            "      oneTel: List<String> @ref(box.pin.tel) @search(eq)",
            "      noTel: string(20) @ref(box.pin.tel) @search(isnull)",
            "      live: boolean @ref(box.pin.live) @searchFlag(onlyLive, isTrue)");

    private static String model(String value) {
        return String.format(MODEL, value);
    }

    private static void has(String source, String line, String at) {
        assertTrue(source.contains(line), at + " has no " + line + "\n" + source);
    }

    /** What the search DTO says a sort may name. */
    private static Set<String> sortable(GeneratedProject p) throws Exception {
        String dto = p.file("SaleSrchDTO");
        Matcher m = Pattern.compile(
                        "(?s)(SORTABLE_PROPERTIES = .*?;|sortableProperties\\(\\).*?\\)\\s*$)", Pattern.MULTILINE)
                .matcher(dto);
        assertTrue(m.find(), dto);
        Set<String> out = new LinkedHashSet<String>();
        Matcher name = Pattern.compile("\"([\\w.]+)\"").matcher(m.group());
        while (name.find()) out.add(name.group(1));
        return out;
    }

    private static final Set<String> PARTS = new LinkedHashSet<String>(Arrays.asList(
            "saleId", "name", "home.city", "home.auto", "box.label", "box.pin.tel", "box.pin.lat", "box.pin.live"));

    @Test
    @DisplayName("JPA, Java: a get for each part of the path, and a bare @search asks the part, not the value")
    public void jpaJava() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model("") + SEARCH)) {
            String mapper = p.file("CrmMapper");
            has(mapper, "c.like(c.lower(r.get(\"home\").get(\"auto\"))", "home.auto");
            has(
                    mapper,
                    "        String bareAuto = searchDTO.getBareAuto();\n"
                            + "        if(hasValue(bareAuto)){\n"
                            + "            if(bareAuto.startsWith(\"%\") || bareAuto.endsWith(\"%\")){\n"
                            + "                sp = sp.and((r,q,c) -> c.like(r.get(\"home\").get(\"auto\"),bareAuto));\n"
                            + "            }else{\n"
                            + "                sp = sp.and((r,q,c) -> c.equal(r.get(\"home\").get(\"auto\"),bareAuto));\n"
                            + "            }\n"
                            + "        }\n",
                    "bareAuto");
            String tel = "r.get(\"box\").get(\"pin\").get(\"tel\")";
            has(mapper, "c.equal(" + tel + ",tel)", "tel");
            has(mapper, "c.like(" + tel + ",bareTel)", "bareTel");
            has(mapper, "c.between(r.get(\"box\").get(\"pin\").get(\"lat\"),latFrom,latTo)", "lat");
            has(mapper, tel + ".in(tels)", "tels");
            has(mapper, "Members.equal(r, q, c, \"box.pin.tel\", oneTelItem)", "oneTel");
            has(mapper, "c.isNull(" + tel + ")", "noTel");
            has(mapper, "c.isTrue(r.get(\"box\").get(\"pin\").get(\"live\"))", "onlyLive");
            assertFalse(mapper.contains("get(\"box.pin"), mapper);
            assertFalse(mapper.contains("setSpec(sp, \"home\""), mapper);
        }
    }

    @Test
    @DisplayName("JPA, Kotlin: the same paths, the type said at the last part")
    public void jpaKotlin() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", model(" @dto") + SEARCH)) {
            String mapper = p.file("CrmMapper");
            has(mapper, "r.get<Any>(\"box\").get<Any>(\"pin\").get<String>(\"tel\")", "tel");
            has(mapper, "if(bareAuto!!.startsWith(\"%\") || bareAuto!!.endsWith(\"%\")){", "bareAuto");
            has(mapper, "c.equal(r.get<Any>(\"home\").get<String>(\"auto\"),bareAuto!!)", "bareAuto");
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, java", "layered, kotlin"})
    @DisplayName("MongoDB: the path in the document, and a part of a value inside is no value further than it")
    public void mongo(String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "mongo", "", model("") + SEARCH)) {
            String repository = p.file("SaleRepository") + p.file("SaleRepositoryAdapter");
            for (String path : new String[] {"home.auto", "box.pin.tel", "box.pin.lat", "box.pin.live"}) {
                has(repository, "Criteria.where(\"" + path + "\")", architecture + " " + language);
            }
            // SORT_FIELDS, the names a sort may give: the same ones, and never the value inside as a whole.
            String name = "kotlin".equals(language)
                    ? "m[\"box.pin.tel\"] = \"box.pin.tel\""
                    : "m.put(\"box.pin.tel\", \"box.pin.tel\");";
            has(repository, name, architecture + " " + language);
            assertFalse(repository.contains("\"box.pin\""), repository);
            assertEquals(PARTS, sortable(p));
        }
    }

    @ParameterizedTest
    @CsvSource({"ddd, java, ''", "hexagonal, kotlin, ''", "layered, java, ' @dto'", "layered, kotlin, ' @dto'"})
    @DisplayName("a sort names each part the answer shows: of the value itself, or of the DTO layered JPA holds it as")
    public void jpaSorts(String architecture, String language, String value) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model(value))) {
            assertEquals(PARTS, sortable(p));
        }
    }

    @Test
    @DisplayName("a part no answer shows is not sorted by, nor is a value that is not in the answer")
    public void whatIsNotShown() throws Exception {
        String hiding = model(" @dto")
                .replace("      tel: string(20)\n", "      tel: string(20) @writeonly\n")
                .replace("      auto: string(10)\n", "      auto: string(10) @nooutput\n");
        Set<String> rest = new LinkedHashSet<String>(PARTS);
        rest.removeAll(Arrays.asList("home.auto", "box.pin.tel"));
        for (String[] form : new String[][] {{"layered", "jpa"}, {"hexagonal", "jpa"}, {"hexagonal", "mongo"}}) {
            try (GeneratedProject p = GeneratedProject.ok(form[0], "java", form[1], "", hiding)) {
                assertEquals(rest, sortable(p), form[0] + " " + form[1]);
            }
        }
        // Layered JPA leaves a value object without @dto out of the answers.
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model(""))) {
            assertEquals(new LinkedHashSet<String>(Arrays.asList("saleId", "name")), sortable(p));
        }
    }

    /** A bare @search is a pattern of a text alone: setSpec takes a String, and the mapper did not compile. */
    @Test
    public void aBareSearchOfWhatIsNoTextIsAnEquality() throws Exception {
        String model = String.join(
                "\n",
                "enumeration:",
                "  BillState:",
                "    fields:",
                "      code: string(10)",
                "    enum:",
                "      OPEN: open",
                "entity:",
                "  Bill:",
                "    meta: entity @expose",
                "    fields:",
                "      billId: long @id @sequence",
                "      state: BillState @search",
                "      qty: int @search",
                "      name: string(40) @search",
                "");
        try (GeneratedProject p = GeneratedProject.compatible(model)) {
            String mapper = p.file("CrmMapper");
            has(mapper, "BillState state = searchDTO.getState();", "2.x");
            has(mapper, "c.equal(r.get(\"state\"),state)", "2.x");
            has(mapper, "c.equal(r.get(\"qty\"),qty)", "2.x");
            has(mapper, "sp=setSpec(sp, \"name\", searchDTO.getName());", "2.x");
        }
    }

    @Test
    @DisplayName("the 2.x-compatible output writes what 2.x writes")
    public void compatible() throws Exception {
        String model = model("") + SEARCH;
        try (GeneratedProject p = GeneratedProject.compatible(model)) {
            String mapper = p.file("CrmMapper");
            has(mapper, "r.get(\"box.pin.tel\")", "2.x");
            has(mapper, "sp=setSpec(sp, \"home\", searchDTO.getBareAuto());", "2.x");
        }
    }
}
