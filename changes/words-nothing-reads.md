### Bug Fixes (DSL - a word that is read, but not where it stands)

#### A word of the DSL that changes nothing at its place, over its store or in its architecture is said
- Why: the build named a word it does not know (`@requird`). A word it knows was taken anywhere, and did nothing where no rule reads it: `@expose` on
  a value, `@min` without a number, `@length(minimum=3)`, `@event` in layered, `@columnDef` over MyBatis, a name that `env.yml` does not have after
  `@env:`, `@tbl` and `@columnDefinition` of 2.x. The developer saw a build without a word and an application without the effect.
- Now, in the 3.0 code, each is a DSL warning with the file and the line, and with what to write instead where there is something:
  `src/main/resources/blueprint/shop/model/order.yml:7: [shop] Order.c: @min says nothing without a value, as in @min(1)`. A declaration gets one line
  for a cause, with the fields it holds for: `Order.a, b: @expose is read on the meta line of an entity ..., not on a value of an entity`.
- Said as well: a word written twice on a line, of which only the first is read (`@Index`, `@invariant`, `@searchFlag` and `@label(en=...)` may be
  written again); `@owner` without `@access`; `@body` on a parameter that goes into the address; and the settings
  `defaultGeneration: false`, `template:`, `testCode: true` (Java) and `outbox: true` (layered), which the 3.0 code does not read.
- Not said: a line of a DTO that repeats what the entity's field has, which does what the word asks; a word whose effect is there without it, as
  `@ManyToOne` on a relation; and any word in a project with rule sets of its own, which may read it. The 2.x generator, which fails on any DSL
  warning, takes them as before.
- Made to be said, not to work, where the word would move data (`@tbl`, `@discrim`, `@columnDefinition`, `@columnDef` over MyBatis): a table or a
  column that changes its name on an upgrade is an empty one.
- **When upgrading**: the generated code is the same. `elcoreValidate -Pstrict` fails where such a word stands; each was without effect there, so
  take it out or write what the warning names.
- Checked: `UnreadWordsTest` (new), and `SilentWords`, which holds the table against what is generated in all eighteen modes, both ways: a word that
  changes nothing has to be said or have its reason in `dsl-words.txt`, and a word that changes something may not be said to do nothing.
- Files: `AnnotationWords` (the table), `WordPlaces`, `LayeredWords` (new), `RulesGenRunner`, `ServiceAccessRules`, `MongoEntityFileRules`.

#### `@dto:com.acme.Marked` on the meta line of an entity no longer takes its DTO away
- Why: with `@expose` or `@service`, the DTO of the entity is made unless the line has `@dto`, and the loader took the native annotation for that word:
  no `ParcelDTO` was written, and the project did not compile (`cannot find symbol: class ParcelDTO`), in Java and in Kotlin.
- Now the DTO is there, and the annotation is said: `Parcel: @dto:com.acme.Marked is written on a field of a DTO, not on the meta line of an
  entity`. The same rule holds for `@jpa:` and `@entity:`, which are written on an entity and its fields, and for an `@env:` name, which is what `env.yml`
  says it is: on the meta line of a DTO, an enumeration, a port, a method or a repository each was dropped without a word.
- A Kotlin entity over MyBatis or MongoDB with `@jpa:` on its meta line imported `jakarta.persistence.*`, which such a project does not have, and did not
  compile. The import is gone; the annotation is said to be written on a JPA entity alone.
- The code 2.x generates does not change.
- Checked: `UnreadWordsTest.aNativeAnnotationIsSaidWhereNothingWritesIt`, `withoutJpaNothingOfItIsImported`; each prefix on every kind of meta line and field, Java and Kotlin, over JPA,
  MyBatis and MongoDB (`dsl-words.txt`).
- Files: `DataTransferModelLoader`, `WordPlaces`, `JpaEntityAnnotationRules`.

#### The guides showed words where nothing reads them
- Annotation guide: `@query` and `@native` on a port's method (the SQL stands under `query:`), `@patch` (it is `@HttpEndpoint(..., method="PATCH")`),
  `@jsonSerialize` and `@jsoninclude` (they are written with `@dto:`), and `drivers: List<RentDriver> @search(eq)`, which only 2.x joins.
- Port guide: `pageable: true` is read by nothing; a method that returns `Page<...>` is paged by the `Pageable` it takes. `@body` changes nothing.
- Env guide: an annotation of `annotations:` without `@entity:` or `@dto:` is written nowhere, where the guide said everywhere.
- New in the annotation guide, 2.10: the words that worked and no guide named (`@fetch`, `@joinField`, `@lob`, `@DynamicInsert`, `@implements`,
  `@includeNull`), and the other spellings of a word (`@pk`, `@minval`, ...).
