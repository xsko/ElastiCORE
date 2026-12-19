### Bug Fixes (search - `@searchFlag`)

#### A `@searchFlag` the MyBatis or MongoDB query cannot ask is left out of the search DTO too
- Why: under `mode: mybatis` and `mode: mongo` a flag the query cannot ask (an embedded value as a whole under
  MyBatis, a path not stored in the document under MongoDB) was warned about and left out of the query only. The
  search DTO and the TypeScript client still declared it, so a request that sent it beside another condition was
  searched - or updated or deleted by condition - by that other condition alone.
- After: the flag is left out everywhere - the Java and Kotlin search DTO, the TypeScript client, the query and its
  condition check; the warning is said once, as before. The runner hands the search DTO's spec the entity it
  searches, related as the query reads it (`EntitySpec.searchedEntity`), and `SearchFlags` asks the mapper
  (`MyBatisMapperRules.asksFlag`) or the repository (`MongoRepositoryRules.asksFlag`) before it declares a flag. JPA
  asks every flag and is not touched; a flag the query can ask is generated as before.
- Checked: `SearchFlagGenerationTest.aFlagTheQueryCannotAskIsLeftOutOfTheSearchDtoToo` (an embedded value under
  MyBatis, a collection of another collection's documents under MongoDB Java and Kotlin: kept by JPA, left out of
  the search DTO, the TypeScript client and the query; an enumeration's flag kept) fails without the fix.
  `elasticore-template-mybatis` 20 tests pass; `elasticore-template-mongo`/`-kt-mongo` compiled (tests need Docker,
  CI); the three templates generate the same sources with and without the fix. `elcoreRulesCheck -Pstrict` 158
  MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `EntitySpec`, `SearchFlags`, `MyBatisMapperRules`, `MongoRepositoryRules`, `RulesGenRunner`; test
  `SearchFlagGenerationTest`; annotation guide 3.4.2, en and ko.
