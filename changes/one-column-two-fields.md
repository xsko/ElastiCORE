### Bug Fixes (DDL and model checks - two fields in one column)

#### A column named by a field and by a relation read through it (`@joinBy`) no longer depends on the order of the two lines
- Why: with `noted: string(20)` and `card: Card @ManyToOne @joinBy(noted)`, the first of the two lines gave the column of
  the JPA DDL its type, length, `NOT NULL` and comment. With the relation first the column could be shorter than the
  field (`VARCHAR(12)`, the length of the related key). Hibernate's own tables always have what the field says.
- Now: the field that writes the column says what it is, in the table, its audit table, a single-table hierarchy and
  the key, whichever line is first. The comment is the label of that field, else the label of the relation. MyBatis's
  DDL has the relation's label by the same rule; in `hexagonal` it had none for any reference.
- The key of a one-to-one that is the entity's own (`noted: long @id @sequence` with `card: Card @OneToOne
  @joinBy(noted)`): with the relation first, the DDL left out that the database generates the key.
- Upgrade, JPA only, and only where the relation's line is the first of the two (comments can come in both orders):
  - A longer length and a comment are in the migration.
  - A shorter length, another type, a `NOT NULL` that comes and one that goes wait in its review part. A key that is now
    generated is named there, to change by hand.
  - A `NOT NULL` that the relation alone gave (`card: Card!` over `noted: long`) stays in the database until you run its
    statement. Write `noted: long!` to keep it in the model too.
- A DSL warning names both lines, and the type to write, where the field is not of the related key's type or length, and
  where the relation is required and the field is not.
- A foreign key a database does not make is left out of its DDL, which says so in its place: SQL Server makes one only between
  columns of one type and length, PostgreSQL and Oracle between those of one kind. The script stopped there before. Where the
  types become one, the foreign key waits for review: its rows were never checked.
- SQL Server: a key that gets longer is changed by hand, and the columns that refer to it wait with it. The migration changed them
  at once and stopped at the foreign key it makes again.
- H2: a migration that drops an index on the column of a foreign key that stays failed ("Index belongs to
  constraint"). It now drops the key first and makes it again after the index.

#### A key of another kind than the field that holds it, and two fields that both write one column, are said by the build
- `noted: int` with `card: Card @ManyToOne @joinBy(noted)`, where Card's key is a long, and a DTO: the generated mapper did
  not compile. The build now stops with both lines and what to write. Without a DTO such a model builds and runs as
  before, with a DSL warning.
- `noted: string(20)` with `other: string(12) @column(noted)`, two relations or a field and a relation in one column, one of
  them in a value object too, and `@readonly` on one of them, which does not take it out of what is written:
  - JPA: the application did not start ("Column 'noted' is duplicated in mapping"). The build now stops.
  - MyBatis: a DSL warning. It starts and reads, and every create and update fails with "Duplicate column name".
    Its DDL still has the column as the first of the two says it: neither can be stored.
  - In Kotlin the same: it was run there, and fails with the same error and the same statement.
- Checked, in Java:
  - 3.1.0-rc5 and this change over JPA, both orders of the two lines: `layered`, `hexagonal` and `ddd` on Boot 3 start on
    the generated H2 DDL with `ddl-auto=validate`.
  - An upgrade from 3.1.0-rc5 with rows on H2, JPA `layered`: every row is kept, the application starts with `validate`.
    MyBatis `hexagonal`: the migration holds comments only, the application starts.
  - The key of another kind and the two writers on 3.1.0-rc5: JPA, MyBatis; the key of another kind on MongoDB too.
  - `ColumnOfTwoFieldsTest`: 16 pairs of a field and a relation read through it, both orders, the DDL of the four databases:
    JPA `layered`, `ddd` and `hexagonal`, with `@jpa:SQLRestriction` and with `mapping: xml`; MyBatis `layered` and
    `hexagonal`. Seven pairs that both write the column are refused over JPA in both orders.
  - `RandomColumnsTest` (six seeds): 30 of 30, and 5 of 30 without the change. `RandomHistoriesTest`: 18 of 18.
- Which foreign keys PostgreSQL, Oracle and SQL Server make is asked of the databases themselves in CI (`ForeignKeyTypesTest`).
  Kotlin was not run on the finished change.
- Files: `Table`, `Column`, `Database`, `SchemaWriter`, `EnumKeyCodes`, `SchemaDiff`, `JpaSchemaReader`, `MyBatisTables`, `TwoFieldsOneColumn`, `MapperBaseRules`,
  `RulesGenRunner`, `DslLocations`; tests `TwoFieldsOneColumnTest`, `ColumnOfTwoFieldsTest`, `RandomColumnsTest`, `RandomHistoriesTest`,
  `ColumnModel`, `MigrationHistory`, `TestDatabase`.
