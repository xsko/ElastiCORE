### Bug Fixes (Kotlin - what this release mended in Java alone)

#### A search by a list, or by a field of its rows, gives a row once
- Why: the generated mapper joined the list, so a row with two members that match came twice, was counted twice, and moved others off the page.
- Now it asks with `EXISTS`, by `Members` of the runtime, as the Java mapper does: `Members.equal(r, q, c, "lines.productName", fItem)`, `Members.and<Buyer, String>(sp, "visits.place") { c, member -> ... }`.

#### A page of a sort
- Every sort a search offers answers beside `@fetchjoin`, over JPA: it could be a 500. The page is read by `SearchPage` of the runtime.
- Rows that are equal in the sort come in the order of their keys, over JPA, MyBatis and MongoDB: no page repeats a row of another. They had no order before.
- **When upgrading**: rows that are equal in the sort can come in another order than before. A stub of your own on `repository.findAll(specification, pageable)` with a sorted `pageable` is asked with an unsorted one: the order is in
  the specification.

#### A value object of ddd and hexagonal keeps the key of a row a filter hides
- Why: an update that changed any part of the value stored `NULL` for the hidden row, and a row with a required one was a 404 or a 500.
- Now it has the key beside the reference (`keeper$cardId`), and the mapper hands it on, as in Java. The warning that told to move the reference is gone.

#### Names in an enumeration
- A field called `type` that the code is read from compiles: `for (each in values())`.
- A constant or a field the class has a member of already (`Companion`, `EntityConverter`, `CustomSerializer`, a constant called as a field) stops the build with the file and the line. Each did not compile.
- A constant called as a type the class uses (`String`, `List`, `Map`, the enumeration itself) compiles with Kotlin 2 and not with 1.9; one called `entries` the other way round. With Spring Boot 3, where a project can have either, the build says so and
  goes on.

#### A native query of a repository answers dates, times, bytes and the text of a `CLOB`
- As in Java (`dsl-words-in-a-result.md`): `return: List<LocalDate>`, `Page<blob>`, `Optional<text>` over JPA, and one `blob` over MyBatis. Each call failed.

#### An entity or an enumeration called as a type the Kotlin code uses is said
- Why: `Unit`, `Number`, `Page`, `When` and others did not compile, and the build said nothing: it asked Java alone.
- An entity called as a type the code uses (`Page`, `Unit`, `Collection`, `Boolean`) gives a DSL warning with the file and the line, as in Java; one whose repository would be called by a word
  of Kotlin (`When`, `Object`, `Val`) stops the build. A type every Kotlin file has is said of an entity without a repository too, and of an enumeration where that does not compile.
- **When upgrading**: `elcoreValidate -Pstrict` fails on the new warning. Give the entity another name and keep its table with `@table(<name>)`.

#### Two fields that write one column
- They stop the build over JPA, and are a DSL warning over MyBatis, as in Java. The application did not start, or no row could be written.

- Checked:
  - `elasticore-behavior` in Kotlin, over HTTP on H2, `layered` and `hexagonal`: `FetchedSortsTest`, `HiddenWholeValuesTest`, `HiddenRelationKeysTest`, `PackageNamesTest`, which left Kotlin out before. `NativeQueryTest`, `PageOrderTest` (new) and `SignInTest` in every combination.
  - Enumerations: each name of the generated class (about 80) in five roles, what is written for Spring Boot 3 compiled with Kotlin 1.9.25 and 2.2.21, for 4 with 2.2.21. What the build
    lets pass compiles, but for the names it warns of, each with the one compiler it says.
  - Names of entities and enumerations: about 200, each generated and compiled, over JPA, MyBatis and MongoDB, `layered` and `ddd`, with Kotlin 1.9.25 and 2.2.21 (for Spring Boot 3).
  - `MapperSpecTest`, `GeneratedNamesTest`, `SearchThroughAListTest`, `SearchInValueListTest`, `SortTermGenerationTest`, `HiddenReferenceTest`, `TwoFieldsOneColumnTest`, `FieldKindsTest`.
- Not run: PostgreSQL, Oracle and SQL Server.
- Files: `RepositoryBaseRules`, `MyBatisQueries`, `MapperSpecRules`, `MapperBaseRules`, `HiddenReference`, `KotlinEnumRules`, `LanguageWords`, `TwoFieldsOneColumn`, `HiddenPackages`, `MyBatisMapperRules`, `MongoKotlinRepository`, `kt/service.tmpl`, `kt/repository.tmpl`,
  `kt/mybatis_repository.tmpl`; the annotation, DSL and env guides (en, ko).
