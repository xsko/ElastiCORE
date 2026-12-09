### Bug Fixes (v3 entity - `@discriminator`)

#### A single-table root imports `InheritanceType` and `DiscriminatorType`
- Why (issue 476): an entity with a `@discriminator` field is written as the root of a single-table hierarchy,
  `@Inheritance(strategy = InheritanceType.SINGLE_TABLE)` and
  `@DiscriminatorColumn(name = "type", discriminatorType = DiscriminatorType.STRING)`. A 3.0 entity imports the types
  of its annotations and what a rule adds, and nothing read the names inside an annotation's values, so neither enum
  was imported and `compileJava` failed (`cannot find symbol: variable InheritanceType`). The errors that followed
  (`getSortAscending()`, a mapper's getters) were Lombok's, which does not run while a symbol is missing. Java and
  Kotlin, layered, ddd and hexagonal alike; an entity with a `@jpa:` line compiled, since that line brings
  `jakarta.persistence.*` with it.
- Now: the rule that writes the two annotations (`v3-class-annotations`) imports
  `jakarta.persistence.InheritanceType` and `jakarta.persistence.DiscriminatorType` with them, as it does
  `jakarta.persistence.Index` for an index.
- Unchanged: an entity without a `@discriminator` field; the 2.x generator and the 2.x-compatible output, which import
  `jakarta.persistence.*`. MyBatis refuses `@discriminator` and MongoDB does not write these annotations.
- Checked: `EntityFileV3Test` (Java) and `KotlinEntityFileTest` (Kotlin) - the root imports both enums, an entity
  without a discriminator neither; the first failed before the change in both languages. `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `JpaEntityAnnotationRules`, `EntityFileV3Test`, `KotlinEntityFileTest`.
