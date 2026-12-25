package io.elasticore.springboot3.view;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonView;
import io.elasticore.springboot3.validation.MembersByKey;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A request as a create or an update reads it, on DTOs as the generator writes them. */
class RequestViewTest {

    static class Views {
        interface Create {}

        interface Update {}

        interface Read {}
    }

    /** Another domain's Views. */
    static class Other {
        static class Views {
            interface Create {}

            interface Update {}
        }
    }

    /** The application's own view, which is none of the generated ones. */
    interface Summary {}

    static class Base {
        @JsonView(Views.Read.class)
        private String madeBy;
    }

    static class MemberDTO extends Base {
        private String name;

        @JsonView(Views.Create.class)
        private String pin;

        @JsonView({Views.Update.class, Views.Read.class})
        private String grade = "NEW";

        @JsonView(Views.Read.class)
        private String role = "USER";

        @JsonView(Views.Read.class)
        private int score;

        @JsonView(Summary.class)
        private String summary;

        private LocalDate birth;
        private Address home;

        @MembersByKey
        private List<LineDTO> lines;

        private LineDTO[] more;
        private Map<String, Object> extra;
        private MemberDTO self;
    }

    static class Address {
        private String city;

        @JsonView(Other.Views.Create.class)
        private String code;

        private Address() {}
    }

    static class LineDTO {
        private String label;

        @JsonView(Views.Create.class)
        private Integer cost;

        /** Without a constructor to make a new one: nothing it starts with is known. */
        LineDTO(String label, Integer cost) {
            this.label = label;
            this.cost = cost;
        }
    }

    private static MemberDTO request() {
        MemberDTO dto = new MemberDTO();
        ((Base) dto).madeBy = "kim";
        dto.name = "hong";
        dto.pin = "1234";
        dto.grade = "GOLD";
        dto.role = "ADMIN";
        dto.score = 9;
        dto.summary = "s";
        dto.birth = LocalDate.of(2000, 1, 2);
        dto.home = new Address();
        dto.home.city = "Seoul";
        dto.home.code = "77";
        dto.lines = new ArrayList<>(Arrays.asList(new LineDTO("a", 5), null));
        dto.more = new LineDTO[] {new LineDTO("b", 6)};
        dto.extra = new HashMap<>(Map.of("line", new LineDTO("c", 7), "n", 1));
        dto.self = dto;
        return dto;
    }

    @Test
    void aCreateReadsWhatItsViewHasAndEveryFieldWithoutAView() {
        MemberDTO dto = request();

        assertThat(RequestView.of(dto, Views.Create.class)).isSameAs(dto);

        assertThat(dto.pin).isEqualTo("1234");
        // Back to what a new DTO has: the default, 0, null - and so in the parent class.
        assertThat(dto.grade).isEqualTo("NEW");
        assertThat(dto.role).isEqualTo("USER");
        assertThat(dto.score).isZero();
        assertThat(((Base) dto).madeBy).isNull();
        // No view, or none of the generated ones: as it was sent.
        assertThat(dto.name).isEqualTo("hong");
        assertThat(dto.birth).isEqualTo(LocalDate.of(2000, 1, 2));
        assertThat(dto.summary).isEqualTo("s");
        // What it carries is read by the same view, another domain's Views by its name.
        assertThat(dto.home.city).isEqualTo("Seoul");
        assertThat(dto.home.code).isEqualTo("77");
        assertThat(dto.lines.get(0).cost).isEqualTo(5);
    }

    @Test
    void anUpdateReadsItsOwnInWhatTheRequestCarriesToo() {
        MemberDTO dto = request();
        LineDTO inMap = (LineDTO) dto.extra.get("line");

        RequestView.of(dto, Views.Update.class);

        assertThat(dto.grade).isEqualTo("GOLD");
        assertThat(dto.pin).isNull();
        // Null, not the default of a new row: an update writes what is not null.
        assertThat(dto.role).isNull();
        assertThat(dto.score).isZero();
        assertThat(dto.home.code).isNull();
        assertThat(dto.home.city).isEqualTo("Seoul");
        assertThat(dto.lines.get(0).cost).isNull();
        assertThat(dto.lines.get(0).label).isEqualTo("a");
        assertThat(inMap.cost).isNull();
        // Matched with nothing the row holds, the entries of a list are new ones: a create's.
        assertThat(dto.more[0].cost).isEqualTo(6);
    }

