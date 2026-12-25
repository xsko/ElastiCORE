### DSL warnings (builds of several modules, and the 2.x generator)

#### Two modules with a domain of one name are said with both places
- Why: the modules of a build are one project, and its domains are known by their names. With a domain `shop` in `app-a` and another in `app-b`, the
  DTOs, the search DTOs and the mapper of `app-a` were generated from the model of `app-b`, without a word: a field `room` that only
  `app-b` declares was in the `VisitDTO` of both. Different packages and different entities did not help.
- Now a DSL warning: `app-a/src/main/resources/blueprint/shop/env.yml:4: [shop] env.yml config.domainName is the name of two domains, here and in
  app-b/src/main/resources/blueprint/shop/env.yml:4 - modules generated together are one project, and the DTOs, the search and the mapper of
  this one are made from the model of the other; give each a name of its own, or generate with one of the two modules at a time`.
- What is generated does not change. The 2.x generator, which fails a build on a DSL warning, prints it and goes on.
- **When upgrading:** `elcoreValidate -Pstrict` fails on such a project.
- Checked: `LeftOutModulesTest`; seven pairs of modules (packages, entities, folders and names alike or not) generated alone and together, with
  the 3.0 code and the 2.x generator.
- Files: `DslLocations`, `RulesGenRunner`, `ModelExtractor`; the env guide's section 12.6.
