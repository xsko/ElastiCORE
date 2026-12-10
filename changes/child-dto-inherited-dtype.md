### Bug Fixes (v3 DTO - fields with `@dtype`, and what an `@extend` or `@rollup` child inherits)

#### A DTO imports the `@dtype` a field is declared with, and a child's search DTO holds its inherited fields with the model's types, as 2.x
- Why (issue 483): a parent's `role: Role @dtype(RoleDTO)` (an entity of another domain) and
  `homeAddr: Address @Embedded @dtype(AddressDTO)` reach the DTOs of an `@extend` child as the parent's entity fields
  (`AbstractDataModel`). They never pass the step that turns the parent's own relation into `RoleDTO` and the flattened
  key `roleRoleId` (`SpecFactory.resolveDeferredFields`). The 3.0 DTO and search DTO declared them with their `@dtype`
  and imported the model type (`RuleText.registerFieldTypeImport` reads `f.typeName()`): `CustomerDTO` and
  `CustomerSrchDTO` imported `...account.domain.model.Role` and declared `RoleDTO`, and `compileJava` and
  `compileKotlin` failed (`cannot find symbol: class RoleDTO`, `Unresolved reference: RoleDTO`, then the Kotlin
  mapper's `setVal` and `hasValue` on the unresolved type). `AddressDTO`, of the same package, compiled beside an unused
  `Address` import. With the import right the search DTO still did not fit its mapper: `toSpec` reads every search
  property with the model's type (`Role role = searchDTO.getRole();`), and the property was `RoleDTO`. The inheritance
  strategy plays no part - the fields come through `@extend` - so any child of a parent with `@dtype` fields met it, in
  Java and Kotlin, with no warning. A `@rollup(entity=Payment)` entity without `@extend` or a key of its own, which
  extends Payment (issue 478), gets Payment's fields the same way. The same import fault failed a field of an entity's
  own that `@dtype` declares from another domain - an embedded value (`contact: Contact @Embedded @dtype(ContactDTO)`,
  `Contact` of another domain) is no relation, so that step leaves it to `@dtype` too, and `ShipperDTO` imported
  `Contact` and declared `ContactDTO`.
- Now, following 2.x (the owner's decision on the issue):
  - The DTO and search DTO file rules, Java and Kotlin, import the type a field is declared with: a field declared with
    its `@dtype` imports that type - `RoleDTO`, or the `RoleDTO` of `List<RoleDTO>`, from the domain that declares it,
    or from the domain's enums for an enum the model knows - and not the model type
    (`RuleText.registerDtoFieldTypeImport`). The child's DTO keeps `private RoleDTO role; private AddressDTO homeAddr;`,
    now with `import ...account.application.dto.RoleDTO;`.
  - The child's search DTO holds the fields it inherits with the model's types, `private Role role;
    private Address homeAddr;` with their imports, as 2.x writes them and as the mapper reads them (`srchdto-type`,
    `SearchDtoBaseRules.inheritedKeepsTheModelType`), in Java and Kotlin: the fields of an `@extend` parent, and those
    of the target of a `@rollup(entity=X)` without `@extend` or a key of its own - the DTO's spec now knows that parent
    as the entity's does (`SpecFactory.fromDto`, `rollupParentOf`, not over MongoDB).
  - GraphQL: the child's search DTO holds `Role` and `Address`, its DTO `RoleDTO` and `AddressDTO`, and the input
    types of both would be named `RoleInput` and `AddressInput`: the schema step (`elcoreGraphQl`) refused the build.
    `GraphQlSchemaWriter` now writes a query's search argument after every other input, and leaves out of the search
    input a property whose input type would clash with another class's, which is what refused the schema before; the
    build says so (`[elcoreGraphQl] ClientSrchDTO.role is not in the GraphQL search input: its input type would clash
    with RoleInput of ...RoleDTO - the REST search takes it`). The REST search still takes the property. The env guide
    (en, ko) says so.
- Unchanged: the parent's own search DTO (`roleRoleId`) and the search DTO of every entity without a parent; a field of
  the entity's own keeps its `@dtype` there, except in the Java and Kotlin code over JPA, where a property `toSpec` compares is
  declared with the model's type (`search-dto-model-type.md`), and one a search DTO declares itself keeps its `@dtype`.
  The TypeScript client: its search DTO
  sends an inherited relation by its key (`role?: { roleId: string }`) as before, and keeps `homeAddr?: AddressDTO` -
  a layered project's client has no interface for the embedded value itself. The entity, MyBatis and MongoDB files,
  which declare the model type (`registerFieldTypeImport`, as before). A field a rule takes out of a file imports what it
  did. The 2.x generator, and the 2.x-compatible output: this change does not change it. One line more in the 3.0 code:
  a DTO that declares one of its own fields with its `@dtype` no longer imports the model type beside it - the parent's
  `PartyDTO` loses its unused `import ...shop.domain.model.Address;`. A GraphQL schema the step wrote before is written
  as before: only a property whose input type would clash - a schema the step refused - is left out, so a declared
  `@searchable` DTO's relation under `@search` whose input type no other class takes stays in its search input.
- Known limit: a MongoDB embedded value. An `@extend` child's inherited embedded value with `@dtype` was generated and
  compiled over JPA only; over MongoDB its search property is the plain value class, and neither its mapper nor its
  GraphQL schema was generated here (the schema writer reads names, not the persistence technology).
- Checked: `DtoParentImportTest` - the issue's two domains generated on the 3.0 layered code in Java and Kotlin: the
  child's DTO imports `RoleDTO` and neither entity, its search DTO declares and imports `Role` and `Address`, the mapper
  reads `Role role = searchDTO.getRole();`, the parent's search DTO keeps `roleRoleId`; a `@rollup(entity=Payment)`
  entity's search DTO holds `Member payer` and its DTO imports `MemberDTO`. The test now leaves the generator's static
  model context as it found it. `SearchDtoTest` (an inherited field and a rollup target's field keep the model's type; a
  field the search DTO declares and the TypeScript client keep `@dtype`), `MapperSpecTest`
  (the search DTO declares the type `toSpec` reads), `KotlinDtoFileTest` (a field declared with its `@dtype` does not
  import the model type; a `@dtype` naming an enum of the domain imports it), `GraphQlSearchInputTest` (the inherited
  model's clashing properties - an entity, an embedded value, a list of entities - are left out and said, the DTO's
  inputs are the DTOs', the schema builds; a declared search DTO's relation that clashes with nothing keeps its input
  blocks, which the code before the change writes the same), `GraphQlSchemaWriterTest`. The new tests failed before
  the change, but the ones that keep what was there (`@dtype`, a relation's search input). Generated and compiled in a scratch
  project: the issue's model and a `@rollup` child in Java and Kotlin, and a field of an entity's own embedding a value
  of another domain with `@dtype` - `compileJava` and `compileKotlin` failed before and pass after; an `@extend` child
  with a key of its own under an `@abstract` parent with a `@dtype` relation and value, with GraphQL on - compiles, and
  `elcoreGraphQl` writes and builds the schema; the TypeScript client of the issue's model type-checks
  (`tsc --strict`); the 2.x generator's output of the model compiles, and the 2.x-compatible output is the same before
  and after. The DTO, search DTO, mapper and generation tests around them, `GuideTranslationTest`, `SourceAsciiTest`,
  `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `RuleText`, `SearchDtoBaseRules`, `SpecFactory`, `DtoCleanFileRules`, `SearchDtoCleanFileRules`,
  `KotlinDtoFileRules`, `KotlinSearchDtoFileRules`, `GraphQlSchemaWriter`, `elasticore-env-guide.md` (en, ko),
  `DtoParentImportTest`, `SearchDtoTest`, `MapperSpecTest`, `KotlinDtoFileTest`, `GraphQlSearchInputTest`.
