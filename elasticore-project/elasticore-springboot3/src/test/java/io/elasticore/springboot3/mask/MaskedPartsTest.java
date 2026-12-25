package io.elasticore.springboot3.mask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.annotation.JsonView;
import io.elasticore.springboot3.view.RequestView;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The masked parts of a value object: what an answer shows of it, and what an update keeps. */
class MaskedPartsTest {

    /** As the domain rules write one: no setter, a copy with another value. */
    static class Address {
        private String city;
        private String tel;
        private Geo geo;

        protected Address() {}

        Address(String city, String tel, Geo geo) {
            this.city = city;
            this.tel = tel;
            this.geo = geo;
        }
    }

    static class Geo {
        private String memo;
        private int floor;

        protected Geo() {}

        Geo(String memo, int floor) {
            this.memo = memo;
            this.floor = floor;
        }

        int floor() {
            return floor;
        }
    }

    /** One whose equals leaves the masked part out. */
    static class Floor extends Geo {
        protected Floor() {}

        Floor(String memo, int floor) {
            super(memo, floor);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Floor f && f.floor() == floor();
        }

        @Override
        public int hashCode() {
            return floor();
        }
    }

    /** The value as a DTO of it holds it, in the layered JPA code. */
    public static class AddressDTO {
        private String tel;
    }

    interface Views {
        interface Create {}

        interface Update {}
    }

    /** One whose parts say views, and that holds the value inside it as a DTO too. */
    public static class PlaceDTO {
        private String city;

        @JsonView(Views.Create.class)
        private String tel;

        @JsonView(Views.Create.class)
        private GeoDTO geo;
    }

    public static class GeoDTO {
        private String memo;
        private Integer floor;
        private String ofTheDto;
    }

    /** What a DTO field of each kind says. */
    static class Annotated {
        @Mask(MaskType.PHONE)
        private String phone;

        @Mask(value = MaskType.PHONE, part = "tel")
        private Address one;

        @Mask(value = MaskType.PHONE, part = "tel")
        @Mask(value = MaskType.EMAIL, part = "geo.memo")
        private Address several;

        /** The options of issues 355 and 392. */
        @Mask(value = MaskType.DIGITS, tail = 4, part = "tel")
        @Mask(using = MasksTest.BaseAddressMask.class, scope = MaskScope.LIST, part = "city")
        private Address options;
    }

