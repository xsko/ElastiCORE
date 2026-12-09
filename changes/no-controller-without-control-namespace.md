### Bug Fixes (controller - a domain without `namespace.control`)

#### No controller in the default package: a domain that names no `namespace.control` gets none, as in 2.x
- Why (issue 477): `elcore3` placed an `@expose` entity's controller by `namespace.control` without asking whether the
  domain names one. With neither `control` nor `base` (which lays `control` out as `.adapter.in.web`), the file went
  to the root of `src/main/java`, with no `package` line. It compiled, but component scanning never reaches the default
  package, so the API the model exposes was silently absent at run time. A build with `output = 'v2'` generates with
  `elcore`, the 2.x generator, which writes no controller then (`ControlSrcPublisher`) - so a 2.x project moving to the
  3.0 code got a new file in the default package, which `elcoreMigrationCheck` listed only as one more `WROTE`. The rule
  engine's own 2.x-compatible output (`elasticore.rules.v2`, what `elcoreRulesCheck` compares) wrote that file too.
- Now: no REST controller is written for such a domain - Java and Kotlin, JPA, MyBatis and MongoDB, every
  architecture, and the rule engine's 2.x-compatible output. The 3.0 code says so once per domain, naming the entities
  that would have had one (not an aggregate's members, whose controller the domain rules decline anyway): `[shop]
  Product is @expose but namespace.control is not set - no controller is generated`. The 2.x-compatible output says
  nothing, as 2.x. What calls the controller follows it: the TypeScript client gets no `ProductApi.ts`; the contract
  tests (`testCode: contract`) make no rows through it - nor through an entity of another domain that names no
  `namespace.control`, whose test is not written and is said ("it needs a Maker, which the API does not create"); and
  `GET /schema/info` (`schemaInfo: model`) names no `POST /search` of such a domain's entity for a relation to it.
- Unchanged: a domain that names `namespace.control` or `namespace.base`; the entity's other files (service,
  repository, DTOs, mapper). The GraphQL controllers, the `<Domain>ApiErrors` handler and the sign-in session
  controller fall back to the `service` package, as before. The env guide (section 8) says what leaving `control` out
  does.
- Checked: `NoControlNamespaceTest` - no controller and no class in the default package for v3 Java, Kotlin, MyBatis,
  MongoDB and the 2.x-compatible output, the warning once on the 3.0 outputs and not on the compatible one, no API in
  the TypeScript client; in a hexagonal domain the warning names the root and not its member; a contract test that needs
  a row of such a domain is not written, and another domain's schema names no search of it; with `namespace.control` the
  controller is in its package and the client has its API. All but the last failed before the change. `GuideTranslationTest`, `elcoreRulesCheck -Pstrict`,
  `elcoreTreeCheck`.
- Files: `RulesGenRunner`, `ContractTestSource`, `elasticore-env-guide.md` (en, ko), `NoControlNamespaceTest`.
