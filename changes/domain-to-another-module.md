### Bug Fixes (builds of several modules - a domain in another module)

#### A domain moved into another module takes its generated files along, with what was edited in them
- Why: a domain is moved by putting its `blueprint/shop` folder into another module. The build then generated its classes in the new module
  and kept the old ones, for good: each class of the new module counted as code that still uses the class of the same name in the old one. Every
  class was there twice. What the developer had written in the generated files stayed in the old copies, and the edited ones were taken out of
  `.elasticore/generated-base.zip` as "yours now". A domain with a database of its own (`ddl.separate: true`) started a second history in the new
  module, whose first migration creates the tables the database has.
- Now each file goes to the new module when the build writes it there for the first time, with the edits in it and its merge base,
  and a change of the DSL in the same build is merged into it. The migrations and `schema-state.json` of a separate database go along as they
  are, and no table changes. One line says what went, and names the developer's own classes that stay behind:

  ```
  [elcore3] moved: 16 generated file(s) of shop from app/ to web/, with what you wrote in them; written by hand and left in app/: src/main/java/com/acme/shop/PriceRule.java
  ```

  The same when a namespace names another module (`control: web://...`), when the blueprint of a project of one module goes into a module, with
  `-Pdomain` of the domain, with `merge = false`, and when the developer moved the sources by hand and only their base was left behind.
  A build that does not have the new module leaves the files where they are, with their base, and the next one with both takes them along.
  Where domains share a package, a class that carries no name of the domain (`PageableObject`) stays with the ones that remain.
  `elcoreValidate` and `elcoreMigrationCheck` say what the build would move and write nothing. With `output = 'v2'` only the migrations go
  along (`elcoreDdl`); the 2.x generator leaves the old module's classes, as it always has.
- When upgrading: a project whose domain was moved with an earlier version has both copies. The next build removes the ones
  in the old module that were not edited. An edited one stays, as the build that moved the domain had said: take over what you wrote and delete it. A second
  `V..__init.sql` of a separate database that has not run yet: delete the new module's `db/{domain}/migration`, and build; the old one goes along.
- Checked: `MovedDomainTest`; by hand JPA, MyBatis and MongoDB, layered and hexagonal, Kotlin, the TypeScript client, `mapping: xml`, a separate database with
  `elcoreDdl --squash` after it, contract tests, the first 3.0 build of a 2.x project: every file is where it was but for its module, byte for
  byte, and a second build changes nothing.
- Files: `MovedFiles` (new), `RulesGenRunner`, `DdlRun`, `GeneratedCache`, `OrmMapping`; the env guide's section 12.7.
