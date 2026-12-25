### Bug Fixes (3.0 code - `@column` on an enumeration field)

#### An enumeration field is kept in the column `@column` names, everywhere
- Why: over JPA `role: UserRole @column(ROLE_CD)` was kept in `role`, without a word. The name was left out of the entity, `orm.xml`, the DDL and
  `schema.yml`; the semantic model said `ROLE_CD`, a column the table did not have, and an `@Index` on `ROLE_CD` could not be made. Over
  MyBatis `@column` and `@col` were read, and `@db` was not. A field of a type the DSL does not have (`Map<String,Object>`,
  `List<String>`) had the same.
- Now `@column`, `@col` and `@db` name the column of every field kept in one column, own, of an `@abstract` parent or of an
  `@embeddable`, what that one inherits and a value inside it included: `@Column(name = "ROLE_CD", nullable = false, length = 10)` where it was `@Column(nullable = false, length = 10)`. JPA and MyBatis,
  Java and Kotlin, every architecture. The name is said once on the field (`NamedColumns`), and every reader asks the field.
- An `@Index` may call such a column by its field, over MyBatis too, where the DDL had an index on a column that is not there:
  `@Index(columnList="role")` is one on `role_cd`. A name another column of the table has stays that column's.
- As before: under `@embedded(prefix)` the column is the prefix and the part's field name, whatever its `@column` says; a list of codes
  (`List<UserRole>`) keeps its own table; a MongoDB document reads `@column` and `@col`, not `@db`.
- **When upgrading**: a project with such a word on an enumeration field has its column renamed, `role` to `role_cd` - over MyBatis only one that
  says `@db`. Rename it in the database before the new code runs, and in SQL you wrote yourself. With `ddl { migration = 'flyway' }` the next build writes
  the rename as a migration, and the values, `NOT NULL` and indexes stay with it; `ddl-auto: update` would add an empty column beside the old one.
  An `@Index` that says the old name goes on working. `elcoreMigrationCheck` lists the columns, for a project 2.x generated too. To keep the
  column, take the word off the field or name the column there is, `@column(role)`. The migration guide has a section on it.
- Where no migration renames them the build that changes the columns says so, once: `This build calls these columns otherwise -
  [shop] Member.role: column role is now role_cd` - in a 3.0 project, in one that moves from 2.x, and where the migrations start with that
  build. It compares with the `schema.yml` the last build wrote; a project without that file is not told. A build of
  one domain (`-Pdomain`) says that domain's columns, and a client's build none: `schema.yml` keeps the old name of a column until its code is written.
- A migration renames the column in the tables of the entities that have the field - a subclass's root table, an audit table and a list of values
  among them. Another table that loses a `role` and gets a `role_cd` in the same change has two columns, as before.
- A name may go from one enumeration to another: `role @column(rank)` beside `rank @column(rank_cd)`, or two that change places. The migration
  renames the end of a chain first and goes over a third name for two that change places, so each field keeps its values; the lists for
  a project without migrations say which goes first. After it a column called `rank` is the `role`'s, which the names do not tell: `schema-state.json`
  says `"enumColumns": "named"`, where the DSL names such a column. A state without it has every enumeration by its field's name, and the
  build that goes on from it makes all of them the DSL's, once. The state keeps it from then on, and a name is changed as any other field's: a new
  column, the old one to review - and nothing at all where two fields change names with each other, which leaves the same columns.
- Where a child of the same table (`@rollup`) keeps the old name, the column stays: the migration adds the new one and copies the values,
  `UPDATE payment SET kind_cd = kind WHERE dtype IN ('CARD')`, in the audit table too.
- A code of another length in the same build is a rename, and then a wider column, or a narrower one to review. Where the column held another kind
  of value, or the `schema.yml` of the last build gives it to another field, it is not this one's: a new column, and the old one to review.
- A class that says the old column itself, by an edit of yours, keeps it: the build that names the others says which stayed behind.
- `elcoreDdl` run before the code is generated again refuses, as it does without the sources: the classes still have the old columns. `elcoreDdl
  --squash` leaves the migration of the upgrade alone: commit it as it is.
- The 2.x generator and `output = 'v2'` read no `@column` on an enumeration, as ever; the template now has one, so that the compatibility
  checks hold it.
- Checked: `NamedColumnsTest` compares the columns in the entity, `orm.xml`, the mapper XML, the DDL of the four databases, `schema.yml` and the semantic
  model with the DSL, for every kind of field, over JPA and MyBatis, Java and Kotlin, layered and hexagonal. `DdlMigrationTest` runs the migrations
  on H2 with a row in the table, a chain, two names that change places and two children of one table among them, renames in the tables of the field alone, and has the build say the columns once. `elasticore-behavior` `NamedColumnsTest` writes, reads, finds and sorts a pupil by its enumerations over HTTP and reads
  the columns, in every combination.
- Files: `NamedColumns` (new), `Field`, `MyBatisSql`, `RulesGenRunner`, `UpgradeNotes`, `UpgradeSection`; for the rename `ColumnRename` (new), `SchemaDiff`, `Schema`, `Table`, `Database`,
  `DdlRun`, `MigrationSquash`; annotation, DSL, env and migration guides.

#### What `@column` does not read is said
- Why: the annotation guide showed `@col(unique=true)` and named `length`, `unique` and `nullable` as its parameters. No generator reads them: the column was not
  unique, and nothing said so.
- Now the 3.0 code says it as a DSL warning: `[shop] Member.login: @col(unique=true) is not read - the word gives the column's name only; write
  @unique` - not where the field says the same by its own word. The guides (en, ko) show the name alone. What is generated does not change; a build
  with `-Pstrict` stops on the warning.
- Checked: `NamedColumnsTest.whatIsNotReadIsSaid`.

#### `@jpa:Enumerated(STRING)` compiles
- Why: the 3.0 entity imports what it uses one by one, and `EnumType` was not among it: `@jpa:Enumerated(EnumType.STRING)` did not compile, nor did the
  `@jpa:Enumerated(STRING)` the DSL guide writes.
- Now both are written `@Enumerated(EnumType.STRING)` with the import, in Java and Kotlin. No project that compiled changes.
- Checked: `NamedColumnsTest.enumeratedIsImported`.
- Files: `JpaEntityBaseRules`.
