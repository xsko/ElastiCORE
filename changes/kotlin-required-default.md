### Bug Fixes (3.0 code, Kotlin - a class that did not compile)

#### A required field with a default of a root its commands change compiles
- Why: `rank: int! @default(5)` on a root without `@editable` under `ddd` and `hexagonal` stopped the build: `type mismatch: inferred type is Int?
  but Int was expected` in its creation writer.
- After: the creation writer sets such a field to the value it is given; a `null` for it is refused as before.
- Checked: compiled with Kotlin 1.9 over JPA and MyBatis, the field declared and inherited; `KotlinInheritedClassTest`.
- Files: `DddBehaviorRules`.
