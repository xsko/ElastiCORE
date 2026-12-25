### Bug Fixes (Kotlin - `@encrypt` with a search in an `@abstract` parent)

#### A searched `@encrypt` field of an `@abstract` parent compiles in Kotlin, with one of the entity's own beside it too
- What happened: the entity wrote `fun indexEncrypted()` again, which its parent has already: `'indexEncrypted' hides member of
  supertype 'Person' and needs 'override' modifier`. Kotlin over JPA and MyBatis, layered, ddd and hexagonal. The check that was to prevent it, and
  to refuse searched encrypted fields in both classes, never saw an inherited field.
- Now the method stands where the field is declared: `open fun indexEncrypted()` in the parent, none in an entity that only inherits the field,
  and in one with a searched encrypted field of its own `override fun indexEncrypted()`, which calls `super.indexEncrypted()` first. So the two
  may be in both classes, which the annotation guide said the build refuses.
- Java is as it was: the entity's method writes every index it has.
- When upgrading: nothing. A project with such a model did not compile.
- Checked: `EncryptFieldTest.kotlinIndexesAnInheritedFieldInItsOwnClass` (three classes of a hierarchy, JPA and MyBatis, each
  architecture), `javaIndexesEveryFieldInTheEntity`; `elasticore-behavior` `EncryptTest.theIndexOfAParentsColumn` stores such rows and finds
  them by the parent's column and by their own, in JPA and MyBatis, Java and Kotlin.
- Files: `EncryptRules.java`; annotation guide, "@encrypt" (en and ko).
