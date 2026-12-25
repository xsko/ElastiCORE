### Bug Fixes (elasticore-base - the class path of an application)

#### An application with a native query starts on Spring Boot 3.4 and later: `elasticore-base` brings no JSqlParser any more
- Why: `elasticore-base` depended on `com.github.jsqlparser:jsqlparser:4.0`, and both runtime libraries bring `elasticore-base`. Spring
  Data JPA reads every native query with the JSqlParser it finds on the class path, and each of its releases needs a version of its
  own. With 4.0 an application with a native query - `nativeQuery: true` in `repository:`, or an `@Query(nativeQuery = true)` the
  developer wrote - did not start on Spring Boot 3.4, 3.5 and 4.0 (`NoSuchFieldError: allowComplexParsing`) or 4.1
  (`NoSuchMethodError`), and on 3.3 the query failed when it was called (`NoClassDefFoundError`). No single version suits them all.
- Now the jar of `elasticore-base` holds the parser's classes under a package of its own, `io.elasticore.shaded.jsqlparser`, and
  neither its POM nor its Gradle metadata names JSqlParser. It is the same parser, so what is read from the DSL's SQL is the same.
  This holds however a project gets the generator: the Gradle and Maven plugins, `implementation`, `annotationProcessor`, a `JavaExec`
  of its own, or `DslLoader` in the application.
- A JSqlParser the application adds itself, for Spring Data, MyBatis-Plus or its own code, is the only one it sees, in the version it says.
- The parser is used under the Apache License 2.0: `META-INF/LICENSE` and `META-INF/NOTICE` are in the jar. The SBOMs of `elasticore-base`,
  the two runtime libraries and the Maven plugin still list it, below `elasticore-base`. A release has as many files as before.
- When upgrading: an `exclude` of JSqlParser added for this can go. A page of a native `@Query` of the
  developer's with `WITH`, `UNION`, `SELECT DISTINCT s.*`, a subquery in its `FROM` or an `ORDER BY` inside a subquery needs a `countQuery`, or a
  JSqlParser the project adds (migration guide, "Smaller changes"); with 4.0 only the page of a `UNION` on Spring Boot 3.2 worked, every
  other page of a native query failed. Generated code does not change.
- Checked: from a repository folder, as a user gets it, an application with a native query of the DSL and one of its own starts and
  answers on Spring Boot 3.2.12, 3.3.2, 3.4.13, 3.5.16 (3.0 and 2.x code), 4.0.10 and 4.1.2 with Gradle, and on 3.5.16 and 4.0.10 with Maven; with
  3.1.0-rc5 those from 3.4.13 on do not start. `NativeQueryTest` runs such a query over JPA and MyBatis in Java and Kotlin, layered and hexagonal, and
  fails in JPA with the 4.0 back on the class path; the behaviour tests had no native query before. `PublishedGeneratorTest`
  opens the jar and the POM as they are published.
  `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `elasticore-base/build.gradle` (`bundleParser`), `gradle/publishing.gradle` (the configuration `bundled`), `gradle/quality.gradle`,
  `NOTICE`, `SqlQueryInfo`, `PortModelLoader`, `RepositoryModelLoader`; the migration guide, `RELEASING.md`, `CONTRIBUTING.md`; tests
  `NativeQueryTest`, `PublishedGeneratorTest`.
