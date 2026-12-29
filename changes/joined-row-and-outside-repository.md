### Bug Fixes (v3 - a joined row, a row of another domain, an update by condition)

#### ddd, hexagonal: a new row sent for a relation joined on a field is not stored on its own
- Why: with `cardId: long` and `card: Card @OneToOne @cascade(ALL) @joinBy(cardId)` no request writes `cardId`, which the build says. The card a request
  sent was stored all the same, with nothing pointing at it, and each update stored one more. JPA, Java and Kotlin.
- Now the card is written where the guest points at one already (your own code set `cardId`), and a new one is not stored. The warning says so. Without
  `@joinBy` the row is written with its root, as before.
- When upgrading: rows of such a relation that nothing points at may be in the table. No migration removes them.
- Files: `DddMapperRules`, `MembersByKey`

#### A relation to an entity of another domain compiles where nothing writes that entity's repository
- Why: `place: Place @OneToOne @cascade(ALL)` to a `Place` of another domain without `@service`, `@expose` or `@repository` put a `PlaceRepository` into
  the domain's `RepositoryHelper`, and there was none: the project did not compile. JPA, Java and Kotlin, every architecture.
- Now the helper names the repositories that are written, as it does for the domain's own entities. 2.x's code, which writes one for each entity, is as before.
- Files: `RepositoryHelperBaseRules`, `SpecFactory`, `DomainSpec`

#### `updateBySpecification` keeps what `update` keeps, with `@forceupdate` too
- `updateBySpecification` and `update` treat a field with both `@access(admin)` and `@forceupdate` alike now. Every store, Java and Kotlin. The code of
  an entity without such a field is what it was.
- Files: `ServiceAccessRules`

- Tests: `JoinedMemberTest`. Three models were generated, compiled and called over HTTP on H2 before and after: JPA (layered, ddd, hexagonal; Java and Kotlin)
  and MyBatis (layered, hexagonal; Java).
