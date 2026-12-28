package io.elasticore.base.model.loader.module;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** The words the DSL knows, for the tests of other packages. */
public final class DslWords {

    private DslWords() {}

    /** Every word after '@' that ElastiCORE reads, in lower case. */
    public static Set<String> known() {
        return AnnotationWords.KNOWN;
    }

    /** The letters of the places each word is read at, without the marks the generator makes and what is read everywhere. */
    public static Map<String, String> places() {
        Map<String, String> out = new TreeMap<String, String>();
        for (String word : AnnotationWords.KNOWN) {
            String[] row = AnnotationWords.row(word);
            if (!"-".equals(row[2]) && !"*".equals(row[1])) out.put(word, row[1]);
        }
        return out;
    }
}
