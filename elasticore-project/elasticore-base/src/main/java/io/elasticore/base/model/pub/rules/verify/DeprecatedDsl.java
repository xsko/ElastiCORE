package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.util.ConsoleLog;

/**
 * The DSL that still generates as before but has a better way to be written: {@code @search(isnull)}, for
 * {@code @searchFlag}. The search DTO rule says it (SourceCode.dslNoticeOnce), once per field, and advises the flag
 * only where the flag is taken. The DSL 3.1 no longer reads at all is RemovedDsl's, under a heading of its own.
 *
 * A notice, not a DSL warning. A warning (DSL_WARN) is counted by elcoreValidate -Pstrict, so a project that builds
 * today would fail its CI for a feature that still works. The notices are kept under their own key: printed after the
 * DSL warnings and listed in the validation report, never counted.
 */
final class DeprecatedDsl {

    /** The ConsoleLog key of the notices; -Pstrict counts DSL_WARN only. */
    static final String NOTICE = SourceCode.DSL_DEPRECATED;

    /** The heading the notices are printed under. */
    static final String HEADER = "[elcore3] Deprecated DSL - still generated (a notice: -Pstrict does not count it):";

    private DeprecatedDsl() {}

    /** Prints the stored notices under their heading and clears them. */
    static int print() {
        return ConsoleLog.printRemainingAsOrphans(NOTICE, HEADER, "  ", false);
    }
}
