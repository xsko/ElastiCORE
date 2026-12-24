package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.validation.InvariantViolationException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

/** Which member an entry writes: one of the root's own, once - and none for a key they do not have. */
@DisplayName("MemberMatch: an entry finds the root's own member by its key, once")
class MemberMatchTest {

    /** A line with a key of one part and one of two. */
    private record Line(Long id, String zone, Integer no) {}

    private static final Line ONE = new Line(1L, "a", 1);
    private static final Line TWO = new Line(2L, "a", 2);

    private static MemberMatch<Line> held() {
        return new MemberMatch<>(Arrays.asList(ONE, TWO));
    }

    private static Line take(MemberMatch<Line> held, Long id) {
        return held.take(Line::id, id);
    }

    @Test
    void theMemberWithTheKeyIsGivenOnce() {
        MemberMatch<Line> held = held();
        assertThat(take(held, 2L)).isSameAs(TWO);
        assertThat(take(held, 2L)).as("a second entry is another member").isNull();
        assertThat(take(held, 1L)).isSameAs(ONE);
    }

    @Test
    void aKeyTheRootDoesNotHoldAndNoKeyAreNoMembers() {
        assertThat(take(held(), 3L)).isNull();
        assertThat(take(held(), null)).isNull();
        assertThat(take(new MemberMatch<>(null), 1L)).isNull();
        // A member added in memory and not written yet has no key: an entry without one is not it.
        assertThat(take(new MemberMatch<>(Collections.singletonList(new Line(null, "a", 1))), null))
                .isNull();
    }

    @Test
    void everyPartOfAKeyDecides() {
        MemberMatch<Line> held = held();
        assertThat(held.take(m -> Arrays.asList(m.zone(), m.no()), Arrays.asList("b", 2)))
                .isNull();
        assertThat(held.take(m -> Arrays.asList(m.zone(), m.no()), Arrays.asList("a", null)))
                .isNull();
        assertThat(held.take(m -> Arrays.asList(m.zone(), m.no()), Arrays.asList("a", 2)))
                .isSameAs(TWO);
    }

    @Test
    void aKeyTheRequestGivesIsSentOnce() {
        MemberMatch<Line> held = held();
        assertThat(held.takeOnce("Line", Line::id, 1L)).isSameAs(ONE);
        assertThatThrownBy(() -> held.takeOnce("Line", Line::id, 1L))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessage("Line 1 is sent more than once");
        // One no member has is a new member's, and no less one member's.
        assertThat(held.takeOnce("Line", Line::id, 9L)).isNull();
        assertThatThrownBy(() -> held.takeOnce("Line", Line::id, 9L)).isInstanceOf(DuplicateKeyException.class);
        // Without a key there is nothing to be sent twice; the database asks for one.
        assertThat(held.takeOnce("Line", Line::id, null)).isNull();
        assertThat(held.takeOnce("Line", Line::id, null)).isNull();
    }

    @Test
    void aSecondReferenceNamesOneOfTheRootsOwn() {
        List<Line> lines = Arrays.asList(ONE, TWO);
        assertThat(MemberMatch.own(lines, Line::id, 2L, "reference.Order.best", "Line"))
                .isSameAs(TWO);
        for (List<Line> held : Arrays.asList(lines, Collections.<Line>emptyList(), null)) {
            assertThatThrownBy(() -> MemberMatch.own(held, Line::id, 9L, "reference.Order.best", "Line"))
                    .isInstanceOf(InvariantViolationException.class)
                    .hasMessage("Line 9 does not exist");
        }
    }

    /** A line that names another, and one with lines below it. */
    private record Bundle(Line named, List<Line> below) {}

