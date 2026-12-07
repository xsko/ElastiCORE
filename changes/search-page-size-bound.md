### Bug Fixes (v3 search - page size)

#### A search answers a page of at most 1000 rows, or `@expose(maxPageSize=N)`
- Why: `PageableObject.getPageable()` refused a `pageSize` below 1 and nothing above. The search DTO builds the
  `PageRequest` itself, so Spring Data's `spring.data.web.pageable.max-page-size` does not apply:
  `POST /api/<domain>/<entity>/search {"pageSize":100000000}` answered 200 with every row - one request read a whole
  table, and a public search needs no account.
- After: `getPageable()` answers a `pageSize` above the search's maximum with a 400, as it answers one below 1:
  `pageSize must be at most 1000, not 100000000`. The maximum is 1000, or the entity's `@expose(maxPageSize=N)` (an
  option of the existing annotation), and never less than the search's own default page size (`@expose(2000)` answers
  up to 2000). The generated `PageableObject` (Java and Kotlin) gains `maxPageSize()` (1000); a search DTO whose maximum
  is another number overrides it - nothing changes in the search DTOs of an entity that says nothing. Every 3.0
  combination goes through `getPageable()` - JPA, MyBatis and MongoDB, Java and Kotlin, layered, ddd and hexagonal - and so do
  the ports that page with a search DTO. `POST /export` under `maxPageSize` reads pages no larger than it. A
  `maxPageSize` that is not a whole number 1 or more is a DSL warning and the search keeps 1000.
- The runtime library's `io.elasticore.springboot3.dto.PageableObject` (the `interface.pageable` that the init wizard
  writes into env.yml) checks the same bounds, below 1 included, which it did not check at all. A 2.x-compatible search
  DTO on that interface has no `maxPageSize()` of its own, so its maximum is 1000.
- Not changed: the 2.x-compatible output (`output = 'v2'`, `jpa-springboot`) - its `PageableObject` template has the
  same gap and stays as 2.x wrote it; a project that names its own pageable interface bounds its pages there.
- Checked: `PageSizeBoundTest` generates every combination this line has (JPA in Java and Kotlin x layered, ddd,
  hexagonal; MyBatis in Java x layered, ddd, hexagonal; MongoDB layered in Java and Kotlin) and checks the
  bound, the overrides (50, 2000, a maximum below the default page), the export page and the warning, and that the
  2.x output has none of it; `PageableObjectTest` (runtime); the pet store answers `pageSize` 100000000 with 400 and
  1000 with 200; template-ddd answers 1001 with 400; template-kt's `Country` (`@expose(pageSize=20, maxPageSize=50)`)
  answers 50 and refuses 51. `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 / 0 / 0.
- Files: `v3/java_PageableObject.tmpl`, `kt/java_PageableObject.tmpl`, `EntitySpec`, `SpecFactory`,
  `SearchDtoFileRules`, `SearchDtoCleanFileRules`, `KotlinSearchDtoFileRules`, `ControllerBaseRules`,
  `elasticore-springboot3` `PageableObject`, `elasticore-annotation-guide.md` (en, ko), template-kt `code.yml`, tests.
