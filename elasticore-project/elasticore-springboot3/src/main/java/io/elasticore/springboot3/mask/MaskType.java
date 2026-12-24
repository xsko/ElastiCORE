package io.elasticore.springboot3.mask;

import java.util.ArrayList;
import java.util.List;

/**
 * How a value is masked in a response. Separators (dashes, spaces, dots) are kept where they stand; only the
 * characters that identify the person are replaced with '*'. A digit is a digit in any script (a full-width one
 * too), and a blank any blank (a no-break space too): a value written another way is masked all the same.
 */
public enum MaskType {

    /**
     * A phone number: written in three groups of digits, the middle one masked - 010-1234-5678 becomes
     * 010-****-5678 and 02-123-4567 02-***-4567; written any other way, the first three and the last four digits
     * kept, fewer of the first where less than three would be hidden, none of seven digits or less.
     */
    PHONE {
        @Override
        public String apply(String value) {
            List<Integer> groups = digitGroups(value);
            // A first or last group longer than a phone number's holds the number itself (82 10 12345678).
            if (groups.size() == 3 && groups.get(0) <= 4 && groups.get(2) <= 4) {
                return maskRange(value, groups.get(0), groups.get(0) + groups.get(1));
            }
            int digits = countDigits(value);
            return digits <= 7 ? maskRange(value, 0, digits) : maskDigits(value, Math.min(3, digits - 7), 4);
        }
    },

    /**
     * An e-mail address: the first two characters of the local part and the domain kept - ho*****@example.com; the
     * first alone of two, none of one.
     */
    EMAIL {
        @Override
        public String apply(String value) {
            // Nothing before the @ is no address with a domain to show: a handle, masked as a text without one.
            int at = value.lastIndexOf('@');
            String local = at < 0 || countLetters(value.substring(0, at)) == 0 ? value : value.substring(0, at);
            int letters = countLetters(local);
            return keepFirst(local, letters > 2 ? 2 : letters - 1) + value.substring(local.length());
        }
    },

    /**
     * A person's name: the first and the last character kept - a three-letter Korean name keeps its family name and
     * its last letter, a two-letter one its family name only.
     */
    NAME {
        @Override
        public String apply(String value) {
            int letters = countLetters(value);
            if (letters <= 1) return maskAll(value);
            int seen = 0;
            StringBuilder sb = new StringBuilder();
            for (int cp : value.codePoints().toArray()) {
                if (isBlank(cp)) {
                    sb.appendCodePoint(cp);
                    continue;
                }
                seen++;
                boolean keep = seen == 1 || (letters > 2 && seen == letters);
                if (keep) sb.appendCodePoint(cp);
                else sb.append('*');
            }
            return sb.toString();
        }
    },

    /** A car's number plate: its last four digits masked - 12GA3456 becomes 12GA****. */
    PLATE {
        @Override
        public String apply(String value) {
            int digits = countDigits(value);
            return maskRange(value, Math.max(0, digits - 4), digits);
        }
    },

    /** A card number: the first four and the last four digits kept - 1234-****-****-3456. */
    CARD {
        @Override
        public String apply(String value) {
            return maskDigits(value, 4, 4);
        }
    },

    /** A resident registration number: the birth date and the next digit kept - 900101-1******. */
    RRN {
        @Override
        public String apply(String value) {
            return maskDigits(value, 7, 0);
        }
    },

    /**
     * Digits: every digit masked but the first {@link Mask#head()} and the last {@link Mask#tail()}, the separators
     * kept - {@code tail = 4} makes 110-123-456789 ***-***-**6789. A number with no more digits than head and tail
     * together is masked whole. Without the options ({@code apply}), every digit is masked.
     */
    DIGITS {
        @Override
        public String apply(String value) {
            return maskDigits(value, 0, 0);
        }
    },

    /**
     * Parts: the value split at {@link Mask#separator()} (a space unless given), the first {@link Mask#keep()} parts
     * kept and every other character but white space masked, the separators kept - {@code keep = 1} makes
     * "Kim Minsu" "Kim *****". Without the options ({@code apply}), every part is masked.
     */
    PARTS {
        @Override
        public String apply(String value) {
            return maskParts(value, " ", 0);
        }
    },