    /** A line of an order: what a create reads of it, what an update does, and what neither does. */
    static class EntryDTO {
        private String label;

        @JsonView({Views.Create.class, Views.Read.class})
        private String serialNo;

        @JsonView({Views.Update.class, Views.Read.class})
        private String status = "NEW";

        @JsonView(Views.Read.class)
        private Integer seen = 0;

        @JsonView({Views.Update.class, Views.Read.class})
        private int count;

        private Address home;

        @MembersByKey
        private List<EntryDTO> parts;

        private List<EntryDTO> replaced;
    }

    private static EntryDTO entry(String name) {
        EntryDTO entry = new EntryDTO();
        entry.label = name;
        entry.serialNo = "S-" + name;
        entry.status = "SENT-" + name;
        entry.seen = 9;
        entry.count = 1234;
        entry.home = new Address();
        entry.home.code = "77";
        return entry;
    }

    private static final class OrderDTO {
        @MembersByKey
        private List<EntryDTO> lines;

        private EntryDTO first;
    }

    @Test
    void aMemberAnUpdateAddsIsReadByTheCreatesView() {
        OrderDTO order = new OrderDTO();
        EntryDTO added = entry("a");
        added.parts = Arrays.asList(entry("b"));
        order.lines = Arrays.asList(added);
        order.first = entry("c");
        RequestView.of(order, Views.Update.class);
        // Until the mapper asks, an entry is one that stands.
        assertThat(added.serialNo).isNull();
        assertThat(added.status).isEqualTo("SENT-a");

        assertThat(RequestView.asNew(added)).isSameAs(added);
        RequestView.asNew(order.first);

        for (EntryDTO entry : new EntryDTO[] {added, added.parts.get(0), order.first}) {
            assertThat(entry.serialNo).isEqualTo("S-" + entry.label);
            assertThat(entry.home.code).isEqualTo("77");
            // What a create does not read is what a new DTO starts with.
            assertThat(entry.status).isEqualTo("NEW");
            assertThat(entry.seen).isZero();
            assertThat(entry.count).isZero();
        }
    }

    @Test
    void theEntriesOfAListReplacedWholeAreNew() {
        OrderDTO order = new OrderDTO();
        EntryDTO standing = entry("a");
        standing.replaced = Arrays.asList(entry("b"));
        order.lines = Arrays.asList(standing);

        RequestView.of(order, Views.Update.class);

        assertThat(standing.serialNo).isNull();
        assertThat(standing.status).isEqualTo("SENT-a");
        assertThat(standing.replaced.get(0).serialNo).isEqualTo("S-b");
        assertThat(standing.replaced.get(0).status).isEqualTo("NEW");
    }

    @Test
    void anEntryOfSuchAListThatIsAStoredOneIsReadByTheUpdatesView() {
        OrderDTO order = new OrderDTO();
        EntryDTO standing = entry("a");
        EntryDTO held = entry("b");
        held.parts = Arrays.asList(entry("c"));
        standing.replaced = Arrays.asList(held);
        order.lines = Arrays.asList(standing);
        RequestView.of(order, Views.Update.class);

        assertThat(RequestView.asHeld(held)).isSameAs(held);
        for (EntryDTO entry : new EntryDTO[] {held, held.parts.get(0)}) {
            assertThat(entry.serialNo).isNull();
            assertThat(entry.status).isEqualTo("SENT-" + entry.label);
            assertThat(entry.count).isEqualTo(1234);
            assertThat(entry.home.code).isNull();
            // Neither reads it.
            assertThat(entry.seen).isNull();
        }

        // Found to be new after all.
        RequestView.asNew(held);
        assertThat(held.serialNo).isEqualTo("S-b");
        assertThat(held.status).isEqualTo("NEW");
        assertThat(held.count).isZero();
    }

