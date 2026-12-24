### Bug Fixes (3.0 code - an update by a search over JPA)

#### An update by a search that asks for nothing is refused over JPA too
- What happened: `updateBySpecification(dto, searchDTO)` of a CoreService promises "at least one condition so a whole table can never be
  updated by accident". Over JPA it did not keep it: the mapper's `toSpec(searchDTO)` starts from a condition that is always true, so a search
  DTO with no value in it had one, and the DTO was written over every row. In the 3.0 code since its first release, Java and Kotlin, every
  architecture. MyBatis and MongoDB refused such a search. No generated endpoint calls the method: only code of the application does.
- Now the request's conditions are counted from none, so that search is refused before a row is read:
  `IllegalArgumentException: Update condition is missing. Full table update is not allowed.` For an entity with `@deleted`, that a row is not
  deleted - which every search asks - does not count as one either.
- To update every row on purpose, give the condition yourself: `updateBySpecification(dto, (r, q, cb) -> cb.conjunction())`, in Kotlin
  `updateBySpecification(dto, Specification { _, _, cb -> cb.conjunction() })`.
- **On regeneration** that method of each CoreService over JPA changes. A search that asks for something updates the rows it did. The code 2.x
  generates (`output = 'v2'`) does not change: its method still takes such a search for every row.
- Checked: `elasticore-behavior` `OverriddenServiceTest`, with and without a condition of the application's own and with `@deleted`: refused
  and no row changed, on H2 in JPA and MyBatis, Java and Kotlin, layered and hexagonal, and in CI on MongoDB; over JPA it fails without the
  change.
  `elasticore-template-ddd` `CatalogApiTest`: refused, and every row updated with `cb.conjunction()`. `ServiceHooksTest`: the generated
  method, Java and Kotlin, layered, ddd and hexagonal.
- Files: `v3/service.tmpl`, `kt/service.tmpl`, `JpaServiceFileRules`; migration guide (en and ko).
