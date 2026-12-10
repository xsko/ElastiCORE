### Bug Fixes (v3 Kotlin search DTO over JPA - one model, one search API)

#### A Kotlin search DTO declares what the Java search DTO declares for the same model
- Why: since `search-dto-model-type.md` the Java search DTO over JPA declares the model's type for a field of the
  entity's own with a `@dtype` that the mapper's `toSpec` compares (`private OrderStatus status;`), as 2.x does; the
  Kotlin one kept the `@dtype` (`var status: String?`), because its `toSpec` reads the value into an untyped local and
  compiled either way. One DSL gave two APIs: the owner's decision is that Kotlin does not differ from Java.
- After (Kotlin over JPA, layered, DDD and hexagonal): the search DTO declares exactly what the Java one declares - the
  same properties, present or absent, with the same types: `var status: OrderStatus? = null` for an enumeration with
  `@dtype(String)` searched by `eq`, `in`, the equality `@expose` derives, and one of another domain; the model's type
  for both ends of a range and for a base type with another `@dtype`. Unchanged, as in Java: a bare `@search`
  (`String`), `@search(isnull)` (`Boolean`), a list searched with `in` (`List<String>`), a field a search DTO written in
  the DSL declares itself, an embedded value of the entity's own (in no search DTO in either language). MyBatis,
  MongoDB, the TypeScript client and the 2.x-compatible output are unchanged; release/3.0 keeps its Kotlin output.
- What a client sends: REST, the enumeration's JSON form - its code for one with a code column, which is the stored
  value, as before (`"O"` found the row before and after); a value that is no constant of it (`"OPEN"` for a code
  enumeration) found no row and is now refused when the request is read. GraphQL (where it is on): the search input's
  property is the enumeration's GraphQL enum (`GraphQlSchemaWriter` writes its constant names) where it was a `String`.
  Kotlin code that sets the property sets the model's type. The migration guide's 3.0 -> 3.1 chapter (en, ko) says so;
  `search-dto-model-type.md` and `child-dto-inherited-dtype.md` no longer say Kotlin keeps the `@dtype`.
- Checked: `KotlinSearchDtoMatchesJavaTest` generates one model in Java and Kotlin, layered, DDD and hexagonal (two
  domains: enumerations with `@dtype(String)` by eq, in, a derived equality and another domain's, `date @dtype(String)`
  by between, `java.util.UUID @dtype(String)`, an embedded value with `@dtype`, `List<Enum> @dtype(List<String>)` by in,
  a bare `@search`, isnull, and a `dto @searchable(entity=...)` with its own fields) and compares each search DTO's
  property names and types - before: `status=String` where Java has `OrderStatus`, and so on. `SearchDtoTest.
  ownFieldWithADtoType_kotlinDeclaresWhatJavaDeclares`. A throwaway Kotlin JPA project (layered, DDD, hexagonal)
  compiles; a `@DataJpaTest` finds the row by `{"status":"O"}`, `{"anyOf":"O"}`, `{"kind":"S"}` (another domain),
  the derived equality, `{"bare":"O"}`, `{"closedEmpty":true}`, `{"tags":["O"]}` and `searchDTO.status =
  JaStatus.OPEN`, and refuses `{"status":"OPEN"}` (`Unknown JaStatus code: OPEN`).
- Files: `SearchDtoBaseRules.java`, `SearchDtoTest.java`, `KotlinSearchDtoMatchesJavaTest.java`,
  `elasticore-migration-guide.md` (en, ko), `changes/search-dto-model-type.md`, `changes/child-dto-inherited-dtype.md`.