    /** All: every character masked but white space - "101 202" becomes "*** ***". */
    ALL {
        @Override
        public String apply(String value) {
            return maskAll(value);
        }
    };

    /** The value as a response shows it. */
    public abstract String apply(String value);

    /** Every digit but the first {@code head} and the last {@code tail} replaced; a short number keeps none. */
    static String maskDigits(String value, int head, int tail) {
        int digits = countDigits(value);
        if (digits <= head + tail) return maskRange(value, 0, digits);
        return maskRange(value, head, digits - tail);
    }

    /** The digits from the {@code from}-th (counting from 0) up to but not including the {@code to}-th replaced. */
    static String maskRange(String value, int from, int to) {
        StringBuilder sb = new StringBuilder(value.length());
        int seen = 0;
        for (int cp : value.codePoints().toArray()) {
            boolean digit = Character.isDigit(cp);
            if (digit && seen >= from && seen < to) sb.append('*');
            else sb.appendCodePoint(cp);
            if (digit) seen++;
        }
        return sb.toString();
    }

    private static int countDigits(String value) {
        return (int) value.codePoints().filter(Character::isDigit).count();
    }

    /** How many digits each run of digits has, in order: 3, 4, 4 for 010-1234-5678 - and for (010) 1234 - 5678. */
    private static List<Integer> digitGroups(String value) {
        List<Integer> groups = new ArrayList<>();
        int run = 0;
        for (int cp : value.codePoints().toArray()) {
            if (Character.isDigit(cp)) {
                run++;
            } else if (run > 0) {
                groups.add(run);
                run = 0;
            }
        }
        if (run > 0) groups.add(run);
        return groups;
    }

    /** A blank of any kind: Character.isWhitespace leaves the no-break ones out. */
    private static boolean isBlank(int cp) {
        return Character.isWhitespace(cp) || Character.isSpaceChar(cp);
    }

    /** The characters that are no blank. */
    private static int countLetters(String value) {
        return (int) value.codePoints().filter(cp -> !isBlank(cp)).count();
    }

    private static String keepFirst(String value, int keep) {
        StringBuilder sb = new StringBuilder();
        int[] cps = value.codePoints().toArray();
        for (int i = 0; i < cps.length; i++) {
            if (i < keep) sb.appendCodePoint(cps[i]);
            else sb.append('*');
        }
        return sb.toString();
    }

    /**
     * The first {@code keep} parts of the value, split at {@code separator}, kept; the rest masked but its white space,
     * the separators kept. An empty separator makes the value one part. A blank one is any blank: the same name written
     * with a no-break space has the same parts.
     */
    static String maskParts(String value, String separator, int keep) {
        if (separator == null || separator.isEmpty()) return keep > 0 ? value : maskAll(value);
        boolean blank = separator.length() == 1 && isBlank(separator.charAt(0));
        StringBuilder sb = new StringBuilder(value.length());
        int part = 0;
        int from = 0;
        while (true) {
            int at = blank ? indexOfBlank(value, from) : value.indexOf(separator, from);
            String piece = at < 0 ? value.substring(from) : value.substring(from, at);
            sb.append(part < keep ? piece : maskAll(piece));
            if (at < 0) break;
            int next = at + separator.length();
            sb.append(value, at, next);
            from = next;
            part++;
        }
        return sb.toString();
    }

    /** Every blank is one char: there is none beyond the first plane. */
    private static int indexOfBlank(String value, int from) {
        for (int i = from; i < value.length(); i++) {
            if (isBlank(value.charAt(i))) return i;
        }
        return -1;
    }

    static String maskAll(String value) {
        StringBuilder sb = new StringBuilder();
        value.codePoints().forEach(cp -> {
            if (isBlank(cp)) sb.appendCodePoint(cp);
            else sb.append('*');
        });
        return sb.toString();
    }
}
