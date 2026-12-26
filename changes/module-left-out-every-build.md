### Bug Fixes (builds of several modules - the second build without one of them)

#### A build without a module leaves the same alone every time, also in a project that has no merge base yet
- Why: a build that leaves a module out keeps the module's code, tables and types ("A build that leaves a module out no longer deletes
  that module's generated code, nor forgets its tables"). In a project without
  `.elasticore/generated-base.zip` - the first builds after a clone of a repository that ignores it, or after the move from 2.x - only the
  first such build did. It saved a base of the modules it was told of, and the next one read "not in the base" as "never generated here". With
  `core` built twice and `app` left out, the second build
  - took `app`'s tables out of `schema-state.json` and wrote a migration with a commented `DROP TABLE member`. The next build with both modules wrote
    an active `CREATE TABLE member`, which fails on every database that has the table;
  - wrote `schema.yml`, `semantic_model.yml` and `context-map.md` without `app`. With `core` left out, it wrote a second set of them into `app`.

  The same happened on the first build where the base was older than the module: `app` came with a pull, and the base on this machine was of
  `core` alone. A project that commits its base with every module in it did not see any of it.
- Now every build asks the same question of what is there, whether the project has a base or not. A module that has a blueprint and is not among the
  run's modules is one of the project's if
  - the merge base holds a file of it, or
  - its generated code is on disk, in its own folder or where its namespaces go, or
  - a file of the whole project names it: a class of its packages in `schema.yml` or `schema-state.json`, its domain in `semantic_model.yml` or
    `context-map.md`, its table in `db/schema-{db}.sql`.

  These are the files such a build leaves alone, so it cannot take them away from the next one. The base has the form it had.
- A blueprint that has none of these is none of the project's modules, now from the first build on. The same goes for a module with a base of its own.
  Code in a folder with a `settings.gradle` of its own says nothing, and the DDL waits only for a module that `schema.yml` or the DDL names.
  A module or a domain whose blueprint is gone is cleaned up as before, whatever still names it.
- Two modules may have an entity of one name in tables of their own (`Room` in `base_room` and in `shop_room`). Whose a type or a table is, is told by the
  package of its class. By the name alone, a build without the one module took its table for the other's, and dropped it from the state.
- When upgrading: nothing to do, and a build with every module writes what it wrote. No release dropped a module on the second build: 3.1.0-rc5
  and earlier dropped it on the first, and the entry named above says how to take that back. Do the same in a project built with a snapshot of `main`.
- Checked: `LeftOutModulesTest` builds a part of a project three times and then the whole, for JPA and MyBatis, without `core` and without `app`, from a
  repository without the base and from one without the generated code too: no file changes, no migration is written, and `elcoreValidate`
  passes after each. By hand the same was run for 91 combinations of a kind of project and a start, among them Kotlin, MongoDB, the TypeScript client,
  `mapping: xml`, namespaces into another module, `merge = false`, the DDL without migrations and the first 3.0 build: the second and the third build
  change no file. An application with Flyway and `ddl-auto=validate` starts on a database made before the four builds.
- Files: `LeftOutModules`, `DdlRun`, `RulesGenRunner`; the env guide's section 12.6 (en, ko); `LeftOutModulesTest`, `ModulesProject`.
