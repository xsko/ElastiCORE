package io.elasticore.springboot3.mask;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MaskTypeTest {

    @Test
    void aPhoneNumberKeepsItsFirstThreeAndLastFourDigitsAndItsDashes() {
        assertEquals("010-****-5678", MaskType.PHONE.apply("010-1234-5678"));
        assertEquals("010****5678", MaskType.PHONE.apply("01012345678"));
        assertEquals("02-***-4567", MaskType.PHONE.apply("02-123-4567"));
        assertEquals("****", MaskType.PHONE.apply("1234"));
    }

    /** The number is never shown whole, however it is written: at least three of its digits are hidden. */
    @Test
    void aPhoneNumberIsMaskedHoweverItIsWritten() {
        String nbsp = "\u00a0";
        String[][] written = {
            // two separators in a row, blanks around: a CHAR(13) column pads with them
            {"01012345678  ", "010****5678  "},
            {"  01012345678", "  010****5678"},
            {"010  12345678", "010  ****5678"},
            {"010 -12345678", "010 -****5678"},
            {"010. 12345678", "010. ****5678"},
            {"--01012345678", "--010****5678"},
            {"010 - 1234 - 5678", "010 - **** - 5678"},
            // with the country, in brackets
            {"+82 10 12345678", "+82 1* ****5678"},
            {"82 10 12345678", "82 1* ****5678"},
            {"+82-10-1234-5678", "+82-1*-****-5678"},
            {"+821012345678", "+821*****5678"},
            {"(02) 123-4567", "(02) ***-4567"},
            {"02)123-4567", "02)***-4567"},
            // a group longer than one of a phone number's
            {"010-1-2345678", "010-*-***5678"},
            {"0101234-567-8", "010****-567-8"},
            // other blanks and full-width digits
            {"010" + nbsp + "1234" + nbsp + "5678", "010" + nbsp + "****" + nbsp + "5678"},
            {"01012345678" + nbsp + nbsp, "010****5678" + nbsp + nbsp},
            {"010\t1234\t5678", "010\t****\t5678"},
            {"０１０－１２３４－５６７８", "０１０－****－５６７８"},
            {"０１０１２３４５６７８", "０１０****５６７８"},
            // a short one: fewer of the first digits, and none of seven or less
            {"021234567", "02***4567"},
            {"1588-1234", "1***-1234"},
            {"123-4567", "***-****"},
            {"0505-123-4567", "0505-***-4567"},
            {"", ""}
        };
        for (String[] w : written) assertEquals(w[1], MaskType.PHONE.apply(w[0]), w[0]);
    }

    @Test
    void anEmailKeepsTwoLettersOfItsLocalPartAndItsDomain() {
        assertEquals("ho**********@example.com", MaskType.EMAIL.apply("hong.gildong@example.com"));
        assertEquals("a*@example.com", MaskType.EMAIL.apply("ab@example.com"));
        assertEquals("no******", MaskType.EMAIL.apply("not-mail"));
        // One letter is the whole of it; a handle has no domain to show.
        assertEquals("*@example.com", MaskType.EMAIL.apply("a@example.com"));
        assertEquals("**@example.com", MaskType.EMAIL.apply("a @example.com"));
        assertEquals("a*", MaskType.EMAIL.apply("ab"));
        assertEquals("*", MaskType.EMAIL.apply("a"));
        assertEquals("@h*******", MaskType.EMAIL.apply("@hong1234"));
        assertEquals("ki***********@b.com", MaskType.EMAIL.apply("kim@a.com,lee@b.com"));
        assertEquals("", MaskType.EMAIL.apply(""));
    }

    @Test
    void aNameKeepsItsFirstAndLastLetter() {
        assertEquals("홍*동", MaskType.NAME.apply("홍길동"));
        assertEquals("홍*", MaskType.NAME.apply("홍길"));
        assertEquals("남**수", MaskType.NAME.apply("남궁민수"));
        assertEquals("J*** ****h", MaskType.NAME.apply("John Smith"));
        assertEquals("*", MaskType.NAME.apply("홍"));
        // A no-break space is no letter: one letter and a blank is one letter.
        assertEquals("*\u00a0", MaskType.NAME.apply("홍\u00a0"));
        assertEquals("A*\u00a0\u00a0", MaskType.NAME.apply("Al\u00a0\u00a0"));
    }

    @Test
    void aPlateHidesItsLastFourDigits() {
        assertEquals("12가****", MaskType.PLATE.apply("12가3456"));
        assertEquals("123가****", MaskType.PLATE.apply("123가4567"));
        assertEquals("서울12가****", MaskType.PLATE.apply("서울12가3456"));
        assertEquals("12가****", MaskType.PLATE.apply("12가３４５６"));
    }

    @Test
    void aCardKeepsItsFirstAndLastFourDigits() {
        assertEquals("1234-****-****-3456", MaskType.CARD.apply("1234-5678-9012-3456"));
        assertEquals("１２３４********３４５６", MaskType.CARD.apply("１２３４５６７８９０１２３４５６"));
    }

    /** DIGITS and PARTS count the same digits and the same blanks (issue 355). */
    @Test
    void theShapesWithOptionsReadEveryDigitAndEveryBlank() {
        assertEquals("***-***-**６７８９", MaskType.maskDigits("１１０-１２３-４５６７８９", 0, 4));
        for (String blank : new String[] {" ", "\u00a0", "\u3000", "\t"}) {
            assertEquals("Kim" + blank + "*****", MaskType.maskParts("Kim" + blank + "Minsu", " ", 1), blank);
        }
        // A part between two blanks is a part, empty: what follows is not kept for it.
        assertEquals("Kim  *****", MaskType.maskParts("Kim  Minsu", " ", 2));
        // Another separator is that text alone.
        assertEquals("a b/* *", MaskType.maskParts("a b/c d", "/", 1));
    }

    @Test
    void aResidentNumberKeepsTheBirthDateAndTheNextDigit() {
        assertEquals("900101-1******", MaskType.RRN.apply("900101-1234567"));
        assertEquals("９００１０１-１******", MaskType.RRN.apply("９００１０１-１２３４５６７"));
    }
}
