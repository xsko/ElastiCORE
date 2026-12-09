### Bug Fixes (mapper - a `@ref` path that starts with no relation)

#### A `@ref` whose path starts at no field of the entity: copied as the entity's own column, or left out, and said
- Why (issue 479): `modelId: string(36)! @ref(Model.id)` on an entity field - an entity's name where a relation's
  belongs (`model.id`) - is copied into the entity's `@expose` DTO with its `@ref`. The mapper read every dotted `@ref`
  as a path through a relation and did not check that the first part is a field of the entity, so it wrote
  `from.getModel()` and `to.getModel()`, which `Car` does not have: `compileJava` failed in every 3.0 output and in the
  2.x-compatible one, with no warning. 2.x looks the first part up among the entity's fields, exactly as written, finds
  nothing and leaves the field out of the mapper both ways (`MapperSrcPublisher.makeModelRefMappingCode`) - so the
  model compiled there for years, while the API did not read or write `modelId`.
- Now, in the 2.x-compatible output: the first part is looked up among the entity's fields as written, as 2.x does,
  and a field whose path starts at none is left out of the mapper both ways - what 2.x writes. Nothing is said.
- Now, in the 3.0 code (Java and Kotlin, JPA, MyBatis and MongoDB), said once per DTO field:
  - A first part that names a field of the entity once its first letter is lower-cased, `@ref(Customer.name)` with a
    relation `customer`, is read through that field - the Java getter (`from.getCustomer()`) always read it so, and the
    Kotlin mapper now compiles: `[shop] OrderDTO.customerName @ref(Customer.name): Customer names no field of Order
    and is read as its field customer; a @ref path starts with a relation field, as in customer.name`.
  - A path that starts at no field, on a field the entity holds under its own name - the issue's case - is copied as
    that column both ways, its `@ref` ignored; the search reads the column and a sort may name it. Left out, every
    create through the API failed on the `NOT NULL` column: `[shop] CarDTO.modelId @ref(Model.id): Model is no
    relation of Car - the @ref is ignored and modelId is copied as its own column; a @ref path starts with a relation
    field, as in model.id`.
  - Neither: the field is left out of the mapper both ways, as 2.x leaves it out, and the path out of what a search may
    sort by: `... Model is no relation of Car, so the path reads nothing; ...`. A JPA search condition on it keeps 2.x's
    `r.get("Model")`, which fails when a request uses it - left out, it would match more rows than asked and widen an
    update by condition; over MyBatis the path reaches no column and stops the build, as before.
  - The search DTO is said the same way, for JPA's `toSpec` and for the MyBatis and MongoDB search conditions, which
    read the path as the mapper does. So do the rules that make a `@ref` into a guarded or another aggregate's row
    read-only (`access-mapper-ref`, `ddd-mapper-ref`).
- The DSL guide's `@ref(path)` row says the path starts with a relation field, and that a column holding another
  entity's key without a relation is `@fk(Model.id)`.
- Unchanged: a `@ref` through a relation written as its field is named (`model.id`, `customer.name`), one with no dot,
  and the `@ref` of a key field (`@id`), which names the entity its key refers to. The 2.x generator says nothing new -
  a DSL warning would stop a 2.x build that compiles today.
- Checked: `RefForceUpdateTest` - 3.0 Java and Kotlin: `modelId` copied both ways and searched by its column, sorted by
  `modelId` and not `RfModel.id`, `@ref(Dealer.name)` read through `dealer`, each said once (the search DTO too); MyBatis
  builds and searches by the column; `output = 'v2'`'s mapping methods of the entity and of a declared DTO are the 2.x
  generator's, line for line, and nothing is said. `MapperRefMappingTest` - left out in the compatible output, the own
  column and the capital letter in the 3.0 code, a key field's `@ref` and one with no dot not asked about. The mapper
  checks failed before the change. `GuideTranslationTest`, `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `MapperBaseRules`, `MapperSpecRules`, `MyBatisSearchRules`, `SortablePaths`, `ServiceAccessRules`,
  `DddMapperRules`, `EntitySpec` (`knowsEntityFields`), `elasticore-dsl-guide.md` (en, ko), `RefForceUpdateTest`,
  `MapperRefMappingTest`.
