### Bug Fixes (3.0 code - what 2.x writes, issue 475)

#### An exposed child without a key of its own is served by the key it inherits
- Why (issue 475, point 4): `Supplier` with `@extend(Company) @expose` and no key of its own - or a `@rollup` child
  of its target - has its repository, service and controller in 2.x, by the key it inherits, and since #492 in the
  2.x-compatible output. The 3.0 code asked for a key of the entity's own: it wrote the entity and the DTOs, none of
  the three, and said nothing. A project that moved to `output = 'v3'` lost those endpoints.
- After, over JPA, in Java, Kotlin and the TypeScript client: the child has `JpaRepository<Supplier, String>`, its
  getter in the repository helper, its service and its controller (`/supplier/{companyId}`), and what else is written
  for a served entity - the use case, the ports, GraphQL, the contract tests, `/schema/info`. A child of a composite
  key names its parent's `PairIdentity`, the class that is written. `@service` and `@repository` alone work the same.
- **A new API on regeneration:** an `@expose` child that had no endpoint in the 3.0 code has one now. Take `@expose`
  off a child that is not to be served.
- MyBatis and MongoDB read and write a row by a key of the entity's own, and still serve no such child. A DSL warning
  now names it: `[Memo] @expose gives it no repository, service or controller over mode: mongo: its key memoId is
  Keyed's - declare the key in Memo itself, or keep this domain on JPA.` With `@repository` alone the same line names
  it over MongoDB, and over MyBatis the warning that `@repository` is not written there yet does (a child with
  `@repository` alone has no repository over MyBatis, and `@service` does not give it one). MyBatis goes on refusing a
  child whose parent has a table of its own. A subclass of an `@abstract(entity)` is served through its root, as
  before.
- What stays: an entity with a key of its own generates what it did, in every mode.
- Not covered: under `ddd` and `hexagonal` a child of a root that has a class of its own (`CompanyBase`) did not
  compile before and does not now - the mapper calls the root's protected setters. A child of an `@abstract` parent
  or of a composite-key entity does.
- Checked: `InheritedKeyServiceTest` (thirteen tests, all fail without the fix). Three of them compare the child with a
  twin that has the key of its own, in Java and Kotlin, `layered`, `ddd` and `hexagonal`: its CoreService, service,
  controller, use case, ports and adapter, and its contract tests, are the twin's but for the name - with `@access`,
  `@owner` and a state command; with a password, a field of the administrator's and the owner held by the parent; and
  with a sign-in whose key is the parent's. A service test, the contract tests of a row that needs the child and those
  of a search that answers without the key are checked for the key the child inherits. Five models - an `@extend`
  child over JOINED tables, a `@rollup` child, a child of a composite key, of an `@abstract` parent with `@deleted`,
  and one with `@access` and `states:` - were generated before and after, in Java and Kotlin, `layered`, `ddd` and
  `hexagonal`, over JPA, MyBatis and MongoDB, and as the client: no file of another entity changes, only the domain's
  own that list what is served (the repository helper; the contract tests' support class, the schema and message files
  where asked for). The pet store sample with such a child and its twin added (hexagonal, Spring Boot 4, H2) passes
  its 247 tests, the 19 contract tests of each included (the export too).
- Files: `EntitySpec` (`servedKey`), `RulesGenRunner`, the service, repository, controller, port, GraphQL, client,
  contract-test and schema rules; annotation and rule guides; tests `InheritedKeyServiceTest`, `InheritedKeyTest`,
  `RepositoryHelperTest`.
