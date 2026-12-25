### Bug Fixes (v3 - warnings of the second run in one JVM)

#### A warning said once is said once by each run
- Why: eight rules kept what they had said in a set of their own, which lived as long as the JVM. A second generation in the same JVM said
  nothing of it: a `mappedBy` that names no relation, a `Page` of a query that cannot be counted, `commands:` of an entity without a behaviour
  class, a field `@event` does not have, a relation into another domain, a repository query the ports leave out, a project rule that is never
  called, `httpPort: spring` on Spring Boot 3.
- Now they ask `SourceCode.firstInRun`, which each run starts anew, as `dslWarnOnce` does.
- **When upgrading**: nothing changes with the Gradle and the Maven plugin, which start a JVM for each run. It is the tests that generate more
  than once in one, and took a warning said before for one that is missing.
- Checked: `EachRunSaysItsWarningsTest` (new): two runs of one project say the same, and no rule holds such a set of its own.
- Files: `SourceCode`, `RuleEngine`, `SpecFactory`, `JpaEntityAnnotationRules`, `RepositoryBaseRules`, `DddCommandRules`, `DddDomainEventRules`,
  `DddReferenceRules`, `DddRepositoryPortRules`.
