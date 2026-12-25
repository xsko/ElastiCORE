### Bug Fixes (fields - `@default` of a decimal in Kotlin and of a `biginteger`, a `boolean @primitive`)

#### `decimal(5.2) @default(1.5)` compiles in Kotlin, `biginteger @default(9)` in both languages
- What happened: Kotlin was given Java's `new BigDecimal("1.5")`. A `biginteger` was given the bare number, `BigInteger huge = 9;`. `0`, `1` and `10` of a decimal were right, as they are constants.
- Now `BigDecimal("1.5")` and `java.math.BigInteger("9")`, with `new` in Java. A default that is no number (`java.math.BigInteger.ONE`) is written as it is.

#### Java: an entity with a `boolean @primitive` field compiles
- What happened: its DTO declares `private boolean active`, whose getter Lombok calls `isActive()`, and the mapper reads `getActive()`: `cannot find symbol`.
- Now that DTO has both, `isActive()` and `getActive()`. The JSON is the same.
- A field named `isActive`: the entity's DTO, which did not compile, has `getIsActive()` and `setIsActive()`, and its JSON says `isActive`, as without `@primitive`.
- So has the DTO of a command's parameters (`SalesOrderShipCommand`), which the service reads.
- When upgrading: a DTO of no entity compiled, and nothing in it changes: `isActive` stays Lombok's `isActive()` and `setActive()`, `active` in the JSON.
- Checked: `FieldKindsTest.aDefaultThatIsAnObject`, `aPrimitiveBooleanIsRead`; `elasticore-behavior` `KindsTest.aFieldOfEveryType`.
- Files: `DefaultValueLiteral.java`, `DtoBaseRules.java`.
