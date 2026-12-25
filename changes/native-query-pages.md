### Bug Fixes (3.0 code over JPA - paged queries of `repository:`)

#### A native query of `repository:` is paged as the DSL guide says
- Why: `pageable: true` adds the `Pageable` as the last parameter, but with `nativeQuery: true` it was left out. One that returned a `Page` kept
  the application from starting (`Paging query needs to have a Pageable parameter`); one that returned a `List` answered every row. A
  `return: Page<...>` without `pageable: true` did not start either, in JPQL too, and a `Slice` did not compile.
- Now the method takes the `Pageable` in each of these, Java and Kotlin, and so do the port and the adapter in ddd and hexagonal:

  ```java
  @Query(nativeQuery=true, value=" SELECT * FROM stock WHERE on_hand < :n", countQuery=" SELECT COUNT(*) FROM stock WHERE on_hand < :n")
  Page<Stock> lowStock(@Param("n") Integer n, Pageable pageable);
  ```

- The `countQuery` is written by the build. Without a JSqlParser, Spring Data derives none for a query with `WITH`, `UNION`, `SELECT DISTINCT s.*`, a
  subquery in its `FROM` or an `ORDER BY` inside a subquery. It counts from the query's own `FROM` on; where `DISTINCT`, `GROUP BY`, `UNION` or
  `LIMIT` decides how many rows there are, around the whole query; and behind a leading `WITH`, since SQL Server takes none in a subquery.
- A query that locks its rows (`FOR UPDATE`, `FOR SHARE`, `SKIP LOCKED`) is counted without the lock, which a database may refuse beside a `COUNT` (H2 does):
  the total includes the rows another transaction holds. This and `QUALIFY` are counted the same whether the SQL parser reads the query or gives up on it. A
  `Sort` is written behind the `FOR UPDATE`, a syntax error on H2: the guide says to put the `ORDER BY` in the SQL.
- A sort of a native query is Spring Data's: it takes the word behind the first table for its alias, so `FROM a JOIN b` and `FROM a UNION ...` fail when
  they are sorted (`InvalidDataAccessResourceUsageException`, `order by UNION.on_hand`). The DSL guide names the error and how to write them
  (`FROM a x JOIN b`, a `UNION` in a subquery); `JpaSort.unsafe` does not help.
- A paged native query with a `LIMIT`, `OFFSET`, `FETCH` or `TOP` of its own gets a DSL warning: the page writes another beside it, which the database
  refuses. These compiled before and failed at the first call, and get one too:

  | Refused by | What | Write |
  |---|---|---|
  | Hibernate, on every database | two columns of one name in a native query that answers entities, paged or not (`NonUniqueDiscoveredSqlAliasException`) | `c.name AS category_name` |
  | Oracle | any page of a query with `ORDER BY` and `FOR UPDATE`; without the `ORDER BY`, a `Page` or `Slice` behind its first page (ORA-02014) | a page of keys, then a query that locks those |
  | SQL Server | a page of a query with `DISTINCT`, `UNION`, `INTERSECT` or `EXCEPT` without an `ORDER BY`, unless the call sorts (errors 145 and 104) | an `ORDER BY` of a column it answers |
  | SQL Server | a calculated column without a name in a counted query with `DISTINCT`, `GROUP BY` or `UNION` | `COUNT(*) AS n` |

  Oracle's line and the first of SQL Server's come from how Hibernate writes a page: on Oracle around a query that locks (`ROWNUM`), on SQL Server with
  an `ORDER BY` of its own. What a database refuses is said only where the project names it (`ddl.databases`). The columns of `p.*` are known for the
  entity's own table; of `p.*, c.*` the build cannot tell.
- The count has the alias every database takes (`(...) X`, no `AS`), no `ORDER BY` of the query's own, which SQL Server refuses there, and no lock hint of
  SQL Server's (`WITH (UPDLOCK, READPAST)`). An `OPTION (...)` stays at the end of the statement.
- MyBatis: `return: Slice<...>` stops the build with its reason, as a native `Page` does. `pageable: true` on a native query was ignored without
  a word and gets a DSL warning.
- **When upgrading**: a native query with `pageable: true` that returned a `List` (or a DTO projection) compiled before. Its method has a `Pageable` now:
  pass one, `Pageable.unpaged()` for every row, or drop `pageable: true` (migration guide, "Smaller changes"). `elcoreValidate -Pstrict` fails on the
  new warnings; each names a query that fails when it is called, or a `pageable: true` that MyBatis does not read. The 2.x generator's output and
  the 2.x-compatible one do not change.
- Checked: on Spring Boot 3.5.16 and 4.0.10 over H2, generated repositories answer a first and a sorted second page, with the right count, of a plain
  query and of one with a join, a left join, two tables in `FROM`, `WITH`, `UNION`, `DISTINCT`, `GROUP BY`, a window function, a subquery in `FROM` and
  an `ORDER BY` inside a subquery; and a first page of one with `FOR UPDATE`, `FOR UPDATE SKIP LOCKED` or `QUALIFY`. Where Spring Data's own
  count works, it is the same number. `PagedNativeQueryTest` (each architecture, Java and Kotlin, MyBatis), `NativeCountTest`; `NativePageTest` runs a page, one with `WITH`, one with `UNION`, one that locks, and a `Slice` in `elasticore-behavior`.
  `PagedNativeQueryCheck` of the pet store runs two paged queries, and asks each database for what the build warns of, on H2, and in the database job of
  the CI on Oracle 23.26, PostgreSQL 16 and SQL Server 2022. No Oracle 19 was asked; Hibernate writes the same page for it.
  `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `NativeCount` (new), `RepositoryBaseRules`, `DddRepositoryPortRules`, `MyBatisQueries`, `MyBatisPortRules`; the DSL and migration guides.
  `elasticore-template-ddd`'s `graphql/shop.graphqls` is written again as well: the effect of #582 on `ProductSrchDTO`, whose dates no answer shows.
