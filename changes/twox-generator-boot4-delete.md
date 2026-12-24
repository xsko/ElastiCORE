### Bug Fixes (the code 2.x generates on Spring Boot 4 - the delete by search)

#### `elcore` with `output = 'v2'` writes a delete by search that compiles on Spring Boot 4
- Why (issue 567): the env guide and the README say that on Spring Boot 4 the code of `output = 'v2'` reads the rows and
  removes them (`findAll` + `deleteAll`), as Spring Data JPA 4 has no `delete(Specification)`. Only `elcore3` wrote it so. A
  build that keeps 2.x's code runs the 2.x generator (`elcore`), which wrote `delete(specification)`: every
  `XxxCoreService` failed to compile.
- Now the 2.x generator writes the same three lines for Spring Boot 4. For Spring Boot 3 its output is byte for byte what it was.
- What to do: regenerate. A CoreService you edited keeps your text: change its `delete(SrchDTO)` by hand.
- Checked: `TwoXDeleteBySearchTest` runs the 2.x generator for 4.1.2 (fails without the change) and for Spring Boot 3. The issue's
  model, generated with `./gradlew elcore`, compiles on Spring Boot 3.5.9 and 4.1.2; on 4.1.2 it did not before. On both, over H2,
  a delete by a name two of three rows have removes the two.
  `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `ServiceSrcPublisher`; test `TwoXDeleteBySearchTest`.
