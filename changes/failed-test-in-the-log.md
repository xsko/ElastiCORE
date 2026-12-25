### Tests (the build)

#### The log of a build has the message of a failed test
- Why: it had the exception and its line, `AssertionError at ValueObjectTest.java:56`. What was expected and what came stood in the HTML report alone, on CI an artifact to download.
- Now every module writes the message below the name of the test: the libraries, both plugins, the samples and the combinations of `elasticore-behavior`. A message of more than 71 lines is cut in the
  middle, for a test that looks into a generated file gives the whole file; the report has all of it.
- Checked: a test that fails with a short message, with a file of 900 lines and with a cause, in a module of each kind.
- Files: `gradle/test-log.gradle` (new), `build.gradle`, `build.gradle` of the Gradle plugin.
