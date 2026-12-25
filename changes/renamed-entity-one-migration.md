### Bug Fixes (JPA - migrations of an entity renamed or removed)

#### One build writes the whole migration
- Why: with `ddl { migration = 'flyway' }`, `Club` renamed to `Team` was a migration that only created `team`; the next build, with nothing changed, wrote
  a second one with the drop of `club` under review, and `elcoreValidate` failed on what had just been committed. An entity taken out of the
  model had its drop one build late too. The tables are read off the generated sources, and the old entity's source is removed behind the DDL step.
  `schema-h2.sql` had the old table once more as well.
- Now the DDL step leaves out the sources the run removes: the migration of the build that changes the model has `CREATE TABLE team` and, to
  review, `-- DROP TABLE club`, and the next build has nothing to write. `elcoreValidate` reads the sources the same way. A class that stays
  keeps its table: one you edited, one your own code still uses, one you wrote.
- Over JPA in Java and Kotlin, layered and hexagonal, and with `mapping: xml`. Over MyBatis, whose tables come from the model, it was so already.
- Checked: `DdlMigrationTest` renames and removes an entity in seven combinations, builds again, and runs `elcoreValidate`; it fails without the change.
- Files: `RulesGenRunner`, `DdlRun`, `JpaSchemaReader`.
