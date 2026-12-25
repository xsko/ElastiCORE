### Bug Fixes (builds of several modules - a build without one of them)

#### A build that leaves a module out no longer deletes that module's generated code, nor forgets its tables
- Why: the generator took everything it did not produce in a run over all the domains it was given for something the DSL no
  longer says. A run that was given a part of the modules - a subproject not included in the Gradle build, or
  `elasticore { modules = ['core'] }` in a project that has `app` too - ended with exit value 0 and had:
  - deleted the generated files of `app`, also those its domains write into another module (`control: web://...`), and taken
    the edited ones out of `.elasticore/generated-base.zip`, so that no later change of the DSL was merged into them;
  - taken the tables of `app` out of `db/schema-{db}.sql` and `schema-state.json`. The next full build wrote a migration with
    an active `CREATE TABLE`, which fails on a database that has the table;
  - written `schema.yml`, `semantic_model.yml` and `context-map.md` from the rest of the modules, or a second set of them in
    another module when the first one was left out, and deleted `graphql/elasticore-graphql.properties` when `app` named its path.

  `elcoreValidate` failed such a build with every file of `app`, and `elcoreMigrationCheck` listed them as removed.
- Now a module that has its blueprint on disk and is not among the run's modules is left as it is, as `-Pdomain` leaves the
  other domains: its files and their base, and each file of the whole project that holds a part of it. The run says so in one line:

  ```
  [elcore3] left alone: 16 generated file(s), the DDL (db/), schema.yml - app (shop) has a blueprint and is not among this run's modules; build with it to bring them up to date, or delete its blueprint to have them cleaned up (elasticore-env-guide.md 12.6)
  ```

  The modules of the run are generated as before, and their stale files go; a class of theirs that hand-written code of the
  module left out still uses is kept, as in a full build. The migration of a change made in them comes with the next build of
  all modules. `elcoreDdl --erd` draws the modules of the run and says whose tables are missing. The code 2.x generates
  (`output = 'v2'`) leaves the same files of the whole project alone.
- `elcoreValidate` of a part does not call a `semantic_model.yml` stale that the build of that part leaves alone. An entity whose name
  is in quotes in `schema.yml` (`On`) keeps the file as any other does.
- A domain or a module whose blueprint is gone, or that says `enable: false`, is cleaned up as before. A blueprint this project never
  generated is none of its modules: an example with a build of its own, or a copy of the project inside it (a git worktree, a backup).
- A module without a domain that the build is no longer told of keeps the classes its own hand-written code uses, as a module of the build
  does.
- A project has one `schema.yml`, `semantic_model.yml` and `context-map.md`, in the first module of the build. Those an earlier build wrote into another
  module go, with the next build that writes its own.
- Two modules may hold the same domain, one built at a time. Where their entities differ, `ddl.separate: true` in both gives each its
  own migrations: no build knows all the tables of a database they share, and its migrations would wait for good.
- The Maven plugin: a module of a `<profile>` that is off is one left out. `mvn` typed in its folder generated it alone, as a project of its
  own; now it is a build of the root project with that profile. A profile of a POM below the root was never seen; the ones that are on are.
- A module that is left out for good and keeps its blueprint goes on being left alone: section 12.6 of the env guide says how to have
  `schema.yml` and the DDL written without it.
- When upgrading: nothing to do, and a build that has all its modules writes what it wrote. If a build with 3.1.0-rc5 or
  earlier left a module out, look for a migration with a commented `DROP TABLE` followed by one with a `CREATE TABLE` of the
  same tables. If neither has run on a database you keep, take both files, `schema-state.json` and
  `.elasticore/generated-base.zip` back to the last commit before that build, and build with every module.
- Checked: `LeftOutModulesTest` runs the generator over a project of three modules, whole, without one, and whole again, and compares
  every file and the merge base, with the checks, the DDL without migrations and `merge = false`.
  The same comparison was made by hand for JPA and MyBatis, layered, ddd and hexagonal, Kotlin, the TypeScript client, `mapping: xml`,
  GraphQL, the Ossie export, contract tests and `runtimePackages`, MongoDB in Java and Kotlin, and in a Gradle build whose
  `settings.gradle` leaves the subproject out: no file changes in the build without the module. `GeneratorMojoTest` and `MavenBuildTest` have a module in a profile that is off.
  Tables of entities whose names start in lower case or are not English are kept too.
- Files: `LeftOutModules` (new), `RulesGenRunner`, `DdlRun`, `BlueprintLoader`, `OrmMapping`, `SchemaCodePublisher`, `GraphQlSettings`,
  `ModelExtractor`, `GeneratorMojo`; the env guide's sections 1-2 and 12.6, the rule guide (en, ko); the tests above.
