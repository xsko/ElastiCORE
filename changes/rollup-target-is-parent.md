### Bug Fixes (v3 entity - `@rollup` without `@extend`)

#### A `@rollup(entity=X)` entity without `@extend` or a key of its own extends X in the 3.0 code, as in 2.x
- Why (issue 478): a 2.x model may name the parent of a rolled-up entity only in `@rollup(entity=Payment, type=CARD)`.
  2.x and the 2.x-compatible output read the target as the parent and write `extends Payment`
  (`EntitySrcFilePublisher.getExtendInfo`, `JpaEntityCompatFileRules`), and the model both generators share gives the
  entity Payment's fields on the same reading (`AbstractDataModel`), so its DTO and its mapper carry `type`, `id` and
  `amount`. The 3.0 entity took its parent from `@extend` alone and extended nothing: with `mode: jpa`, the mapper's
  `from.getType()`, `getId()` and `getAmount()` failed `compileJava`, in Java and Kotlin, layered, ddd and hexagonal,
  with no warning.
- Now: when the entity has no `@extend` and no key field of its own (`@id`, `@pk`), the entity `@rollup(entity=...)` (or
  `target=`) names is the parent of the 3.0 code - the class line and its import, `class CardPayment extends Payment`
  and `class CardPayment : Payment()`. `SpecFactory` decides it once and keeps it on the entity's spec
  (`EntitySpec.rollupParent`), which `EntitySpec.parentName()` gives every 3.0 rule that asks: a rolled-up entity of the
  domain rules keeps its parent's reference check (`requireReferences` - no method of its own, or an override that calls
  the parent's first; a Kotlin `fun` that hid the parent's would not compile), an `@abstract(entity)` above the target is
  above the entity too, and MyBatis, which writes no table inheritance, stops the build with
  `extends Payment, which is not @abstract (table inheritance)` instead of writing a mapper that does not compile - the
  annotation guide already says `@rollup` stops a MyBatis build. A target named with its domain (`billing:Payment`) is
  the class `Payment`; a `@rollup` that names several (`entity="A,B"`) is read by its first, since a class extends one
  and 2.x's `extends A,B` does not compile.
- Not followed: 2.x's reading of a rolled-up entity with a key of its own, which is a fault of 2.x's. Made a subclass,
  a key of another name (`cardId: long @id`) compiles and Hibernate refuses it when the application starts (a subclass
  of a single-table hierarchy has its root's key - `ClassCastException: SingleTableSubclass cannot be cast to
  RootClass`), and a key of the parent's name (`id`) does not compile in Kotlin (`'id' hides member of supertype
  'Payment' and needs 'override' modifier`). The 3.0 code kept such an entity a class of its own, which compiled and
  started, and still does: its output is what it was before.
- Why in `SpecFactory` and not in the two entity file rules: the parent is read by more than the class line - the
  reference check, the MyBatis refusal, an `@abstract(entity)` above. Read in the file rules alone, the Kotlin entity of
  a rolled-up child with a reference of its own would extend its parent and still write a `fun requireReferences` that
  hides the parent's. No warning: the model is read as 2.x read it, and a DSL warning would also fail
  `elcoreValidate -Pstrict` for a 2.x model that has worked for years.
- Unchanged: an entity with `@extend` (it wins over the `@rollup` target), a `@rollup` without a target, a rolled-up
  entity with a key of its own, every project without `@rollup`. MongoDB, whose 2.x generator follows `@extend` alone
  (`DocEntitySrcFilePublisher`): a rolled-up document extends nothing, as before, in Java and Kotlin. The readings that
  follow 2.x's walk through `@extend` - the key flattened onto a DTO for a relation to the entity, a parent's
  `@deleted` - still follow `@extend` alone, as 2.x's do. The 2.x generator. The 2.x-compatible output, which still
  reads the target as written (`EntitySpec.declaredParentName()`) - a known gap there: for a target named with its
  domain it writes `extends billing:Payment`, where 2.x writes `extends Payment`. 3.0 still writes no repository,
  service or controller for a rolled-up entity without a key of its own - as with `@extend(X) @rollup`.
- The annotation guide's `@rollup` says that, without `@extend`, the entity `@rollup(entity=...)` names is the parent
  when the entity has no key of its own, as in 2.x, that an entity with a key of its own is not made a subclass, and
  that the form with `@extend` is the recommended one; the rule guide's `e.parentName()` says it too.
- Checked: `EntityFileV3Test` and `KotlinEntityFileTest` - `extends Payment` / `: Payment()`, `@extend` winning, a
  `rollupTarget` meta value alone naming no parent. `SignInAndReferencesTest` - the reporter's model on the layered 3.0
  code in Java and Kotlin (the mapper reads `getAmount()` through the parent), a target of another domain imported, and
  on the hexagonal code a rolled-up child without `@extend` that keeps its parent's reference check (no method, or an
  override calling the parent's first) in Java and Kotlin; the 2.x-compatible output's CardPayment declaration, Payment
  and the DTOs are the 2.x generator's. `RollupParentTest` - a target named with its domain or several, a key of its
  own (`cardId`, `id`) making no subclass in Java and Kotlin, the MyBatis refusal, an `@abstract(entity)` above the
  target (an exposed child is said to be served through it), a MongoDB document in Java and Kotlin that extends
  nothing. The tests of the parent failed before the change. Generated and compiled: the reporter's model, the same
  with `@expose`, and the hexagonal one, in Java and Kotlin - `compileJava` and `compileKotlin` failed before the change
  and pass after, and Hibernate starts on the reporter's entities; the entities with a key of their own are byte for
  byte what they were, compile in Java and Kotlin and start. The 2.x-compatible output of these models is byte for byte
  what it was. `GuideTranslationTest`, `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `EntitySpec`, `SpecFactory`, `JpaEntityCompatFileRules`, `elasticore-annotation-guide.md` and
  `elasticore-rule-guide.md` (en, ko), `EntityFileV3Test`, `KotlinEntityFileTest`, `SignInAndReferencesTest`,
  `RollupParentTest`.