    @Test
    void anEntryTheApplicationHasChangedKeepsWhatItSet() {
        EntryDTO standing = entry("a");
        EntryDTO held = entry("b");
        standing.replaced = Arrays.asList(held);
        RequestView.of(standing, Views.Update.class);
        held.serialNo = "set";
        held.status = "SET";

        RequestView.asHeld(held);
        assertThat(held.serialNo).isEqualTo("set");
        assertThat(held.status).isEqualTo("SET");

        // One no update's request brought, and one read as an update reads it already.
        EntryDTO own = entry("c");
        assertThat(RequestView.asHeld(own).status).isEqualTo("SENT-c");
        assertThat(RequestView.asHeld(standing).status).isEqualTo("SENT-a");
        assertThat(RequestView.asNew(standing).serialNo).isEqualTo("S-a");
    }

    @Test
    void whatAViewLeavesOutIsSaid() {
        assertThat(RequestView.leavesOut(EntryDTO.class, "serialNo", Views.Update.class))
                .isTrue();
        assertThat(RequestView.leavesOut(EntryDTO.class, "serialNo", Views.Create.class))
                .isFalse();
        assertThat(RequestView.leavesOut(EntryDTO.class, "label", Views.Update.class))
                .isFalse();
        assertThat(RequestView.leavesOut(MemberDTO.class, "madeBy", Views.Update.class))
                .isTrue();
    }

    /** The mapper runs after the application's own code: a value it has set is not the request's to take back. */
    @Test
    void whatTheApplicationHasSetSinceStays() {
        EntryDTO added = entry("a");
        RequestView.of(new ArrayList<>(List.of(Map.of("line", added))), Views.Update.class);
        added.serialNo = "OWN";
        added.status = "OWN";
        added.seen = 3;
        added.count = 5;

        RequestView.asNew(added);

        assertThat(added.serialNo).isEqualTo("OWN");
        assertThat(added.status).isEqualTo("OWN");
        assertThat(added.seen).isEqualTo(3);
        assertThat(added.count).isEqualTo(5);
    }

    @Test
    void aDtoNoUpdatesRequestBroughtIsLeftAsItIs() {
        EntryDTO own = entry("a");
        assertThat(RequestView.asNew(own).status).isEqualTo("SENT-a");
        assertThat(own.seen).isEqualTo(9);
        // Nor one a create read: its members are new, and read so already.
        OrderDTO order = new OrderDTO();
        order.lines = Arrays.asList(own);
        RequestView.of(order, Views.Create.class);
        own.status = "OWN";
        assertThat(RequestView.asNew(own).status).isEqualTo("OWN");
        assertThat((Object) RequestView.asNew(null)).isNull();
    }

    /** Asked for by the object, not by its equals: two entries that say the same are two. */
    @Test
    void entriesThatAreEqualAreToldApart() {
        class Equal extends EntryDTO {
            @Override
            public boolean equals(Object other) {
                return other instanceof Equal;
            }

            @Override
            public int hashCode() {
                return 1;
            }
        }
        Equal one = new Equal();
        Equal two = new Equal();
        ((EntryDTO) one).serialNo = "1";
        ((EntryDTO) two).serialNo = "2";
        RequestView.of(List.of(new HashMap<>(Map.of("a", one, "b", two))), Views.Update.class);

        RequestView.asNew(two);

        assertThat(((EntryDTO) one).serialNo).isNull();
        assertThat(((EntryDTO) two).serialNo).isEqualTo("2");
    }

    @Test
    void aBatchIsReadRowByRowAndNothingIsRefused() {
        List<MemberDTO> batch = Arrays.asList(request(), null, request());

        RequestView.of(batch, Views.Update.class);

        assertThat(batch.get(0).pin).isNull();
        assertThat(batch.get(2).pin).isNull();
        assertThat((Object) RequestView.of(null, Views.Update.class)).isNull();
        assertThat(RequestView.of("text", Views.Update.class)).isEqualTo("text");
    }
}
