package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

/** A page of what SQL of the model's own finds, and how many rows it finds in all. No request reaches the repository. */
class NativePageTest extends Behavior {

    private static final Sort DOWN = Sort.by(Sort.Direction.DESC, "reading");

    @Autowired
    private ApplicationContext context;

    /** The queries read every meter there is, so the four are made once for all the tests. */
    private static boolean made;

    @BeforeEach
    void meters() {
        nativePagesAreAnswered();
        if (made) return;
        made = true;
        for (int reading : new int[] {-30, -10, -20, 0}) {
            post(VISITOR, "/shop/meter", of("name", "m" + reading, "reading", reading)).is(200);
        }
    }

    private <T> T found(String query, int most, PageRequest page) {
        return ReflectionTestUtils.invokeMethod(context.getBean("meterRepository"), query, most, page);
    }

    private static List<Object> readings(Slice<?> page) {
        return page.getContent().stream()
                .map(meter -> ReflectionTestUtils.<Object>invokeMethod(meter, "getReading"))
                .toList();
    }

    @Test
    @DisplayName("each page of it, sorted by a column, and the count of all")
    void aPage() {
        Page<?> first = found("pageBelow", 0, PageRequest.of(0, 2, DOWN));
        assertThat(readings(first)).containsExactly(-10, -20);
        assertThat(first.getTotalElements()).isEqualTo(3);

        Page<?> second = found("pageBelow", 0, PageRequest.of(1, 2, DOWN));
        assertThat(readings(second)).containsExactly(-30);
        assertThat(second.getTotalElements()).isEqualTo(3);
    }

    @Test
    @DisplayName("a query with WITH, and one with UNION, is counted too")
    void aPageOfMoreThanOneSelect() {
        Page<?> with = found("pageOfWith", 0, PageRequest.of(0, 2, DOWN));
        assertThat(readings(with)).containsExactly(-10, -20);
        assertThat(with.getTotalElements()).isEqualTo(3);

        Page<?> union = found("pageOfUnion", -15, PageRequest.of(0, 2, DOWN));
        assertThat(readings(union)).containsExactly(0, -20);
        assertThat(union.getTotalElements()).isEqualTo(3);
    }

    @Test
    @DisplayName("a query that locks its rows is counted without the lock")
    void aPageThatLocks() {
        Page<?> held = found("pageHeld", 0, PageRequest.of(0, 2));
        assertThat(held.getContent()).hasSize(2);
        assertThat(held.getTotalElements()).isEqualTo(3);
    }

    @Test
    @DisplayName("a Slice says whether there are more")
    void aSlice() {
        Slice<?> first = found("sliceBelow", 0, PageRequest.of(0, 2, DOWN));
        assertThat(readings(first)).containsExactly(-10, -20);
        assertThat(first.hasNext()).isTrue();

        Slice<?> second = found("sliceBelow", 0, PageRequest.of(1, 2, DOWN));
        assertThat(readings(second)).containsExactly(-30);
        assertThat(second.hasNext()).isFalse();
    }
}
