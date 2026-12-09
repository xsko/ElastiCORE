### Bug Fixes (elcoreMigrationCheck, elcoreValidate - why a check failed)

#### A migration check that stops says why at the top of its report, and the Gradle task fails with the reason
- Why: when the model check refused the model (an enum code longer than its field, for one), `elcoreMigrationCheck`
  skipped the checks that follow the generation and added one note at the end of `build/elasticore/migration-check.md`:
  "The generation failed or the model check did not pass". It did not say which of the two, nor what; the sections
  it had not reached said "None.", and the Summary counted 0 removed. The reason was a red console line above the file
  list, and Gradle said only `Process '...java.exe' finished with non-zero exit value 1` - for `elcoreValidate` too (#481).
- Before: a report that reads as a check that found nothing; the failure only in the console log.
- After:
  - The report has, above its Summary, `## The check did not finish`: "The model check failed (n) - the 3.0 build stops
    on this model too. Fix these and run the check again:" ("the build" for a project 3.x generated, whose check is of
    its next build) and each failure in the console's words (or, when files
    could not be generated, their count and the notes of the run). The sections it did not reach - what the build
    would remove or no longer write and the code that uses it - say "Not checked - the run stopped.", and so do the
    two Summary lines that count them.
  - The console says the failures again at the end, as `elcore3` does: "[elcore3] the model check failed (n) - fix
    these and run the check again:" and each one.
  - The generator writes the first reason and the report's path to a file the build names
    (`elasticore.failure.file`); the plugin's `elcoreMigrationCheck` and `elcoreValidate` read it and fail with
    "elcoreMigrationCheck failed: [shop] enum Channel.STORE: field 'code' value 'STORE' (length 5) exceeds max
    length 3. ... - the report: .../build/elasticore/migration-check.md". `elcoreValidate` names its first model check
    failure, or the reasons of its report's first line. Without the file (an older generator, a run refused before it
    began) the task says "failed (exit value 1) - the reason is in its output above". A check that fails after the
    generation - a file the checks that follow could not read - gives the first note said since as its reason. The file
    is fixed while the build is configured, so the tasks stay usable with the configuration cache; one the task cannot
    delete first (held open on Windows) does not fail it, and is read only when it was written after the task started.
  - A build that sets `ignoreExitValue = true` on either task itself keeps it: the task then does not fail, as before.
  - The checks that follow the generation (what the build removes and the code that uses it, the advice order, `@Lob`
    strings) read the project's sources once rather than each from the disk again.
  - The migration guide (en, ko) says so in its step 2.
- Checked: `MigrationCheckTest.aModelTheCheckRefusesIsSaidAtTheTopOfTheReport` (the issue's enum on a project 2.x
  generated: the report's top, the sections not checked, the console's end, the reason file),
  `MigrationPreviewTest.aRunThatStoppedSaysWhyAtTheTop` (files that could not be generated, the first reason, the
  words for a project 3.x generated), `MigrationPreviewTest.aFailureAfterTheGenerationIsItsFirstNote`, `ValidateTest` (the
  reason file of a model check failure and of `-Pstrict`, none when it passes), `ElastiCorePluginTest`
  (`aFailedCheckSaysWhy`, a file an earlier run left included; `aFailingCheckFailsTheTaskWithItsReason` runs both tasks
  in a real build with `--configuration-cache`, a stand-in process writing the reason, and a build's own
  `ignoreExitValue = true`). Generated output does not change.
- Files: `elasticore-base/.../rules/verify/RulesGenRunner.java`, `MigrationPreview.java`,
  `elasticore-gradle-plugin/.../ElastiCorePlugin.java`, `elasticore-migration-guide.md` (en, ko), the tests above.
