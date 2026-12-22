### Bug Fixes (3.0 code - moving from 2.x)

#### The 2.x services, controllers and repositories of a domain the 3.0 code writes none for are looked at
- Why (issue 536): 2.x writes a repository for every entity with a key, and a service and a controller for one with a
  DTO; the 3.0 code writes them for `@expose`, `@service` and `@repository` only. A 2.x file the 3.0 code no longer
  writes was looked for only in the packages the run wrote a file into. In a domain where no entity has one of the
  three it writes nothing into `service`, `control` and `repository`, so the 2.x files there were never looked at:
  the build printed nothing, `elcoreMigrationCheck` said `removed or no longer written and used by your code: 0`, and
  `compileJava` then failed on them (`PaymentCardCoreService`: `cannot find symbol - method toSpec(...)`).
- After: the packages `namespace.service`, `namespace.control` and `namespace.repository` name are looked at whether
  or not the run writes into them, as the ports' properties and the MyBatis XML already are. The build and the check
  say what they say in any other domain: `... is no longer generated, but ... still uses it - kept` for a file still
  used, `REMOVED(the DSL no longer produces it)` for an unedited one nothing uses, and the check's report lists the
  files the 2.2 generator stamped, which the build leaves as they are.
- What stays: the generated text. `output = 'v2'` and `merge = false` do not look into these packages, since they do
  not ask what still uses a file before they remove it. A project with no 2.x file there is told nothing more.
- Checked: `ServicelessDomainMoveTest` - `v2` then `v3` over an `entity @dto` with none of the three: the build and
  the check name the kept `MemoCoreService`, the check writes nothing and lists the files stamped 2.2, the files go
  once nothing uses them, `merge = false` removes none, and a project with only the developer's own classes in those
  packages hears nothing. Four of the six tests fail without the fix. `elcoreRulesCheck -Pstrict` and
  `elcoreTreeCheck` as before.
- Files: `RulesGenRunner`; test `ServicelessDomainMoveTest`.
