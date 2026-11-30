### Changes (contributing - CI time and the mutation gate)

#### CI builds in parallel, PIT spreads a large class over its threads, and the mutation gate shows its timeouts
- Why: a pull request waited 12-15 minutes for the build job and up to 28.7 minutes for the mutation job (PR 388).
  The build ran one task at a time on a four-core runner. PIT put all mutations of a class in one unit, so the 104
  mutations of one large new class ran in one JVM while three threads idled. PIT's default timeout margin
  (1.25 x the test time + 4 s) timed out mutants that cannot loop, restarting a JVM each time, and the gate counted
  those timeouts as detected without saying so: PR 388 passed at 75.8%, 69.4% without its 10 timeouts.
- What (`.github/workflows/ci.yml`, `gradle/quality.gradle`, `build.gradle`, `CONTRIBUTING.md`):
  - The build job runs `./gradlew build --parallel`. On a pull request it adds `-x errorprone`: the static analysis
    job compiles the same three libraries with Error Prone and fails on an ERROR. A push keeps Error Prone in `build`.
    A workstation keeps the serial default; `gradle.properties` has no `org.gradle.parallel`.
  - `elasticore-base:test` runs after the samples' generation tasks (`elcore`, `elcore3`, `elcore3clean`, `elcore3ts`,
    `elcoreDdl`) and elasticore-template's `compileJava`. Its tests read files these tasks write: the
    2.x reference tree and the samples' blueprints. A serial build kept them apart by chance; `mustRunAfter` keeps
    them apart in a parallel one.
  - PIT: at most 8 mutations to a unit (`--mutationUnitSize`, `-PmutationUnitSize=`; passed as an argument
    provider, since gradle-pitest-plugin 1.19 has no setting for it). The timeout margin is 1.5 x + 10 s on CI and 2 x + 20 s on a
    workstation.
  - `diffMutation` prints KILLED, TIMED_OUT, SURVIVED and NO_COVERAGE apart, in the log and in the job summary. It
    still counts a timeout as detected, and now also fails when more than 10% of the detected mutations timed out
    (`mutationMaxTimeoutShare`, a gate setting like the minimum: CI takes only what the workflow sets).
  - CONTRIBUTING.md: the timeout rule, and the local rule: for a change over about 300 library lines, do not run
    `diffMutation` on a workstation; CI's mutation job is the measurement. A local run uses `-PmutationThreads=1`.
- Checked: `./gradlew help` configures the build with the new settings (gradle-pitest-plugin 1.19.0). Timings were
  measured on CI with `workflow_dispatch` (main's code, and PR 388's change against its base).
- Files: `.github/workflows/ci.yml`, `gradle/quality.gradle`, `build.gradle`, `CONTRIBUTING.md`.
