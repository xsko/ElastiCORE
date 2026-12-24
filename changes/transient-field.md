### Bug Fixes (`@transient`)

#### `@transient` keeps a field out of the table in every store
- Why: the word was in no guide. JPA took its annotation and wrote the column all the same (`@Column` stood beside `@Transient` in the DDL's reading of it), MongoDB stored the field, and MyBatis left it out without a word:
  one model, two meanings.
- Now it means what it says: the class and its DTO have the field, and no table and no document does - for a value, a relation, a value object, a part of one and a field of an `@abstract`
  class, in Java and Kotlin. A request brings it and the service reads it, with its `!`, its length and its `@default`; a row read back does not have it.
  `schema.yml` shows `@Transient`, and the semantic model leaves it out.
- What needs a column stops the build and says so: a search that looks in such a field, and `@id`, `@sequence`, `@genid`, `@unique`, `@encrypt`, `@deleted`, `@formula`, `@count` and `@statefield` on it. In
  `@sort` it is left out with a warning.
- **When upgrading:** a field with this word is stored no more over JPA and MongoDB. Take the word off a field whose values you keep; the code is then what it was. `elcoreMigrationCheck` lists the
  fields, and the next migration the columns to drop. A `!` field's column refuses new rows until it is dropped. The 2.x generator and the 2.x-compatible output do not read the word, as before.
- Checked: `TransientFieldTest`, `UpgradeSectionTest`; the tables on H2 and the rows over HTTP, JPA and MyBatis, Java and Kotlin, layered and hexagonal; MongoDB generated and compiled; `elasticore-behavior`
  `ValueObjectPartsTest`.
- Files: `FieldSpec`, `ValuePart`, `EntitySpec`, `JpaEntityBaseRules`, `MyBatisSql`, `MongoDocs`, `DddValueObjectRules`, `IdReferences`, `SortablePaths`, `SpecFactory`, `UpgradeNotes`, `UpgradeSection`,
  `SchemaCodePublisher`
