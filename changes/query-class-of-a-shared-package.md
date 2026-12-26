### Bug Fixes (3.0 code over JPA - the `Q` class)

#### Domains whose entities are in one package have one `Q`, with the entities of all of them
- Why: each domain wrote `Q` for itself, to the same file, and the last one's was left. The other domains' entities were not in it, a relation between entities of the two did not compile (`Q.java: cannot find
  symbol`), every build wrote the file twice again, and `elcoreValidate` right after a build ended with 1 (`stale: Q.java`).
- Now the domains of a module whose `Q` is one file (one entity package; with `mapping: xml` one persistence package) get one text, in Java and Kotlin: the entities of all of them, the same whichever domain
  `-Pdomain` names. A relation goes on from one domain's entity to the other's: `Q.Member.ticket().title(Op.EQ, "a")`.
- A domain with an `@abstract` entity alone has no part in it, and leaves the `Q` of the others as it is wherever it comes in the order.
- Two domains with an entity of one name in one package write one class, and the last is left. `Q` names the fields of that one.
- A build that is not told of a module whose entities go into the package leaves `Q` as it was, and says so.
- Two modules with one such package each have a `Q`, of one full name. Where an entity of the one refers to an entity of the other, the project did not compile. Now it does: `Q` has no method for that relation, and a
  DSL warning names the relation, the method and the namespace to change. Without a type of the other's the build prints a note, which `-Pstrict` does not count: two applications may share a package name.
- **When upgrading**: a project whose domains have packages of their own gets the same `Q` files. In one that shares a package the next build adds the entities that were missing.
- The 2.x generator and the 2.x-compatible output are as they were.
- Checked: `SharedQueryClassTest`, `MovedDomainTest` (its two runs that had to allow a file written twice no longer do); `elasticore-behavior` `SharedQueryTest` compiles such a `Q` and finds the rows of one domain by a field of the other's, over JPA in Java, layered
  and hexagonal.
- Files: `RulesGenRunner`, `SpecFactory`, `DomainSpec`, `QBaseRules`, `KotlinQRules`, `LeftOutModules`; dev guide.

#### `mapping: xml`: `Q` of a domain without an enumeration compiles
- Why: with an entity package that is not the enumerations', `Q` imported the enumerations' package whether or not the domain has one: `Q.java: package com.acme.crm.code does not exist`. The samples' own domain without an
  enumeration had that import too.
- Now it is imported where the domain writes an enumeration into it. No other `import x.*` names a package that may be empty: 33 domains without enumerations, DTOs or value objects, in each combination
  of JPA, MyBatis and MongoDB, Java and Kotlin, layered, ddd and hexagonal, compile but for this one.
- **When upgrading**: such a project did not compile. One with an enumeration in each domain gets the same files.

#### Two values of the model that make one class name in one package are said by the build
- Why: `shop-order` and `shopOrder` are both `ShopOrder...` in Java, and `Sale @event(LinePlaced)` and `SaleLine @event(Placed)` are both `SaleLinePlacedEvent`. The build wrote one file twice, kept the last and said nothing.
- Now it names both lines, the class, and what to change. Values in packages of their own are left alone.
- Domain names: the build stops where a service of the one calls what only its own mapper or repository helper had, which did not compile. Where the class that is left has all that is called - an entity without
  `@expose` has no such service - it is a DSL warning, as for the error handler, the outbox, the HTTP configuration and the architecture test. Of a class only one of the two writes nothing is said.
- Events: a DSL warning where both carry the same types, since a listener cannot tell them. Where the types differ the build stops.
- Two policies whose names make one class name (`kms-pii`, `kmsPii`), in two domains of one package: such a model is refused. Write one name in both, or a name that differs in more than its case and its separators.
- Names that differ in case only (`shop`, `SHOP`) are one file on Windows and macOS and two on Linux: a DSL warning on every system.
- **When upgrading**: the domain names and events that stop the build did not compile before. The DSL warnings are new, and `-Pstrict` counts them.
- The 2.x generator, the 2.x-compatible output and the TypeScript client are as they were.
- Checked: `OneClassOfTwoValuesTest`. One of its tests generates a model with each such value twice, in seven outputs, and fails on a file written twice that the build does not name.
- Files: `RulesGenRunner`, `DddDomainEventRules`; env and annotation guides.
