### Changed (build time - the mutation gate finds the tests of a class once)

#### The JVMs that try mutations read the names of the tests
- Why: PIT's JUnit 5 plugin learns which tests a class has by running all of them. The coverage run needs that; each JVM
  that tries mutations did it again, for every class with a test of its mutations, before it tried the first. In #597 the
  mutations took 22 to 48 minutes in each of eight jobs, and the limit of 120 seconds for a mutation did not reach that time.
- After: the coverage run leaves the names in `build/pit-tests`, and those JVMs read them. A class without such a file is
  run as before, and the coverage run always runs the tests. The tests a mutation gets, and what counts as detected, are
  the same. Nothing of what ElastiCORE ships or generates changes.
- Checked: `KnownTestsFinderTest`; seven mutations of #597 with three test classes have the same verdicts, in 9 seconds
  after 31.
- Files: `KnownTestsFinder`, `KnownTestsPluginFactory` (`elasticore-quality-tools`), `gradle/quality.gradle`.
