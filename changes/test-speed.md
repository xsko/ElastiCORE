### Changed (build time - the generator reads less, the tests run side by side)

#### A project of many domains with contract tests is generated faster
- Why: `testCode: contract` looks for the project's `@SpringBootApplication`, and read every Java and Kotlin source of the
  project from the disk again for each domain. The names a file hides (`java`, `org`, `io`) and the entities an aggregate
  holds were searched for with a pattern each time they were asked for.
- After: a source is read again only where its time or its size is another, and one written less than a tenth of a second
  before it was read is not kept at all. The other two ask the cheap question first. What is generated is the same.
- Checked: the whole suite of elasticore-base, `elcoreRulesCheck -Pstrict` and `elcoreTreeCheck`.
- Files: `RulesGenRunner`, `HiddenPackages`, `MetaInfo`, `SpecFactory`.

#### The tests of elasticore-base leave the guides out of the projects they generate
- Why: two megabytes were copied into each of some thousands of projects.
- After: the test task sets `elasticore.guides.deploy=false`, which no build of a project does; `GuideDeployerTest`,
  `GuideIndexTest` and `QuietRunTest`, which are about the guides, copy them.
- Files: `GuideDeployer`, `elasticore-base/build.gradle`, `gradle/quality.gradle`.

#### CI shares the build and the mutation gate out among jobs
- Why: the build took 49 minutes in one job, and the mutation gate up to 2 hours 46 minutes.
- After: the generator's tests run in three jobs (`-PtestShard=1/3`), the behaviour applications in four and the other
  modules with the compatibility checks in one; the changed lines are mutated in eight (`-PmutationShard=1/8`). The two
  checks a pull request requires keep their names and gather the parts: the coverage of the change is measured over what
  all the tests ran (`-PcoverageData`), and the share of detected mutations over all eight results
  (`-PmutationResults`). A part that failed or did not run fails the check.
- A mutation gets at most 120 seconds of the tests of its line, the quickest first (`-PmutationTestSeconds`), and counts
  as survived when they do not detect it: the limit can fail the gate and never pass it. The nightly run has no limit.
- PIT's JUnit 5 plugin learns the tests of a class by running them, and each JVM that tries mutations did so for every
  class with a test of them before it tried the first. The coverage run leaves their names for those JVMs
  (`KnownTestsFinder`, `elasticore-quality-tools`). Which test runs, and what it is asked, is the same.
- Files: `.github/workflows/ci.yml`, `.github/scripts/`, `gradle/quality.gradle`, `elasticore-base/build.gradle`.
