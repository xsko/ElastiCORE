package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.RuleEngine;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.UpgradeNotes;
import io.elasticore.base.model.pub.rules.lang.java.JpaServiceFileRules;
import io.elasticore.base.model.pub.rules.mongo.MongoServiceFileRules;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisServiceFileRules;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The methods a CoreService calls for its extension service to override: searchCondition (issue 394), shown and
 * shownInList (issue 178) - in every store, language and architecture, each called where the dev guide says and nowhere
 * else. That overriding them does what the guide says is run over HTTP by elasticore-behavior (OverriddenServiceTest).
 */
public class ServiceHooksTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  HkPost:",
            "    meta: entity @root @editable @expose(20) @owner(writerId) @access(read=owner, *=user)",
            "    fields:",
            "      postId:   long @id @sequence",
            "      title:    string(50)! @search(like)",
            "      writerId: long @readonly",
            "",
            "  HkDiagram:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      diagramId: long @id @sequence",
            "      name:      string(50) @search(like)",
            "      body:      text",
            "      goneAt:    timestamp @deleted",
            "",
            "dto:",
            "  HkDiagramRowDTO:",
            "    meta: dto @searchResult(HkDiagram)",
            "    fields:",
            "      body: --",
            "");

    private static final String[] STORES = {"jpa", "mybatis", "mongo"};
    private static final String[] ARCHITECTURES = {"layered", "ddd", "hexagonal"};

    /** What one combination generated: the files the tests read. */
    private static final class Generated {
        final Map<String, String> files = new HashMap<String, String>();

        Generated(GeneratedProject p) throws Exception {
            for (String name : new String[] {
                "HkPostCoreService",
                "HkDiagramCoreService",
                "HkPostRepository",
                "HkPostQueryPort",
                "HkPostRepositoryAdapter"
            }) {
                files.put(name, p.file(name));
            }
            files.put("HkPostRepository.xml", p.named("HkPostRepository.xml"));
        }

        String file(String name) {
            return files.get(name);
        }
    }

    private interface Read {
        void of(String where, String store, boolean kotlin, Generated generated) throws Exception;
    }

    /** Each combination is generated once for all the tests. */
    private static final Map<String, Generated> GENERATED = new HashMap<String, Generated>();

    private static Generated generated(String store, String language, String architecture) throws Exception {
        String key = store + " " + language + " " + architecture;
        if (!GENERATED.containsKey(key)) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, language, store, "", MODEL)) {
                GENERATED.put(key, new Generated(p));
            }
        }
        return GENERATED.get(key);
    }

    private static void everywhere(Read read) throws Exception {
        for (String store : STORES) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String architecture : ARCHITECTURES) {
                    read.of(
                            store + " " + language + " " + architecture,
                            store,
                            language.equals("kotlin"),
                            generated(store, language, architecture));
                }
            }
        }
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) n++;
        return n;
    }

    /** The body of the first method whose signature matches, to the brace that closes it. */
    private static String method(String where, String source, String signature) {
        Matcher m = Pattern.compile("(?m)^    .*" + signature + ".*\\{$").matcher(source);
        assertTrue(m.find(), where + ": no " + signature + "\n" + source);
        return source.substring(m.start(), source.indexOf("\n    }", m.start()));
    }

    private static String condition(String store, boolean kotlin) {
        if ("jpa".equals(store)) return kotlin ? "Specification<HkPost>?" : "Specification<HkPost>";
        if ("mybatis".equals(store)) return kotlin ? "Map<String, Any?>?" : "java.util.Map<String, Object>";
        return "org.springframework.data.mongodb.core.query.Criteria" + (kotlin ? "?" : "");
    }

    @Test
    @DisplayName("every CoreService has the methods, which do nothing until they are overridden")
    public void everyServiceHasThem() throws Exception {
        everywhere((where, store, kotlin, p) -> {
            String s = p.file("HkPostCoreService");
            String type = condition(store, kotlin);
            String[] methods = kotlin
                    ? new String[] {
                        "protected open fun searchCondition(searchDTO: HkPostSrchDTO): " + type
                                + " {\n        return null\n    }",
                        "protected open fun shown(row: HkPost, dto: HkPostDTO): HkPostDTO {\n        return dto\n    }",
                        "protected open fun shownInList(row: HkPost, dto: HkPostDTO): HkPostDTO {\n"
                                + "        return shown(row, dto)\n    }\n\n    /**"
                    }
                    : new String[] {
                        "protected " + type
                                + " searchCondition(HkPostSrchDTO searchDTO) {\n        return null;\n    }",
                        "protected HkPostDTO shown(HkPost row, HkPostDTO dto) {\n        return dto;\n    }",
                        "protected HkPostDTO shownInList(HkPost row, HkPostDTO dto) {\n"
                                + "        return shown(row, dto);\n    }\n\n    /**"
                    };
            for (String m : methods) assertEquals(1, count(s, m), where + ": " + m + "\n" + s);
        });
    }

    @Test
    @DisplayName("a search that answers a DTO of its own has a shownInList of its own, and calls it")
    public void aSearchResultHasOneOfItsOwn() throws Exception {
        everywhere((where, store, kotlin, p) -> {
            String s = p.file("HkDiagramCoreService");
            String own = kotlin
                    ? "protected open fun shownInList(row: HkDiagram, dto: HkDiagramRowDTO): HkDiagramRowDTO {\n"
                            + "        return dto\n    }"
                    : "protected HkDiagramRowDTO shownInList(HkDiagram row, HkDiagramRowDTO dto) {\n"
                            + "        return dto;\n    }";
            assertEquals(1, count(s, own), where + "\n" + s);
            for (String search : new String[] {"findBySearch\\(", "listBySearch\\("}) {
                String body = method(where, s, search);
                assertTrue(body.contains("shownInList(row, "), where + "\n" + body);
                assertTrue(body.contains(".toHkDiagramRowDTO(row)"), where + "\n" + body);
            }
            assertTrue(method(where, s, "findAll\\(\\)").contains(".toDTO(row)"), where + "\n" + s);
        });
    }

    @Test
    @DisplayName("shown is the last call of every read, and of no write")
    public void readsAndNotWritesPassShown() throws Exception {
        everywhere((where, store, kotlin, p) -> {
            String s = p.file("HkPostCoreService");
            assertTrue(method(where, s, "findById\\(").contains("shown(" + (kotlin ? "row" : "e") + ", "), where + s);
            for (String list : new String[] {
                "findAll\\(\\)", "findAll\\((Sort sort|sort: Sort)\\)", "findBySearch\\(", "listBySearch\\("
            }) {
                String body = method(where, s, list);
                assertEquals(1, count(body, "shownInList(row, "), where + "\n" + body);
            }
            for (String write : new String[] {"save\\(", "update\\(", "updateBySpecification\\(", "deleteById\\("}) {
                assertFalse(method(where, s, write).contains("shown"), where + ": " + write);
            }
        });
    }

    @Test
    @DisplayName("every search asks for the application's condition, after the access check, and once")
    public void everySearchAsksForTheCondition() throws Exception {
        everywhere((where, store, kotlin, p) -> {
            String s = p.file("HkPostCoreService");
            boolean inQuery = "mongo".equals(store) && where.endsWith("layered");
            String[][] searches = {
                {"findBySearch\\(", "accessSearch(searchDTO)", "searchDTO"},
                {"listBySearch\\(", "accessSearch(searchDTO)", "searchDTO"},
                {"countBySearch\\(", "accessSearch(searchDTO)", "searchDTO"},
                {"delete\\((HkPostSrchDTO|searchDTO)", "accessAll(\"delete\")", "searchDTO"},
                {"updateBySpecification\\((dto: )?HkPostDTO( dto)?, (srchDTO: )?HkPostSrchDTO", "access", "srchDTO"},
            };
            for (String[] search : searches) {
                String body = method(where, s, search[0]);
                // The layered MongoDB service asks where the search becomes a query.
                String asks = inQuery ? " query(" + search[2] : "searchCondition(" + search[2] + ")";
                if (inQuery && !body.contains(asks)) asks = "(query(" + search[2];
                assertEquals(1, count(body, asks), where + ": " + asks + "\n" + body);
                int access = body.indexOf(search[1]);
                assertTrue(access >= 0 && access < body.indexOf(asks), where + "\n" + body);
            }
            if (inQuery) {
                String query = method(where, s, " query\\(");
                assertTrue(query.contains("searchDTO == null") && query.contains("searchCondition(searchDTO)"), query);
                assertTrue(query.contains("Criteria().andOperator(asked, condition)"), query);
            }
            assertFalse(method(where, s, "findAll\\(\\)").contains("searchCondition"), where + "\n" + s);
            assertFalse(method(where, s, "findById\\(").contains("searchCondition"), where + "\n" + s);
        });
    }

    @Test
    @DisplayName("JPA: a search that asks for nothing gives an update no condition, whatever the application adds")
    public void anUpdateCountsWhatTheRequestAsksFor() throws Exception {
        for (String architecture : ARCHITECTURES) {
            for (String language : new String[] {"java", "kotlin"}) {
                boolean kotlin = language.equals("kotlin");
                Generated p = generated("jpa", language, architecture);
                String none = kotlin ? "Specification<%s> { _, _, _ -> null })" : "(r, q, cb) -> null)";
                String leaves = kotlin ? "return@Specification null" : "return null;";
                // A row of HkDiagram is kept when it is deleted: a search always asks that it is not (@deleted).
                String kept = kotlin ? "own.expressions.isEmpty()" : "own.getExpressions().isEmpty()";
                String[][] services = {{"HkPost", "own == null"}, {"HkDiagram", "own == null || " + kept}};
                for (String[] service : services) {
                    String update = method(
                            language + " " + architecture,
                            p.file(service[0] + "CoreService"),
                            "updateBySpecification\\((dto: )?\\w+DTO( dto)?, (srchDTO: )?\\w+SrchDTO");
                    assertTrue(update.contains(".toSpec(srchDTO, " + String.format(none, service[0])), update);
                    assertFalse(update.contains(".toSpec(srchDTO)"), update);
                    assertTrue(update.contains("if (" + service[1] + ") " + leaves), update);
                    assertTrue(update.contains("cb.and(own, added)"), update);
                }
            }
        }
    }

    @Test
    @DisplayName("MyBatis: the condition's SQL is a fragment left empty, in parentheses where the method answers a map")
    public void theMapperReadsTheCondition() throws Exception {
        String xml = null;
        for (String language : new String[] {"java", "kotlin"}) {
            Generated p = generated("mybatis", language, "layered");
            String text = p.file("HkPostRepository.xml");
            if (xml != null) assertEquals(xml, text, "the statements are the same in either language");
            xml = text;
            String where = text.substring(text.indexOf("<sql id=\"where\">"));
            where = where.substring(0, where.indexOf("</sql>"));
            String asked = "            <if test=\"c != null\">\n"
                    + "                <trim prefix=\"AND (\" prefixOverrides=\"AND |OR \" suffix=\")\">"
                    + "<include refid=\"searchCondition\"/></trim>\n"
                    + "            </if>\n        </where>";
            assertTrue(where.contains(asked), where);
            assertTrue(where.indexOf("#{owner}") < where.indexOf("c != null"), "after the owner's: " + where);
            assertEquals(1, count(text, "    <sql id=\"searchCondition\">\n    </sql>\n"), text);
            String mapper = p.file("HkPostRepository");
            if (language.equals("kotlin")) {
                assertEquals(2, count(mapper, "@Param(\"c\") condition: Map<String, Any?>? = null"), mapper);
            } else {
                assertEquals(2, count(mapper, "@Param(\"c\") Map<String, Object> condition);"), mapper);
                assertTrue(
                        mapper.contains("return findBySearch(search, owner, orderBy, offset, limit, null);"), mapper);
                assertTrue(mapper.contains("return countBySearch(search, owner, null);"), mapper);
            }
        }
    }

    @Test
    @DisplayName("the query port carries the condition to its adapter, and keeps the methods it had")
    public void thePortCarriesTheCondition() throws Exception {
        for (String store : new String[] {"mybatis", "mongo"}) {
            boolean mybatis = store.equals("mybatis");
            Generated p = generated(store, "java", "hexagonal");
            String port = p.file("HkPostQueryPort");
            String type = mybatis ? "Map<String, Object>" : "Criteria";
            String[] now = {
                "List<HkPost> findAll(HkPostSrchDTO search, Object owner, Sort sort, " + type + " condition)",
                "Page<HkPost> findAll(HkPostSrchDTO search, Object owner, Pageable pageable, " + type + " condition)",
                "long count(HkPostSrchDTO search, Object owner, " + type + " condition)"
            };
            String adapter = p.file("HkPostRepositoryAdapter");
            for (String m : now) {
                assertTrue(port.contains("\t" + m + ";"), m + "\n" + port);
                assertTrue(adapter.contains("public " + m + " {"), m + "\n" + adapter);
            }
            assertTrue(
                    port.contains("default List<HkPost> findAll(HkPostSrchDTO search, Object owner, Sort sort) {"),
                    port);
            assertTrue(port.contains("    return findAll(search, owner, sort, null);"), port);
            assertTrue(port.contains("    return findAll(search, owner, pageable, null);"), port);
            assertTrue(port.contains("    return count(search, owner, null);"), port);
            assertTrue(port.contains(mybatis ? "import java.util.Map;" : "core.query.Criteria;"), port);
            // Handed on at each statement: the list, the page, its count and the count.
            assertEquals(
                    4,
                    count(adapter, "owner, condition)")
                            + count(adapter, "null, null, condition)")
                            + count(adapter, "pageable.getPageSize(), condition)"),
                    adapter);
        }
    }

    @Test
    @DisplayName("the query port of Kotlin does the same")
    public void theKotlinPortCarriesTheCondition() throws Exception {
        for (String store : new String[] {"mybatis", "mongo"}) {
            boolean mybatis = store.equals("mybatis");
            Generated p = generated(store, "kotlin", "ddd");
            String port = p.file("HkPostQueryPort");
            String type = mybatis ? "Map<String, Any?>?" : "Criteria?";
            String[] now = {
                "fun findAll(search: HkPostSrchDTO?, owner: Any?, sort: Sort?, condition: " + type + "): List<HkPost>",
                "fun findAll(search: HkPostSrchDTO?, owner: Any?, pageable: Pageable?, condition: " + type
                        + "): Page<HkPost>",
                "fun count(search: HkPostSrchDTO?, owner: Any?, condition: " + type + "): Long"
            };
            String adapter = p.file("HkPostRepositoryAdapter");
            for (String m : now) {
                assertTrue(port.contains("    " + m + "\n"), m + "\n" + port);
                assertTrue(adapter.contains("override " + m), m + "\n" + adapter);
            }
            assertTrue(port.contains("findAll(search, owner, sort, null)"), port);
            assertTrue(port.contains("findAll(search, owner, pageable, null)"), port);
            assertTrue(
                    port.contains("fun count(search: HkPostSrchDTO?, owner: Any?): Long = count(search, owner, null)"),
                    port);
            if (!mybatis) assertTrue(adapter.contains("Criteria().andOperator(asked, condition)"), adapter);
        }
    }

    @Test
    @DisplayName("elcoreMigrationCheck is told each method by the signature it has")
    public void theMigrationCheckIsTold() throws Exception {
        CodeRules[] stores = {new JpaServiceFileRules(), new MyBatisServiceFileRules(), new MongoServiceFileRules()};
        for (CodeRules store : stores) {
            for (SourceCode.TemplateSet set :
                    new SourceCode.TemplateSet[] {SourceCode.TemplateSet.V3, SourceCode.TemplateSet.KOTLIN}) {
                EntitySpec e = new EntitySpec("HkNote").domain("crm", "Crm").field("noteId", "long @id @sequence");
                for (String p : new String[] {"entity", "dto", "repository", "service"}) e.pkg(p, "io.acme.crm." + p);
                UpgradeNotes.reset();
                String s = new RuleEngine()
                        .templateSet(set)
                        .register(store)
                        .run(e, "service")
                        .render()
                        .replace("java.util.Map<", "Map<")
                        .replace("org.springframework.data.mongodb.core.query.Criteria", "Criteria");
                Map<String, String> notes = UpgradeNotes.of(UpgradeNotes.Kind.SERVICE_HOOK);
                UpgradeNotes.reset();
                assertEquals(3, notes.size(), notes.toString());
                for (String method : new String[] {"searchCondition", "shown", "shownInList"}) {
                    assertEquals(1, count(s, "    " + notes.get("HkNote#" + method) + " {"), notes + "\n" + s);
                }
            }
        }
    }
}
