### Bug Fixes (builds of several modules - an entity that moves into a new module)

#### The table of an entity stays when its new module is not in the build yet
- Why: `Room` moves from `core` into the new module `app`, `core` is built alone, and then both are. The build of `core` found `Room` in none of its blueprints: it
  wrote a migration with `-- DROP TABLE room`, took the table out of `schema-state.json` and said nothing of `app`, which it had never generated.
  The build of both wrote an active `CREATE TABLE room`, which fails on every database that has the table.
- Now a table is not taken out while a blueprint of the project has its entity, built in this run or not, generated yet or not. The DDL and `schema.yml` stay
  as they are, the line at the end of the run names the module, and the build of both writes no migration for the table.
  An entity that is in no blueprint any more loses its table as before. A folder with a `settings.gradle` of its own is another project and keeps nothing.
- When upgrading: nothing to do. If a build wrote such a pair of migrations and neither ran on a database you keep, take both files and `schema-state.json`
  back to the last commit before them, and build with every module.
- Checked: `LeftOutModulesTest` moves an entity for JPA and MyBatis, with migrations and without, with the merge base and without, and then takes it out.
- Files: `LeftOutModules`, `DdlRun`; the env guide's section 12.6 (en, ko).
