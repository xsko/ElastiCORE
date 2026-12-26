### Bug Fixes (search - lists, `@fetchjoin` and the pages of a sort)

#### A search by a list gives a row once, and counts it once
- Why: `tags: List<Topic> @search(in)` (or `eq`) joined the list. A row with two tags that match was counted twice, so
  `totalElements` was too high and a page held the wrong rows: two rows, `pageSize` 1, gave the first row again on the
  second page and a total of 4.
- Now: the generated mapper asks with `EXISTS`, through the runtime's new `Members`. A delete by specification, which has
  no query to ask within, joins as before.
- When upgrading: a search by such a list answers with the right total, and pages without a row twice. No stored row and no
  statement of the DDL changes. Take the runtime library of the same version as the plugin, as always.
- MyBatis writes no condition on a list of values, and says so. Kotlin and the 2.x-compatible output join as before.
- Checked: on H2, in Java, 3.1.0-rc5 against this change, with rows that match twice, with and without a sort, a second page
  and `@fetchjoin`: `layered` on Boot 3, `ddd` and `hexagonal` on Boot 4. `MembersTest` on Boot 3 and Boot 4.
- Not run: PostgreSQL, Oracle and SQL Server.
- Files: `MapperSpecRules`, `Members`; tests `MembersTest`, `MapperSpecTest`, `SearchInValueListTest`; the annotation guide
  (en, ko).

#### Every sort a search offers answers beside `@fetchjoin`
- Why: a search that fetches one reference and sorts by a shown field of another (`"sortCode":"held.name+"`, which the 400
  message itself offers) was a 500. `withJoinFetches()` selects distinct rows, and a database orders those by what is
  selected alone. The key of a reference, a reference in a value object and a default `@sort` had the same error, which of
  them depending on the version of Spring Boot.
- Now: the page search orders its rows itself (`SearchPage`, in the runtime). It fetches each reference the sort goes
  through and orders by the row that was fetched, the same on Boot 3 and Boot 4.
- `withJoinFetches()` is as it was, with its `distinct`: a Specification of your own that joins a list still gives a row
  once. The total of its pages is the one it had: the count query has no `distinct`, so such a Specification counts a row
  for each member unless it asks with `EXISTS`.

#### A page does not repeat a row of another where the sort has equal values
- Why: rows that are equal in the sort had no order among them. A search by `title+` with `pageSize` 2 could give one row on
  two pages and leave another out.
- Now: the key comes last in the order of a page, ascending, unless the sort names it: JPA, MyBatis and MongoDB in Java. A
  key of two fields gives both. A search that asks for no sort is as it was.
- When upgrading:
  - Rows that are equal in the sort can come in another order than before; the order of the values is the same.
  - The generated code calls the runtime library of the same version, as always.
  - A Mockito stub of your own on `repository.findAll(specification, pageable)` with a sorted `pageable` is asked with an
    unsorted one: the order is in the specification.
- **Open:** Kotlin is unchanged. A sort beside `@fetchjoin` can still be a 500 there, a search by a list still counts a row
  twice, and equal rows have no order.
- Not mended here, and as before: in `ddd` and `hexagonal` a response carries a value object as it is, with the entity it
  refers to. It is a 500 on Boot 3 where Hibernate gives that entity as a proxy, and on Boot 4 where that entity has a
  reference that is not loaded. As equal rows can be on another page now, another page can be the one that fails.
- Checked, on H2, in Java, the same requests to 3.1.0-rc5 and to this change, each answer compared with the order worked out
  from the rows:
  - Every sort a search offers, read from the generated search DTO, both ways and as the second of two, whole and in three
    pages, with rows equal in it; beside no fetch, a fetched reference, a fetched list and both, and with a default `@sort`.
    References that are optional, required and lazy, their keys, and one in a value object. JPA: `layered`, `ddd` and
    `hexagonal`, each on Boot 3 and Boot 4. MyBatis: `layered` and `hexagonal`.
  - What both answered has the same values in the same order and the same totals. A page that 3.1.0-rc5 answered fails now
    only in the case of the value object above (Boot 3); its order was judged with Jackson set to write the proxy.
  - `SearchPageTest` on Boot 3 and Boot 4: every path of an entity model, two references deep, beside nine fetches; keys of
    two fields; a Specification that joins a list. `FetchedSortsTest` in the running application, `layered` and `hexagonal`.
- Not run: PostgreSQL, Oracle and SQL Server; the order of a MongoDB page against a server.
- Files: `SearchPage`, `service.tmpl`, `mybatis_repository.tmpl`, `MyBatisMapperRules`, `MongoRepositoryRules`; tests
  `SearchPageTest`, `SortTermGenerationTest`, `FetchedSortsTest` with `blueprint-fetched-sorts` and
  `overrides/ReelService.java.txt`; the annotation guide (en, ko). `jpa-java-layered-boot4`, the first combination of
  `elasticore-behavior` on Spring Boot 4: it compiles the whole model and runs `FetchedSortsTest`.
