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

@DisplayName("a search that fetches relations: every sort it offers, and a condition on a list")
class FetchedSortsTest extends Behavior {

    private static final String REEL = "/shop/reel";

    private long rack(String name) {
        return post(VISITOR, "/shop/rack", of("name", name)).is(200).id("rackId");
    }

    private long reel(String title, long home, long seen, Object... hues) {
        Object knots = list(of("text", "x"), of("text", "y"));
        return post(
                        VISITOR,
                        REEL,
                        of(
                                "title",
                                title,
                                "homeRackId",
                                home,
                                "seenRackId",
                                seen,
                                "idleRackId",
                                seen,
                                "mustRackId",
                                home,
                                "hues",
                                list(hues),
                                "knots",
                                knots))
                .is(200)
                .id("reelId");
    }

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
        long a = rack("a");
        long b = rack("b");
        long c = rack("c");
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
                .contains("reelId", "title", "home.name", "home.rackId", "seen.name", "seen.rackId", "idle.name")
                .contains("idle.rackId", "must.name", "must.rackId");
        for (String term : terms) {
            List<Long> up = found("title", "sorted", "sortCode", term + "+");
            List<Long> down = found("title", "sorted", "sortCode", term + "-");
            // The keys of the racks were made in the order of their names.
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
        long rack = rack("e");
        List<Long> rows = new ArrayList<>();
        for (int i = 0; i < 5; i++) rows.add(reel("equal", rack, rack));
        for (String term : new String[] {"", "title-", "home.rackId-", "idle.name+", "must.name-,seen.name+"}) {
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
        long a = rack("a");
        long b = rack("b");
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
    @DisplayName("a row with two of the values asked for comes once, and is counted once")
    void aListIsAsked() {
        relationsAreFetched();
        long rack = rack("d");
        long both = reel("asked 1", rack, rack, "RED", "BLU");
        long blue = reel("asked 2", rack, rack, "BLU");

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
