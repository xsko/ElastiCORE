### Bug Fixes (v3 Kotlin JPA entity - `@embedded(prefix)`)

#### A Kotlin entity with `@embedded(prefix)` compiles: its column overrides are written as Kotlin writes nested annotations
- Why: `shipTo: Address @embedded(ship)` renames each column of the embedded value with an `@AttributeOverride`
  (`JpaEntityBaseRules.attributeOverrides`). The Kotlin entity got the Java form - `@AttributeOverrides([` ...
  `AttributeOverride(name = "street", column = @Column(name = "ship_street"))` ... `])` - and `compileKotlin` failed
  (`Expecting an element`, `An annotation can't be used as the annotations argument`). With the inner `@` taken off
  alone, the bracketed list still fails (`Type mismatch: inferred type is Array<AttributeOverride> but
  AttributeOverride was expected`). Kotlin writes an
  annotation inside another one as a constructor call, without `@`, and passes the array value of an annotation's
  single `value` as a vararg, without brackets. No Kotlin sample has a prefixed embedded value, so nothing caught it.
- After (Kotlin): `AnnoCode` writes an annotation nested as an attribute's value without its `@`, as it already did for
  the entries of a list, and the array of a single-element annotation as its entries alone:
  ```kotlin
  @AttributeOverrides(
    AttributeOverride(name = "street", column = Column(name = "ship_street"))
   , AttributeOverride(name = "city", column = Column(name = "ship_city"))
  )
  var shipTo: Address? = null
  ```
  Java, and every other annotation, are written as before (`@AttributeOverrides({` ... `column = @Column(...)` ...
  `})`): only this rule nests an annotation as an attribute's value, and only it passes a list as the single value.
  MyBatis and MongoDB write no `@AttributeOverride` (MyBatis prefixes the SQL columns).
- Checked: `KotlinEntityFileTest.embeddedWithPrefix_isWrittenAsKotlinWritesNestedAnnotations` (fails before:
  `@AttributeOverrides([`, `column = @Column(`); `JpaEntityGapCoverageTest.embeddedWithPrefix_emitsAttributeOverrides`
  keeps the Java form. A throwaway Kotlin project (layered; a JPA, a MyBatis and a MongoDB domain, each with
  `shipTo: Address @embedded(ship)` beside an unprefixed `billTo: Address @Embedded`): `compileKotlin` failed before
  with the errors above and passes now, and a `@DataJpaTest` stored and read back `shipTo` in `ship_street` /
  `ship_city` beside `billTo`'s `street` / `city`.
- Files: `AnnoCode.java`, `KotlinEntityFileTest.java`, `JpaEntityGapCoverageTest.java`.