    private static List<Mask> masks(String field) {
        try {
            return MaskedParts.masks(
                    Annotated.class.getDeclaredField(field).getAnnotation(Mask.class),
                    Annotated.class.getDeclaredField(field).getAnnotation(Mask.List.class));
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void theAnswerShowsACopyWithThePartsMaskedAndTheValueStaysAsItIs() {
        Address home = new Address("Seoul", "010-1234-5678", new Geo("hong@example.com", 3));

        Address shown = (Address) MaskedParts.shown(home, masks("several"), false);

        assertThat(shown.tel).isEqualTo("010-****-5678");
        assertThat(shown.geo.memo).isEqualTo("ho**@example.com");
        assertThat(shown.city).isEqualTo("Seoul");
        assertThat(shown.geo.floor).isEqualTo(3);
        assertThat(home.tel).isEqualTo("010-1234-5678");
        assertThat(home.geo.memo).isEqualTo("hong@example.com");
    }

    @Test
    void aValueThatCallsItsMaskedCopyEqualIsShownMaskedAllTheSame() {
        Address home = new Address("Seoul", null, new Floor("hong@example.com", 3));

        Address shown = (Address) MaskedParts.shown(home, masks("several"), false);

        assertThat(shown.geo.memo).isEqualTo("ho**@example.com");
    }

    @Test
    void aPartThatIsNullStaysNullAndAListIsShownItemByItem() {
        Address bare = new Address("Seoul", null, null);
        assertThat(MaskedParts.shown(bare, masks("several"), false)).isSameAs(bare);
        assertThat(MaskedParts.shown(null, masks("several"), false)).isNull();

        List<?> shown = (List<?>) MaskedParts.shown(
                Arrays.asList(new Address("Seoul", "010-1234-5678", null), null), masks("one"), false);
        assertThat(((Address) shown.get(0)).tel).isEqualTo("010-****-5678");
        assertThat(shown.get(1)).isNull();
    }

    @Test
    void thePartIsMaskedWithTheOptionsOfItsMaskAndInItsScope() {
        String city = "경기도 성남시 분당구 판교역로 166";
        Address home = new Address(city, "010-1234-5678", null);

        Address one = (Address) MaskedParts.shown(home, masks("options"), false);
        assertThat(one.tel).isEqualTo("***-****-5678");
        assertThat(one.city).isEqualTo(city);
        assertThat(((Address) MaskedParts.shown(home, masks("options"), true)).city)
                .isEqualTo("경기도 성남시 분당구 **** ***");
        // A list of values is a list whatever holds it.
        List<?> list = (List<?>) MaskedParts.shown(Arrays.asList(home), masks("options"), false);
        assertThat(((Address) list.get(0)).city).isEqualTo("경기도 성남시 분당구 **** ***");

        // What the update compares with is the same mask, whatever its scope.
        Address sent = new Address("경기도 성남시 분당구 **** ***", "***-****-5678", null);
        for (String part : new String[] {"tel", "city"}) {
            sent = MaskedParts.keep(home, sent, part, Masks.of(Annotated.class, "options", part));
        }
        assertThat(sent.tel).isEqualTo("010-1234-5678");
        assertThat(sent.city).isEqualTo(city);
        assertThatThrownBy(() -> Masks.of(Annotated.class, "options", "geo.memo"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Annotated.options.geo.memo has no @Mask");
    }

    @Test
    void aMaskOfTheTextItselfIsNoPart() {
        assertThat(MaskedParts.whole(masks("phone")).value()).isEqualTo(MaskType.PHONE);
        assertThat(MaskedParts.whole(masks("one"))).isNull();
        assertThat(MaskedParts.masks(null, null)).isEmpty();
    }

    @Test
    void anUpdateKeepsThePartSentBackAsShown() {
        Address stored = new Address("Seoul", "010-1234-5678", new Geo("hong@example.com", 3));
        Address sent = new Address("Busan", "010-****-5678", new Geo("ho**@example.com", 4));

        Address kept = MaskedParts.keep(stored, sent, "tel", MaskType.PHONE);
        kept = MaskedParts.keep(stored, kept, "geo.memo", MaskType.EMAIL);

        assertThat(kept.tel).isEqualTo("010-1234-5678");
        assertThat(kept.geo.memo).isEqualTo("hong@example.com");
        // The rest is what the request said, and the request's own value is not touched.
        assertThat(kept.city).isEqualTo("Busan");
        assertThat(kept.geo.floor).isEqualTo(4);
        assertThat(sent.tel).isEqualTo("010-****-5678");
    }

    @Test
    void anUpdateWritesAnyOtherText() {
        Address stored = new Address("Seoul", "010-1234-5678", null);
        for (String tel : new String[] {"010-9999-0000", "010-****-0000", null}) {
            Address sent = new Address("Seoul", tel, null);
            assertThat(MaskedParts.keep(stored, sent, "tel", MaskType.PHONE)).isSameAs(sent);
        }
        Address sent = new Address("Seoul", "010-****-5678", null);
        assertThat(MaskedParts.keep(null, sent, "tel", MaskType.PHONE)).isSameAs(sent);
        assertThat(MaskedParts.keep(new Address("Seoul", null, null), sent, "tel", MaskType.PHONE))
                .isSameAs(sent);
        assertThat(MaskedParts.keep(stored, (Address) null, "tel", MaskType.PHONE))
                .isNull();
        assertThat(MaskedParts.keep(stored, sent, "geo.memo", MaskType.EMAIL)).isSameAs(sent);
    }

    @Test
    void theDtoOfAValueKeepsThePartToo() {
        AddressDTO sent = new AddressDTO();
        sent.tel = "010-****-5678";
        AddressDTO kept = MaskedParts.keep(new Address("Seoul", "010-1234-5678", null), sent, "tel", MaskType.PHONE);
        assertThat(kept.tel).isEqualTo("010-1234-5678");
    }

    @Test
    void aPartNoAnswerShowsIsKeptWhereTheRequestLeavesItOut() {
        Address stored = new Address("Seoul", "010-1234-5678", new Geo("secret", 3));

        Address left = MaskedParts.keepUnshown(stored, new Address("Busan", null, new Geo(null, 4)), "tel");
        left = MaskedParts.keepUnshown(stored, left, "geo.memo");
        assertThat(left.tel).isEqualTo("010-1234-5678");
        assertThat(left.city).isEqualTo("Busan");
        assertThat(left.geo.memo).isEqualTo("secret");
        assertThat(left.geo.floor).isEqualTo(4);

        Address said = new Address("Busan", "02-1", null);
        assertThat(MaskedParts.keepUnshown(stored, said, "tel")).isSameAs(said);
        // A value object the request does not send at all is not made for its part.
        assertThat(MaskedParts.keepUnshown(stored, said, "geo.memo")).isSameAs(said);
        assertThat(MaskedParts.keepUnshown(null, said, "tel")).isSameAs(said);
        assertThat(MaskedParts.keepUnshown(stored, (Address) null, "tel")).isNull();
        assertThat(MaskedParts.keepUnshown(new Address("Seoul", null, null), left, "tel"))
                .isSameAs(left);
    }

    private static PlaceDTO updated() {
        PlaceDTO sent = new PlaceDTO();
        sent.city = "Busan";
        sent.tel = "02-1";
        sent.geo = new GeoDTO();
        sent.geo.memo = "sent";
        return RequestView.of(sent, Views.Update.class);
    }

    /** What an update does not read of a value a DTO holds: the stored part, in the class the DTO holds it as. */
    @Test
    void aPartAnUpdateDoesNotReadIsKept() {
        Address stored = new Address("Seoul", "010-1234-5678", new Geo("secret", 3));
        PlaceDTO sent = updated();
        assertThat(sent.tel).isNull();

        PlaceDTO kept = MaskedParts.keepUnshown(stored, MaskedParts.keepUnshown(stored, sent, "tel"), "geo");

        assertThat(kept.city).isEqualTo("Busan");
        assertThat(kept.tel).isEqualTo("010-1234-5678");
        assertThat(kept.geo.memo).isEqualTo("secret");
        assertThat(kept.geo.floor).isEqualTo(3);
        assertThat(kept.geo.ofTheDto).isNull();
    }

    /** And where the row has no value, the one sent is a new one: a create would have read it. */
    @Test
    void aValueARowDidNotHaveIsReadAsNew() {
        PlaceDTO sent = MaskedParts.keepUnshown(null, updated(), "tel");
        assertThat(sent.tel).isEqualTo("02-1");
        assertThat(sent.geo.memo).isEqualTo("sent");
        // Nor the value inside it, of a row that has the outer one.
        record Holder(Address home) {}
        class HolderDTO {
            private final PlaceDTO home = updated();
        }
        HolderDTO outer = new HolderDTO();
        assertThat(MaskedParts.keepUnshown(new Holder(null), outer, "home.tel")).isSameAs(outer);
        assertThat(outer.home.tel).isEqualTo("02-1");
    }

    private static final MaskedParts.Kept[] KEPT = {
        MaskedParts.masked("tel", MaskType.PHONE),
        MaskedParts.masked("geo.memo", Masks.of(Annotated.class, "several", "geo.memo")),
        MaskedParts.unshown("geo.secret")
    };

    /** A value with a part of each kind: the note is shown, the secret is not. */
    static class Spot extends Geo {
        private String secret;
        private BigDecimal fee;

        protected Spot() {}

        Spot(String memo, String secret, String fee) {
            super(memo, 1);
            this.secret = secret;
            this.fee = new BigDecimal(fee);
        }
    }

    private static Address stored(String city, String tel, String secret) {
        return new Address(city, tel, new Spot("hong@example.com", secret, "1.50"));
    }

    /** As a client that read it sends it back: the masks, no secret, and a number as JSON has it. */
    private static Address asShown(String city, String tel) {
        return new Address(city, tel, new Spot("ho**@example.com", null, "1.5"));
    }

    private static List<String> said(List<Address> list) {
        return list.stream()
                .map(a -> a.city + " " + a.tel + " " + a.geo.memo + " " + ((Spot) a.geo).secret)
                .collect(Collectors.toList());
    }

    private static final List<Address> STORED = Arrays.asList(
            stored("Seoul", "010-1111-4444", "s1"),
            stored("Busan", "010-2222-4444", "s2"),
            stored("Jeju", "010-3333-5555", "s3"));

    @Test
    void anEntryOfAListSentBackAsShownIsTheStoredOneWhereverItStands() {
        // The two first are masked alike: what else they show tells them apart.
        List<Address> kept = MaskedParts.keepEach(
                STORED,
                Arrays.asList(
                        asShown("Jeju", "010-****-5555"),
                        asShown("Busan", "010-****-4444"),
                        asShown("Seoul", "010-****-4444")),
                KEPT);
        assertThat(said(kept))
                .containsExactly(
                        "Jeju 010-3333-5555 hong@example.com s3",
                        "Busan 010-2222-4444 hong@example.com s2",
                        "Seoul 010-1111-4444 hong@example.com s1");

        // One taken out: the others are not moved up into its numbers.
        assertThat(said(MaskedParts.keepEach(STORED, Arrays.asList(asShown("Busan", "010-****-4444")), KEPT)))
                .containsExactly("Busan 010-2222-4444 hong@example.com s2");
    }

    @Test
    void anEntryThatWasChangedIsTheOneAtItsPlaceOrTheOneWhoseMasksItHas() {
        // As many as before: each stands where it stood.
        Address moved = asShown("Daegu", "010-****-4444");
        List<Address> kept = MaskedParts.keepEach(
                STORED, Arrays.asList(asShown("Seoul", "010-****-4444"), moved, asShown("Jeju", "02-1")), KEPT);
        assertThat(said(kept))
                .containsExactly(
                        "Seoul 010-1111-4444 hong@example.com s1",
                        "Daegu 010-2222-4444 hong@example.com s2",
                        "Jeju 02-1 hong@example.com s3");
        assertThat(moved.tel).isEqualTo("010-****-4444");

        // The place of the first is taken by the entry that moved there: by its masks.
        kept = MaskedParts.keepEach(
                STORED.subList(1, 3),
                Arrays.asList(asShown("Jeju", "010-****-5555"), asShown("Ulsan", "010-****-4444")),
                KEPT);
        assertThat(said(kept))
                .containsExactly("Jeju 010-3333-5555 hong@example.com s3", "Ulsan 010-2222-4444 hong@example.com s2");

        // One more, or one less: by the masks.
        kept = MaskedParts.keepEach(
                STORED,
                Arrays.asList(
                        new Address("New", "010-9999-0000", new Spot("a@b.co", "own", "2")),
                        asShown("Gwangju", "010-****-5555")),
                KEPT);
        assertThat(said(kept))
                .containsExactly("New 010-9999-0000 a@b.co own", "Gwangju 010-3333-5555 hong@example.com s3");
    }

    /** An entry whose parts a create and an update do not read alike. */
    public static class StopDTO {
        private String city;

        @JsonView(Views.Create.class)
        private String code;

        @JsonView(Views.Update.class)
        private String note;

        static StopDTO of(String city, String code, String note) {
            StopDTO stop = new StopDTO();
            stop.city = city;
            stop.code = code;
            stop.note = note;
            return stop;
        }

        @Override
        public String toString() {
            return city + " " + code + " " + note;
        }
    }

    public static class RouteDTO {
        private List<StopDTO> stops;
    }

    @Test
    void anEntryIsReadAsTheUpdateReadsItWhereItIsAStoredOneAndAsACreateWhereItIsNew() {
        RouteDTO sent = new RouteDTO();
        sent.stops = Arrays.asList(
                StopDTO.of("Seoul", "sent", "n1"),
                StopDTO.of("Busan", "sent", "changed"),
                StopDTO.of("Jeju", "sent", "x"));
        RequestView.of(sent, Views.Update.class);
        List<StopDTO> stored = Arrays.asList(StopDTO.of("Seoul", "c1", "n1"), StopDTO.of("Busan", "c2", "n2"));

        // The second is told by nothing: it says another note, and the list is longer.
        List<StopDTO> kept = MaskedParts.keepEach(stored, sent.stops, MaskedParts.unshown("code"));
        assertThat(kept).hasToString("[Seoul c1 n1, Busan sent null, Jeju sent null]");

        // As many as before: each stands where it stood.
        sent.stops = Arrays.asList(StopDTO.of("Seoul", "sent", "n1"), StopDTO.of("Busan", "sent", "changed"));
        RequestView.of(sent, Views.Update.class);
        assertThat(MaskedParts.keepEach(stored, sent.stops, MaskedParts.unshown("code")))
                .hasToString("[Seoul c1 n1, Busan c2 changed]");
    }

    @Test
    void aNewEntryIsWrittenAsSentAndAnEmptyListStaysEmpty() {
        List<Address> sent = Arrays.asList(asShown("Seoul", "010-****-4444"), null);
        assertThat(said(MaskedParts.keepEach(null, sent.subList(0, 1), KEPT)))
                .containsExactly("Seoul 010-****-4444 ho**@example.com null");
        assertThat(MaskedParts.keepEach(STORED, Arrays.asList((Address) null), KEPT))
                .containsExactly((Address) null);
        assertThat(MaskedParts.keepEach(STORED, Collections.<Address>emptyList(), KEPT))
                .isEmpty();
        assertThat(MaskedParts.keepEach(STORED, (List<Address>) null, KEPT)).isNull();
        // An entry nothing is masked in is told by the rest of it alone.
        Address bare = new Address("Seoul", null, null);
        assertThat(MaskedParts.keepEach(STORED, Arrays.asList(bare), KEPT)).containsExactly(bare);
    }

    /** What a DTO holds as DTOs has its masks there: one inside another, and the entries of a list. */
    @Test
    void theMaskOfAPartIsFoundOnTheDtoThatHoldsIt() {
        class Pin {
            @Mask(value = MaskType.DIGITS, tail = 4)
            private String acct;
        }
        class Box {
            private Pin pin;
        }
        class Order {
            private Box box;
            private List<Box> boxes;
            private List<? extends Box> more;
            private String plain;
        }
        for (String held : new String[] {"box", "boxes", "more"}) {
            assertThat(Masks.of(Order.class, held, "pin.acct").apply("123456789"))
                    .isEqualTo("*****6789");
        }
        assertThatThrownBy(() -> Masks.of(Order.class, "box", "pin.none")).hasMessageContaining("has no @Mask");
        assertThatThrownBy(() -> Masks.of(Order.class, "plain", "acct")).hasMessageContaining("has no @Mask");
        assertThatThrownBy(() -> Masks.of(Order.class, "none", "acct")).hasMessageContaining("has no @Mask");
    }

    @Test
    void aCopyForARowLeavesTheOthers() {
        PlaceDTO sent = new PlaceDTO();
        sent.city = "Busan";
        PlaceDTO own = MaskedParts.copyOf(sent);
        own.city = "Seoul";
        assertThat(own).isNotSameAs(sent);
        assertThat(sent.city).isEqualTo("Busan");
    }

    /** A value the mask cannot be applied to is refused: shown as it is, it would be the plain text. */
    @Test
    void whatCannotBeMaskedIsRefusedRatherThanShown() {
        record Fixed(String tel) {}
        assertThatThrownBy(() -> MaskedParts.shown(new Fixed("010-1234-5678"), masks("one"), false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no constructor without arguments")
                .hasMessageNotContaining("1234");
        assertThatThrownBy(() -> MaskedParts.shown(new Geo("m", 3), masks("one"), false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no field tel");
        assertThatThrownBy(() -> MaskedParts.keep(new Geo("m", 3), new Geo("m", 3), "tel", MaskType.PHONE))
                .isInstanceOf(IllegalStateException.class);
    }
}