    @Test
    void whatTheMembersNameIsTheRootsOwn() {
        List<Bundle> members = Arrays.asList(new Bundle(TWO, null), new Bundle(null, Arrays.asList(ONE)), null);
        MemberMatch.ownEach(members, Bundle::named, Arrays.asList(ONE, TWO), Line::id, "reference.Line.bundle", "Line");
        MemberMatch.ownEach(null, Bundle::named, null, Line::id, "reference.Line.bundle", "Line");
        assertThatThrownBy(() -> MemberMatch.ownEach(
                        members, Bundle::named, Arrays.asList(ONE), Line::id, "reference.Line.bundle", "Line"))
                .isInstanceOf(InvariantViolationException.class)
                .hasMessage("Line 2 does not exist");
        // One without a key is new: the save says what it lacks.
        MemberMatch.ownEach(
                Arrays.asList(new Bundle(new Line(null, "a", 1), null)), Bundle::named, null, Line::id, "x", "Line");

        assertThat(MemberMatch.below(members, m -> m == null ? null : m.below()))
                .containsExactly(ONE);
        assertThat(MemberMatch.below((List<Bundle>) null, Bundle::below)).isEmpty();
        assertThat(MemberMatch.all(Arrays.asList(ONE), null, Arrays.asList(TWO)))
                .containsExactly(ONE, TWO);
    }

    /** The one row a root may hold is given in a list, and an order without an address has none in it. */
    @Test
    void whatIsNotHeldIsNoMember() {
        List<Line> held = Arrays.asList(null, TWO);
        assertThat(MemberMatch.own(held, Line::id, 2L, "x", "Line")).isSameAs(TWO);
        assertThatThrownBy(() -> MemberMatch.own(Collections.singletonList(null), Line::id, 2L, "x", "Line"))
                .isInstanceOf(InvariantViolationException.class)
                .hasMessage("Line 2 does not exist");
        assertThatThrownBy(() -> MemberMatch.ownKeys(
                        Arrays.asList(new Line(5L, "a", 2)),
                        Line::no,
                        Collections.singletonList(null),
                        Line::id,
                        "x",
                        "Line"))
                .isInstanceOf(InvariantViolationException.class);
    }

    /** A member that says its reference by an id field: null says nothing, and int 2 is the key 2L. */
    @Test
    void aReferenceSaidByAFieldIsTheRootsOwnToo() {
        List<Line> held = Arrays.asList(ONE, TWO);
        List<Line> members = Arrays.asList(new Line(5L, "a", 2), new Line(6L, "a", null), null);
        MemberMatch.ownKeys(members, Line::no, held, Line::id, "reference.Line.next", "Line");
        MemberMatch.ownKeys(null, Line::no, held, Line::id, "reference.Line.next", "Line");
        assertThatThrownBy(() -> MemberMatch.ownKeys(
                        members, Line::no, Arrays.asList(ONE), Line::id, "reference.Line.next", "Line"))
                .isInstanceOf(InvariantViolationException.class)
                .hasMessage("Line 2 does not exist");
        assertThatThrownBy(() -> MemberMatch.ownKeys(members, Line::no, null, Line::id, "x", "Line"))
                .isInstanceOf(InvariantViolationException.class);
        MemberMatch.ownKeys(members, Line::zone, held, Line::zone, "x", "Line");
    }

    @Test
    void theListTheRootHoldsIsLeftAsItIs() {
        List<Line> lines = new ArrayList<>(Arrays.asList(ONE, TWO));
        take(new MemberMatch<>(lines), 1L);
        assertThat(lines).containsExactly(ONE, TWO);
    }

    @Test
    void anEmptyListSaysSomethingOnlyWhereThereAreMembers() {
        List<Line> none = Collections.emptyList();
        assertThat(MemberMatch.says(null, Arrays.asList(ONE))).isFalse();
        assertThat(MemberMatch.says(none, Arrays.asList(ONE))).isTrue();
        assertThat(MemberMatch.says(none, none)).isFalse();
        assertThat(MemberMatch.says(none, null)).isFalse();
        assertThat(MemberMatch.says(Arrays.asList(ONE), null)).isTrue();
    }
}
