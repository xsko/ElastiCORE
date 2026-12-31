package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("a search that fetches relations: every sort it offers, and a condition on a list")
class FetchedSortsTest extends Behavior {

    private static final String REEL = "/shop/reel";

    @Test
    @DisplayName("a row of another domain is fetched with the one that refers to it")
    void aRowOfAnotherDomain() {
        relationsAreFetched();
        long capital = post(VISITOR, "/account/capital", of("name", "Paris")).is(200).id("capitalId");
        long loom = post(VISITOR, "/shop/loom", of("name", "l", "capitalNo", capital)).is(200).id("loomId");
        JsonNode found = post(VISITOR, "/shop/loom/search", of()).is(200).at("content");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).path("loomId").asLong()).isEqualTo(loom);
        assertThat(found.get(0).path("capitalName").asText()).isEqualTo("Paris");
    }

    private long spool(String name) {
        return post(VISITOR, "/shop/spool", of("name", name)).is(200).id("spoolId");
    }

    private long reel(String title, long home, long seen, Object... hues) {
        Object knots = list(of("text", "x1"), of("text", "y1"));
        long id = post(
                        VISITOR,
                        REEL,
                        of(
                                "title",
                                title,
                                "homeSpoolId",
                                home,
                                "seenSpoolId",
                                seen,
                                "idleSpoolId",
                                seen,
                                "mustSpoolId",
                                home,
                                "hues",
                                list(hues),
                                "knots",
                                knots))
                .is(200)
                .id("reelId");
        if (!membersWritten()) for (String text : new String[] {"x1", "y1"}) knot(text, id);
        return id;
    }

    /** A row of the list, where the root does not write them. The tests are compiled without JPA too: called by name. */
    private void knot(String text, long reel) {
        Object em = ReflectionTestUtils.invokeMethod(context.getBean("entityManagerFactory"), "createEntityManager");
        Object tx = ReflectionTestUtils.invokeMethod(em, "getTransaction");
        ReflectionTestUtils.invokeMethod(tx, "begin");
        String hql = "insert into Knot (text, reel) select '" + text + "', r from Reel r where r.reelId = " + reel;
        ReflectionTestUtils.invokeMethod(
                (Object) ReflectionTestUtils.invokeMethod(em, "createMutationQuery", hql), "executeUpdate");
        ReflectionTestUtils.invokeMethod(tx, "commit");
        ReflectionTestUtils.invokeMethod(em, "close");
    }

    @Autowired
    private ApplicationContext context;

    private List<Long> found(Object... search) {
        List<Long> out = new ArrayList<>();
        for (JsonNode row : post(VISITOR, REEL + "/search", of(search)).is(200).at("content")) {
            out.add(row.path("reelId").asLong());
        }
        return out;
    }

    @Test
    @DisplayName("each term the API offers sorts, each row once, and the pages hold what the whole has")
    void everyOfferedTerm() {
        relationsAreFetched();
        long a = spool("a");
        long b = spool("b");
        long c = spool("c");
        long one = reel("sorted 1", c, a, "RED");
        long two = reel("sorted 2", a, b, "RED");
        long three = reel("sorted 3", b, c, "RED");
        long[] byHome = {two, three, one};
        long[] bySeen = {one, two, three};

        String refused = post(VISITOR, REEL + "/search", of("sortCode", "none+"))
                .is(400)
                .at("detail")
                .asText();
        Matcher offered = Pattern.compile("sort by one of \\[([^\\]]*)]").matcher(refused);
        assertThat(offered.find()).as(refused).isTrue();
        List<String> terms = Arrays.asList(offered.group(1).split(", "));
        assertThat(terms)
                .contains("reelId", "title", "home.name", "home.spoolId", "seen.name", "seen.spoolId", "idle.name")
                .contains("idle.spoolId", "must.name", "must.spoolId");
        for (String term : terms) {
            List<Long> up = found("title", "sorted", "sortCode", term + "+");
            List<Long> down = found("title", "sorted", "sortCode", term + "-");
            // The keys of the spools were made in the order of their names.
            boolean home = term.startsWith("home") || term.startsWith("must");
            assertThat(up).as(term).containsExactly(box(home ? byHome : bySeen));
            assertThat(down).as(term).containsExactly(up.get(2), up.get(1), up.get(0));
            List<Long> paged = new ArrayList<>();
            for (int page = 0; page < 3; page++) {
                paged.addAll(found("title", "sorted", "sortCode", term + "+", "pageSize", 1, "pageNumber", page));
            }
            assertThat(paged).as(term).isEqualTo(up);
        }
    }

    @Test
    @DisplayName("rows that are equal in the sort come in the order of their keys, none on two pages, by default too")
    void rowsThatAreEqual() {
        relationsAreFetched();
        long spool = spool("e");
        List<Long> rows = new ArrayList<>();
        for (int i = 0; i < 5; i++) rows.add(reel("equal", spool, spool));
        for (String term : new String[] {"", "title-", "home.spoolId-", "idle.name+", "must.name-,seen.name+"}) {
            List<Long> paged = new ArrayList<>();
            for (int page = 0; page < 3; page++) {
                paged.addAll(found("title", "equal", "sortCode", term, "pageSize", 2, "pageNumber", page));
            }
            assertThat(paged).as(term).isEqualTo(rows);
        }
    }

    @Test
    @DisplayName("a condition of the application's own that joins a list gives a row once, whichever sort and page")
    void aConditionOfItsOwn() {
        relationsAreFetched();
        long a = spool("a");
        long b = spool("b");
        long one = reel("own 1", b, a, "RED", "BLU");
        long two = reel("own 2", a, b, "RED", "BLU");
        reel("own 3", a, a);

        assertThat(found("title", "own", "hued", true)).containsExactlyInAnyOrder(one, two);
        for (String term : new String[] {"seen.name+", "home.name-", "reelId+"}) {
            assertThat(found("title", "own", "hued", true, "sortCode", term))
                    .as(term)
                    .containsExactly(one, two);
            for (int page = 0; page < 2; page++) {
                assertThat(found("title", "own", "hued", true, "sortCode", term, "pageSize", 1, "pageNumber", page))
                        .as(term + " " + page)
                        .containsExactly(page == 0 ? one : two);
            }
        }
    }

    private static Long[] box(long[] ids) {
        return Arrays.stream(ids).boxed().toArray(Long[]::new);
    }

    @Test
    @DisplayName("a search by a field of the rows in a list: each row once whatever it matches, with its whole list")
    void aFieldOfARowInAList() {
        relationsAreFetched();
        long spool = spool("k");
        // Each with the knots x1 and y1.
        long one = reel("tied 1", spool, spool);
        long two = reel("tied 2", spool, spool);

        assertThat(found("title", "tied", "knot", "x1", "sortCode", "reelId+")).containsExactly(one, two);
        assertThat(found("title", "tied", "knot", "z")).isEmpty();
        // Two conditions on one list are asked of one row of it: no knot is x1 and y1.
        assertThat(found("title", "tied", "knot", "x1", "knotLike", "x")).contains(one);
        assertThat(found("title", "tied", "knot", "x1", "knotLike", "y")).isEmpty();
        Object[][] both = {{"knotLike", "1"}, {"knotIn", list("x1", "y1", "z")}};
        for (Object[] asked : both) {
            for (int page = 0; page < 2; page++) {
                Answer answer = post(
                                VISITOR,
                                REEL + "/search",
                                of(
                                        "title",
                                        "tied",
                                        asked[0],
                                        asked[1],
                                        "sortCode",
                                        "reelId+",
                                        "pageSize",
                                        1,
                                        "pageNumber",
                                        page))
                        .is(200);
                assertThat(answer.at("totalElements").asLong())
                        .as("" + asked[0])
                        .isEqualTo(2);
                assertThat(answer.at("content")).as("" + asked[0]).hasSize(1);
                JsonNode row = answer.at("content").path(0);
                assertThat(row.path("reelId").asLong()).as("" + asked[0]).isEqualTo(page == 0 ? one : two);
                assertThat(row.path("knots")).as("" + asked[0]).hasSize(2);
            }
        }
    }

    @Test
    @DisplayName("a row with two of the values asked for comes once, and is counted once")
    void aListIsAsked() {
        relationsAreFetched();
        long spool = spool("d");
        long both = reel("asked 1", spool, spool, "RED", "BLU");
        long blue = reel("asked 2", spool, spool, "BLU");

        Answer first = post(
                        VISITOR,
                        REEL + "/search",
                        of(
                                "title",
                                "asked",
                                "hues",
                                list("RED", "BLU"),
                                "sortCode",
                                "seen.name+,reelId+",
                                "pageSize",
                                1))
                .is(200);
        assertThat(first.at("totalElements").asLong()).isEqualTo(2);
        assertThat(first.at("content").path(0).path("reelId").asLong()).isEqualTo(both);
        assertThat(found(
                        "title",
                        "asked",
                        "hues",
                        list("RED", "BLU"),
                        "sortCode",
                        "reelId+",
                        "pageSize",
                        1,
                        "pageNumber",
                        1))
                .containsExactly(blue);
        assertThat(found("title", "asked", "hues", list("RED"))).containsExactly(both);
    }
}
