### DSL warnings (every mode, and the 2.x generator)

#### A name declared twice in a domain is said with both places
- Why: an entity in two files of a domain, or twice in one, was dropped without a word. The last one was generated, the fields of the
  other were gone, and `elcoreValidate -Pstrict` passed. Two branches that each add an `Order:` in a file of their own merge without a
  conflict into exactly that.
- Now a DSL warning, at the one that is not used: `.../a.yml:12: [shop] entity Order is declared twice, here and in .../b.yml:30 - the
  entity is the one in b.yml, without the fields of this one; rename one, or write them as one`. Which one is used depends on the
  section, and the warning names the right one: the first DTO and metric, the last entity, enum, port and repository.
- Said too: a key written twice in one file, of which YAML takes the last - `entity:`, `fields:`, a field, a constant, a command and its
  parameter, a move of `states:`, a port's method, a setting of `env.yml`; two methods of a repository with one `id:` or with none; two
  domain folders with one `domainName` and one package.
- **Two names of one source file:** `[shop] entity Order here and entity order on line 9 differ in case only: on Windows and macOS they
  are written as one file, io.acme.shop.domain.model.Order, and only one of them is left; rename one`. Said on any system, for
  entities, value objects, DTOs, enums and ports, and for what an entity is generated with: `OrderDTO`, `OrderSrchDTO`,
  `OrderResultDTO`, `OrderKeyDTO`, `OrderService`, `OrderCoreService` and a command's `OrderShipCommand`. Of one name in any case, too:
  an entity and an enum in one package (the layout of `namespace.base`), a DTO and an enum of the TypeScript client, a declared
  `OrderKeyDTO` (the generated one is written over it), the commands `ship` and `Ship`, the entities `Order` and `OrderCore`.
- **Two fields of one getter:** `itemNo` and `itemno` in one class. Lombok writes one getter for the two: the value of an enum's or a
  command's was lost without a word, an entity's code did not compile. Asked of the classes the 3.0 code writes (entities, DTOs, search
  DTOs, enums, a command's parameters), so a field that a DTO does not have - taken out with `itemNo: --`, not in the brackets of
  `@template(Order[...])`, a relation - is not said. In Kotlin, and of a class and its parent, only names that differ in the first letter
  have one getter; in TypeScript none.
- Not said, as meant: a DTO declared in place of the one generated for an entity, a field over a `@template`'s, a command in `commands:`
  and `states:`, constants and a port's methods that differ in case only. A type name two domains have keeps its own warning.
- What is generated does not change, in the 3.0 code nor in 2.x's. The 2.x generator, which fails a build on a DSL warning, prints it and
  goes on; a metric in two files still fails it, as before.
- **When upgrading:** `elcoreValidate -Pstrict` fails on a model that has one. Put the two together or rename one.
- Checked: `DeclaredTwiceTest` (each kind with its lines, CRLF, quoted keys, a byte order mark, three files), `ValidateTest`; `OneGetterTest` compares the
  warnings with the generated classes (19 kinds of fields, seven ways a DTO gets them, JPA, MyBatis, MongoDB, Kotlin); 16 such models
  generated before and after with the 3.0 code and the 2.x generator are the same; no template or sample of this repository has one.
- Files: `DeclaredTwice` and `OneGetter` (new), `DslLocations`, `SourceCode`, `FieldCode`, `RulesGenRunner`, `YamlFileMainModelLoader`, `DomainLevelModelLoader`; DSL, env and migration guides.

#### A DSL warning about a name in any script has its file and line
- A warning about `고객.이름` was said without them: the lookup of #527 knew names of the letters A to Z only. It takes every name Java does now;
  a name still ends where it did, and what stands after `--` is not one. So does the hint about a `: ` in a field's `--` text.
- Checked: `DslLocationsTest.aNameInAnyScriptHasALine` (an entity, field, command, lifecycle, enum, metric, port and repository).
