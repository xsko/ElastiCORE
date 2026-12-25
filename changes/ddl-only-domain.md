### Bug Fixes (DDL - `elcoreDdl -Pdomain`)

#### `elcoreDdl -Pdomain=shop` writes the DDL of the whole project, not of a part of it
- Why: with `-Pdomain` the task read the settings of the named domains only. The tables of a JPA domain with a database of its own
  (`ddl.separate: true`) that was not named were taken for the project's: they came into `db/schema-{db}.sql`, `schema-state.json`, and a
  migration with an active `CREATE TABLE`. The tables of a MyBatis domain that was not named went out of the three, and the next build of
  the whole project created them again.
- Now: the task writes the DDL of the whole project whatever `-Pdomain` says, as it already did for the tables of one database.
  `--erd` and `--squash` still take the named domains. A project with a MyBatis domain, whose DDL `elcore3` writes, is refused
  with `-Pdomain` as it is without.
- When upgrading: nothing. If such a migration was written, delete it and take `schema-state.json` back.
- Checked: `LeftOutModulesTest.theDdlOfOneDomainIsTheProjects`; a project with a JPA and a MyBatis domain by hand.
- Files: `RulesGenRunner`.
