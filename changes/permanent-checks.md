### Tests (the generator - what holds for every model)

#### Rules every run of the generator in a test is held to
- Why: a defect was found by the test written for it, and the same one in another model by a user. A test looked at what it was about, and nothing else its run had written.
- Now every test that builds a model, over 1500 of them, goes through `CheckedRun`: no source file is written twice with two texts (names compared without case, as Windows and macOS keep them, and in a build of several modules each module's for itself), unless a
  warning says that the two are one file or 2.x did it (`output = 'v2'` writes the key class of an entity for each of its DTOs), and nothing ends in a stack trace. A test calls `CheckedRun` where it
  called `RulesGenRunner`, also as the main class of a JVM of its own; one that goes past it, in any module, fails `CheckedRunTest`. A run that passes and names no file fails too: nothing was asked of it.
  `MavenBuildTest`, whose builds run the generator, asks the rules of their logs. A model that breaks a rule by a known defect names it
  (`CheckedRun.runWithout`), and that test fails once the defect is fixed, until the exception is taken away.

#### Models made at random
- `RandomColumnsTest`: the column of each field - own, inherited, in a value, in a value in a value - by the rule of the annotation guide, compared with the class or `orm.xml`, the mapper XML, the
  tables and indexes on H2, `schema.yml` and the semantic model. A field may be named as another's column, and two may change places.
- `RandomHistoriesTest`, `MigrationHistoriesTest`: a project the last release built goes on with this generator. The migrations are run on H2 over a row with a value of its own in every
  field: the value is where the code now reads it, and the tables end as those of a new database. The release is the last one on Maven Central, `elasticoreUpgradeFromVersion` in
  `gradle.properties`: a setting of its own, since a release commit names the release before Central has it, and set once Central does (`RELEASING.md`, step 7). `ReleaseVersionsTest` finds one that
  was never released; the nightly run says when it is behind. Without a network that ever had it the tests are skipped and say so; on CI they fail.
- The seeds are the same in every build, and new ones each night. A failure prints the smallest model that shows it, and the line that runs the seed again.

#### What holds on one machine alone
- Why: tests that passed on Windows and on a slow machine failed on CI. A folder's files come in the file system's order, and two migrations written within one second have one version.
- Now `ListingOrderTest` reads the sources and the tests of every module: a file taken out of a listing by its place - the first, the last, a list compared with another - has it sorted before.
  `CheckedRun` gives each run a second of its own; a test that sets `elasticore.ddl.now` has the time it says.
- It found one place in the generator: the build that stops for code 2.x generated names one file of it, and which one was the file system's to say. Now it is the first by its path
  (`RulesGenRunner`).

#### At night
- `ModuleLivesTest`: a project of three modules lived twice, once with modules left out of some builds; the two have to end the same.
- `DamagedModelsTest`: a model with one thing wrong in it is built, or refused with its file and line.
- `ELCORE_BUILD_TWICE=true`: every build of every test is repeated without a change. Nothing may be written, `elcoreValidate` finds nothing, and the DDL runs on H2.
- Files: tests of `elasticore-base`, its `build.gradle`; `gradle.properties`, `RELEASING.md`.
