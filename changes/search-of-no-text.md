### Bug Fixes (search - a bare `@search`, and what the loader marks)

#### A bare `@search` on a number, a date or an enumeration compiles over JPA
- What happened: `count: int @search` handed the value to the mapper's `setSpec(sp, "count", searchDTO.getCount())`, which takes a `String`: `incompatible types: Integer cannot be converted to String`. Every type but a
  text, Java and Kotlin. MyBatis and MongoDB compared it for equality.
- Now the JPA mapper does too, and a list of values (`List<Kind> @search`) is the column's `in (...)`. A text keeps its pattern (`%` at an end of the value), as does an enumeration the search DTO
  declares as a `String` (`@dtype(String)`).

#### MyBatis and MongoDB: a declared search DTO of an `@dto` entity with a relation builds
- What happened: `Order: meta: entity @dto @expose(20)` with `person: Person` and a search DTO of your own (`@searchable(entity=Order)`) stopped the build: `mode: mybatis searches the row and the rows it
  joins; person is further than that`, for a value object too. Nobody searched by either: the loader marks each field of an `@dto` entity as searched. A list got a warning the same way.
- Now such a field is left out of that search DTO, as without `@dto`, and nothing is said. JPA, which compares a row with a row, keeps it.
- With `@s(eq)` on the relation the build still stops where a declared search DTO carries it, and says what to write: `such as its key: declare personPersonId in the search DTO with
  @search(eq) @ref(person.personId)`. Without a declared search DTO the generated one has that key already.
- When upgrading: nothing. None of these projects compiled or built.
- Checked: `FieldKindsTest.aBareSearchOfNoText`, `aRelationNobodySearches`; `elasticore-behavior` `KindsTest.aFieldOfEveryType` finds a row by an `int`, a `biginteger`, a `decimal`, a `boolean`, a `date`
  and an enumeration in every combination.
- Files: `MapperSpecRules.java`, `SearchDtoBaseRules.java`, `MyBatisSearchRules.java`, `MyBatisMapperRules.java`, `MongoRepositoryRules.java`, `SpecFactory.java`; annotation guide 3.3 (en and ko).
