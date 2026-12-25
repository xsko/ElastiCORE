### Bug Fixes (Kotlin - an `int` in ports, events and factories)

#### An `int` key compiles in ddd and hexagonal, and so do an event and a factory that carry an `int`
- What happened: the Kotlin port and its adapter wrote the key's Java type, `fun findById(cntId: Integer): Optional<Cnt>` and
  `existsById(cntId: Integer)`. The service hands them an `Int`: `type mismatch: inferred type is Int but Integer was expected`. Every
  root with an `int` key, `ddd` and `hexagonal`, over JPA, MyBatis and MongoDB. A layered project was not affected. A domain event of such a root, or
  one that carries an `int` (`@event(Made(count))`), had `val thingId: Integer?`, and the `@factory` of a root with a required
  `int` took `count: Integer`: neither compiled where the generated code used them.
- The generated service test (`testCode: "true"`) asked its repository for `any(Integer::class.javaObjectType) ?: 1`, which is no `Int` either, and for a `LocalDate`, a `BigInteger` ... it did not import; an
  enumeration as a key was given a text. JPA, ddd and hexagonal, and a layered entity with `@deleted`.
- Now each names `Int`, the test names any other type in full, and an enumeration's sample is its first constant. The Java code is as it was.
- When upgrading: a project with such a key or event did not compile. One with such a factory did, called with `5 as Integer`: a `<Root>Factory.kt` you have not edited gets the `Int`, so write `5` there; one you have edited stays as it is.
- Checked: `KeyKindsTest.anIntKeyInKotlinPorts`, `aKeyInAServiceTest`, `FieldKindsTest.anEventAndAFactoryOfAnInt`; `elasticore-behavior` `KindsTest` makes, changes,
  finds, moves and deletes rows with an `int` key in every combination.
- Files: `DddRepositoryPortRules.java`, `DddMyBatisPortsKt.java`, `DddMongoPortsKt.java`, `DddDomainEventRules.java`, `DddFactoryRules.java`, `ServiceTestBaseRules.java`.
