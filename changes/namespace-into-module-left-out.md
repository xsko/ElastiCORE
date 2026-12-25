### Bug Fixes (builds of several modules - a namespace into a module that is not in the build)

#### Code for a module that is not in the build is no longer written into the domain's own module
- Why: `control: core://com.acme.job.web` writes a domain's controllers into the module `core`. A build of the domain's module without
  `core` wrote `VisitController` and `JobApiErrors` into the domain's own sources. From the next build of both on, each class was there twice, for good:
  `core/.../VisitController.java is no longer generated, but batch/.../VisitController.java still uses it`, or the other way round - the
  second copy counted as code that uses the first.
- Now such a file waits for a build that has the module, and what that module holds of it stays as it is. The line of what was left alone says it:

  ```
  [elcore3] left alone: 18 generated file(s), the DDL (db/), schema.yml - core (base) has a blueprint and is not among this run's modules; 1 file(s) that go there are not written; build with it to bring them up to date, ...
  ```

  The same for the domain's messages, labels, contract tests and `schemaInfo: model`. Where the entities go into such a module
  (`entity: core://...`, JPA), the DDL and the migrations wait with them: their tables are read off the classes.
- What the domain wrote into a third module before its namespace was changed waits there, with your edits and its base.
- A module is told by its blueprint or by what this project generated into it. A namespace that names any other module writes into the
  domain's own, as before, and so does a project of one module.
- When upgrading: the next build removes the second copies an earlier one left. One you edited stays and is named as yours: put what you wrote into the
  class in the other module, and delete it - with `merge = false`, a controller or service too, which is the developer's from the start. A class that is only in the domain's own module, as no build ever had the other, goes on being generated there; the
  first build with both moves it, with your edits.
- The code 2.x generates (`output = 'v2'`) goes where it went.
- Checked: `NamespaceOfModuleLeftOutTest`; by hand with and without the merge base, for a module without a blueprint, and on projects 3.1.0-rc5 had left the copies in.
- Files: `RulesGenRunner`, `LeftOutModules`, `DdlRun`; the env guide's sections 8.2 and 12.6.
