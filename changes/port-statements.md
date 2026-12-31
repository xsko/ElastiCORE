### Bug Fixes (SQL of a database port)

#### A port's method runs as its SQL says, whatever its name
- Why: an `int` method was a write if its name contained `insert`, `update` or `delete`, and a query otherwise (issue 618). `addItem` with an
  `INSERT` was run as a query: over MyBatis the row was written and the method answered `null`, and `findUpdatedCount` with a
  `SELECT COUNT(*)` became an `<update>`. The build said nothing.
- Now the statement decides: `INSERT`, `UPDATE`, `DELETE`, `MERGE` and `REPLACE`, after a `WITH` too, are writes, and a `SELECT` is a query. The
  name decides, as before, only where the statement does not say: a `RETURNING` or `OUTPUT`, a `CALL`, a `${name}` in the first place.
- `return: long`, and `return: void` over JPA, work for a write as `int` does. They were run as queries.
- Over MyBatis in Java a method without a `return` whose SQL answers a number did not compile: the port said `int` and its adapter
  `Integer`. The adapter now says what the port does.
- For existing projects: a method whose name and SQL agree runs as before. One whose name said something else is now run as its SQL is. An
  executor of your own (`DbmsSqlExecutor`) goes by the name, unless it answers the new `statement(...)`.

#### The build warns of SQL that asks for what its method does not have
- Why: a `:name` that is no field of the input DTO, and a JDBC `?`, were written into the mapper without a word, and failed at each call
  (issue 619). Over JPA `NULL` was bound, and the query found nothing.
- Now a `:name`, `${name}` or `/* if:name */` that the method does not have, a `?`, and DML whose return type is no count are DSL warnings with the
  port and the method. `elcoreValidate -Pstrict` counts them.

#### A DTO beside a Pageable is bound over JPA too
- Why: `findPage(SearchDTO input, Pageable pageable)` bound none of the DTO's fields over JPA and JDBC, where MyBatis bound them all.

- Checked: `PortStatementsTest` (Java and Kotlin; layered, ddd and hexagonal; JPA and MyBatis), `DbmsStatementTest` of the runtime, and
  `PortEnumTest` of `elasticore-behavior`, which runs the port in every SQL combination.
- Files: `PortStatements`, `MyBatisPortRules`, `SpecFactory`, `DbmsServiceProxyFactory`, `DbmsSqlExecutor`, `SqlPortGateway`, the port guide.
