### Bug Fixes (keys - an entity without one, and an inherited `@sequence` over MyBatis)

#### An entity with `@expose` or `@service` and no key at all is said to be served by nothing
- What happened: the 3.0 code writes a repository, a service and a controller by the entity's key. One without a key, its own or an inherited one, got its class and its DTOs and nothing else, and the build did not
  say a word. JPA, MyBatis and MongoDB.
- Now it is a DSL warning: `[Shop] Memo: @service gives it no repository, service or controller: it has no key (@id)`. What is generated does not change.
- When upgrading: `elcoreValidate -Pstrict` fails on a DSL warning, and so on this one. Declare the key, or take `@expose` off.

#### MyBatis: a key inherited from an `@abstract` parent may be a `@sequence`
- What happened: `Car @extend(Vehicle)` with `id: long @id @sequence` in the `@abstract` `Vehicle` stopped the build, and with a wrong reason: `mode: mybatis does not write id: a generated value that is not the key (@sequence)`.
- Now it builds as with any other inherited key, with the warning that nothing serves it over MyBatis.
- Checked: `KeyKindsTest.anEntityWithoutAKeyIsSaid`, `anInheritedSequenceIsTheKey`.
- Files: `EntityChecks.java`, `RulesGenRunner.java`, `MyBatisSql.java`.
