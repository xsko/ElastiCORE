### Bug Fixes (JPA - `@discriminator`)

#### A field JPA has no discriminator type for is refused
- Why: `way: Way @discriminator`, on an enumeration, was generated as `@DiscriminatorColumn(name = "null", discriminatorType = DiscriminatorType.WAY)`, which does
  not compile, and the DDL had a column named `null`. A `long` gave `DiscriminatorType.LONG`, which there is not either.
- Now the build stops with the file and the line: `Pay.way: @discriminator is for a string or an int, and the field is Way`. Write it as `string(20)`, and the value of
  each child with `@rollup(discriminator=...)`. A string and an int are generated as before.
- Checked: `SubclassTableTest.aDiscriminatorOfAnotherType`, Java and Kotlin.
- Files: `JpaEntityAnnotationRules`.
