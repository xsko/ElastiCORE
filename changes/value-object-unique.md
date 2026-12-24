### Bug Fixes (value objects - `@unique`; MongoDB - `@index`)

#### `@unique` on a field of a value object is a unique index in each place it is embedded
- Why: `Place: entity @embeddable` with `no: string(20) @unique` got a unique index in no generated DDL, over JPA and MyBatis, so two rows with the same number were stored.
  MongoDB had one where the value stands plainly, and none for a value inside a value or a field that comes from an `@abstract` class.
- Now each place has its own: `uk_store_home_no` and `uk_store_work_no` for `home: Place @embedded(home)` and `work: Place @embedded(work)`. A number may be the same in both, and rows
  without the value do not count. Under a prefix the override says `unique = true`, so Hibernate makes the same constraints. MongoDB declares a sparse unique
  `@CompoundIndex` of the document. A second row with a taken value is answered 409 (`unique`). `@unique(false)` says there is none. The Ossie export
  lists the columns under `unique_keys`.
- **When upgrading:** the next migration adds these indexes, and fails where two rows have the same value already. Look first, for each `uk_` index it makes:
  `SELECT home_no FROM store GROUP BY home_no HAVING COUNT(home_no) > 1`. MongoDB makes its own at start, where `auto-index-creation` is on, and does not start on
  duplicates. Without the word, or with `@unique(false)`, there is no index, as before.

#### MongoDB declares every `@index` of an entity
- Why: with two or more `@index` on the meta line only the first became a `@CompoundIndex` of the document class; the others were lost without a word.
- Now all of them are there, in one `@CompoundIndexes`. Where `auto-index-creation` is on, the missing ones are made at the next start.
- Checked: `ValueObjectColumnsTest`; over HTTP on H2 with the generated DDL and with Hibernate's own, JPA and MyBatis: 409 for the second row, the same index names; `elasticore-behavior`
  `ValueObjectPartsTest` (JPA and MyBatis; MongoDB on CI).
- Files: `FieldSpec`, `ValuePart`, `JpaEntityBaseRules`, `JpaSchemaReader`, `MyBatisTables`, `MongoEntityFileRules`, `OssieSemanticModelExporter`
