### Improvements (v3 - `@cascade` on a `@ManyToOne`)

#### `@cascade` on a `@ManyToOne` is said to count for nothing, and a reference without its key is a 400
- Why: `tag: Tag @ManyToOne @cascade(ALL)` cascades nothing, as in 3.0 and 2.x, and no build said so. A request that sent a new `Tag` there, without a key,
  was a 500, or a 200 that had lost the row.
- Now the build warns with file and line, in a value object and on the entity: "@cascade counts on @OneToOne only; on @ManyToOne nothing is cascaded: send the
  key of a stored row, or model it @OneToOne". `@ManyToOne(cascade = ...)` the same. Not of a member of the entity's own aggregate, which ddd and hexagonal
  save with its row.
- A reference without its key is a 400 (`reference-incomplete`), on a create and on an update, with `mapping: xml` too. In layered JPA that holds for each
  reference to one row a request sends as an object, with `@cascade` or without, asked for after `beforeSave`, so one that `beforeSave` saves is not refused.
  In ddd and hexagonal it holds for a reference in a value object and for one with `@cascade`; a row that is not there is a 404, as for any other
  reference. Over MyBatis and MongoDB the key alone is asked for of the entity's own reference.
- **When upgrading:** layered JPA in 3.1.0-rc5 could answer 200 to such a request and drop the row; it is a 400 now (migration guide, "Smaller changes").
- Checked: `ValueReferencesTest`, `ReferencedRowsTest`; over HTTP on H2 in Java, Spring Boot 3: layered and ddd JPA, layered with `mapping: xml`, hexagonal JPA in a value object, hexagonal
  MyBatis. Not run in Kotlin.
- Files: `CascadeToOne`, `ValueReferences`, `ValueReference`, `DddReferenceRules`, `JpaServiceFileRules`, `SpecFactory`, `RulesGenRunner`, `ReferencedRows`
