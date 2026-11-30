### Changes (contributing - CI time and the mutation gate)

#### elasticore-base's tests start first on two JVMs, a large change's mutation is a sample, and a nightly run mutates it all
- Why: in the parallel build `elasticore-base:test` is the critical path, and it started late: Gradle runs one task of
  a project at a time, and base's Error Prone compile and javadoc held the project while its test classes waited
  (compileTestJava started at 228 s, compileJava ended at 50 s). Then it ran about 8 min next to the samples' tests in
  one JVM. The mutation job still took 23.5 min for PR 388's 946 changed library lines.
- What (`build.gradle`, `elasticore-project/elasticore-base/build.gradle`, `gradle/quality.gradle`,
  `.github/workflows/ci.yml`, `CONTRIBUTING.md`, `ValidateTest`):
  - elasticore-base's `errorprone` and `javadoc` run after its `test`, and no other module's tests start before
    base's `compileTestJava`. The ordering of step 1 (base's tests after the samples' generation) stays.
  - elasticore-base's tests run on two JVMs on CI (`maxParallelForks = CI ? 2 : 1`); a workstation keeps one.
    Each JVM takes whole classes. `ValidateTest` checked that a validation leaves no overlay directory behind by
    comparing the whole temporary directory before and after, which another test JVM changes meanwhile; it now
    waits a few seconds for a new directory to go and fails only on one that stays.
  - `diffMutation`: above 400 changed library lines (`mutationLines`, a gate setting; 0 = no limit) it mutates the
    lines whose `(file:line).hashCode()` is 0 mod k, k = ceil(lines / 400): the same lines on every run, every k-th
    line of every file. It logs `sampled N of M changed lines`. The 70% and the 10% timeout rule are unchanged.
  - A nightly run (`schedule`, on main; or a dispatch with `full`) runs only the mutation job, with
    `mutationLines=0` and `mutationsPerLine=0`, against the commit of the last successful nightly run (else the last
    commit older than a day, else `HEAD~20`). Its report is the `mutation-report` artifact; a failure turns the
    run red.
- Files: `build.gradle`, `elasticore-project/elasticore-base/build.gradle`, `gradle/quality.gradle`,
  `.github/workflows/ci.yml`, `CONTRIBUTING.md`, `ValidateTest.java`.
