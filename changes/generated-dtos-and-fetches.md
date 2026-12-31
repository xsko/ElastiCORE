### Bug Fixes (DTOs declared by hand, `@fetchjoin` across domains)

#### A DTO declared under the name of the one an entity makes is the DTO of that entity
- Why: `DeliveryDTO` declared with `meta: dto` beside `Delivery @embeddable @dto` replaced the made one and was then the DTO of nothing:
  the mapper had no `mapping` for it while others called it, and the project did not compile (issue 624). The same held for the DTO of an
  `@expose` entity (no key DTO either) and for a search DTO (no `toSpec`). With `@dto` alone it compiled and could not be mapped.
- Now it keeps the fields it declares and is mapped, searched by and guarded as one with `@template` or `@searchable` is. A DTO that says
  `@template`, `@searchable` or `@searchResult` itself is read as before.
- The 2.x-compatible output maps such a DTO as 2.x does. Its search DTO is unchanged.
- Checked: `DeclaredDtoTest` (layered, ddd, hexagonal; Java and Kotlin; JPA and MyBatis), the behaviour test of the same name in every
  application, and the 2.x generator's files of the same models.
- Files: `DataTransfer`, `AbstractDataModel`, `DataTransferModelLoader`, `RulesGenRunner`.

#### A Java DTO without a field of its own compiles
- Why: it had `@NoArgsConstructor` and `@AllArgsConstructor`, which are the same constructor then (issue 620).
- Files: `DtoCleanFileRules`.

#### `@fetchjoin` and `table.autoJoin` fetch an entity of another domain
- Why: the page search fetched only relations to entities of its own domain, and said nothing of the others, which were read a query per
  row (issue 623). 2.x fetched them, so the 2.x-compatible output does again as well.
- Checked: `FetchJoinTest`, and `FetchedSortsTest` of the behaviour applications.
- Files: `JpaServiceCompatFileRules`.
