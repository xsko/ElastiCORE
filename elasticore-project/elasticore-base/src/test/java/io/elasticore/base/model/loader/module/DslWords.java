package io.elasticore.base.model.loader.module;

import java.util.Set;

/** The words the DSL knows, for the tests of other packages. */
public final class DslWords {

    private DslWords() {}

    /** Every word after '@' that ElastiCORE reads, in lower case. */
    public static Set<String> known() {
        return AnnotationWords.KNOWN;
    }
}
