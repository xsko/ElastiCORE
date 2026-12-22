### New Features (DDL - one migration for a working session)

#### `elcoreDdl --squash` makes the Flyway migrations not committed yet into one for each database
- Why (raised on issue 327): with `ddl { migration = 'flyway' }` every build that finds a table changed writes a
  migration, and `./gradlew -t classes` builds on every save. A session of trying things out left a file for each step,
  and a column added and renamed on the way went to production as a column nobody uses. Cleaning up was by hand: delete
  the files, restore `schema-state.json`, build again.
- Writing none during a continuous build, as the issue proposes, was tried and left: an application that keeps its
  development database with Flyway and `ddl-auto: validate` then does not start after a table change
  (`Schema validation: missing column`). So a build writes what it wrote, and the squash is a command of its own.
- Now: `./gradlew elcoreDdl --squash`, before the commit. For each database it replaces the migrations git's HEAD does
  not have with one, from HEAD's `schema-state.json` to the one on disk; the state stays as it is. A session that ends
  where it began leaves none; a history not committed at all becomes its `init`; a second run finds nothing to do. No
  table is read, so it is the same for JPA and MyBatis, Java and Kotlin, `output = 'v2'`, and a domain with
  `ddl.separate: true` has its own.
- Refused, with nothing changed in any history and the file and what to do named: a migration edited since ElastiCORE
  wrote it, or the developer's own; a last commit whose state and migrations are of different builds (`git commit -a`
  takes the state and leaves the new file out - its column would be in no migration); a committed migration later than
  an open one; a project outside git, or one whose migrations git ignores; a state started with `-PddlBaseline` and not
  committed. A committed migration is never touched. The replaced files are copied to
  `build/elasticore/ddl/squashed/{version}/`, and put back when a file cannot be replaced. A development database that
  ran them has to be made again.
- `build/elasticore/ddl/migrations.txt`, which a build that writes a migration adds to, has each one's hash and the
  states it goes from and to. After `clean` a file has no record and is named, with the way by hand: delete the
  migrations not committed, restore the state from git, build.
- Unchanged: the migrations, the state and the schema a build writes, byte for byte. `--erd` and `--squash` are options
  of `elcoreDdl`, passed only when given.
- The rule guide's `gradle -t` section says which schema setting to develop with, from a run of 3.1.0-rc4:
  `ddl-auto: update` on a kept database refuses an enum constant added later (the old `CHECK`) and cannot add a required
  field to a table with rows, where the Flyway migrations do both; with `create-drop` a sign-in ends where its account is
  made again.
- Checked: `MigrationSquashTest` (JPA in Java and Kotlin, MyBatis; four databases): the squashed file is, byte for byte,
  the one the same change writes in one step in a project of its own, the state does not move and the next build writes
  nothing; the first migration, a database added in the session, a change taken back, a committed step, a separate
  domain, line endings, a file held open, and each refusal with nothing changed. `ElastiCorePluginTest`: the options pass their properties
  when given and none otherwise.
- Files: `MigrationSquash`, `ElcoreDdlTask` (new), `DdlRun`, `DdlConfig`, `RulesGenRunner`, `ElastiCorePlugin`; env guide
  9-1 and rule guide (en, ko); `MigrationSquashTest` (new), `ElastiCorePluginTest`.
