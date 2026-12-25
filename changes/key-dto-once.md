### Bug Fixes (the 3.0 code: Java, Kotlin, the TypeScript client; every architecture and database)

#### An entity's key DTO is written once, from the entity
- Why: `BadgeKeyDTO` was written once for each DTO with `@template(Badge)`, with what that DTO says of itself: its `@jsonview`, its
  `@implements`, its own label of the key. The last one was left. Where two of them differ, `elcoreValidate` right after a build ended with 1:
  `stale: .../BadgeKeyDTO.java`.
- Now it is written once, from the entity, as the entity's own `BadgeDTO` has the key. An entity whose DTOs all leave the key out has none, as
  before.
- **When upgrading:** a key DTO changes where another DTO of the entity gave it an annotation or an interface. The code 2.x generates
  (`output = 'v2'`) is as it was.
- Checked: `ValidateTest.aBuildWithSeveralDtosOfOneEntityIsUpToDate` builds and validates layered, ddd and hexagonal, JPA, MyBatis and MongoDB,
  Java, Kotlin and TypeScript, and expects no file to be written twice.
- Files: `RulesGenRunner`, `SpecFactory`.
