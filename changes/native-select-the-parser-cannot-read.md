### Bug Fixes (repository queries - a SELECT the parser cannot read)

#### `SELECT ... FOR UPDATE SKIP LOCKED` is a query
- What happened: whether a query reads or writes was what the SQL parser said, and a clause of one database that it does not know (`FOR UPDATE SKIP LOCKED`) made it a write. Over JPA the method got
  `@Modifying` and `@Transactional`, and without `return:` the type `int`, so the call failed (`Method is not allowed for a query`). Over MyBatis the build stopped: `changes rows; it answers how many (int, long) or nothing`.
- Now, where the parser gives up, the statement's first word says it: `SELECT`, or a `WITH` that leads to a `SELECT`. The method answers what `return:` says, and without it the entity's rows, as any native query does.
- When upgrading: such a method loses `@Modifying` and `@Transactional`. A lock is held to the end of the transaction, so call it in one (a service method has it). The code 2.x generates does not change.
- Checked: `FieldKindsTest.aSelectTheParserCannotRead`; `elasticore-behavior` `NativeQueryTest` on H2 over JPA and MyBatis, Java and Kotlin.
- Files: `RepositoryBaseRules.java`, `RepositoryCleanFileRules.java`, `DddRepositoryPortRules.java`, `MyBatisQueries.java`, `QuerySpec.java`, `SqlQueryInfo.java`.
