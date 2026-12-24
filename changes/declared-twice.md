### DSL warnings (every mode, and the 2.x generator)

#### A name declared twice in a domain is said with both places
- Why: an entity in two files of a domain, or twice in one, was dropped without a word. The last one was generated, the fields of the
  other were gone, and `elcoreValidate -Pstrict` passed. Two branches that each add an `Order:` in a file of their own merge without a
  conflict into exactly that.
- Now a DSL warning, at the one that is not used: `.../a.yml:12: [shop] entity Order is declared twice, here and in .../b.yml:30 - the
  entity is the one in b.yml, without the fields of this one; rename one, or write them as one`. Which one is used depends on the
  section, and the warning names the right one: the first DTO and metric, the last entity, enum, port and repository.
- Said too: a key written twice in one file, of which YAML takes the last - `entity:`, `fields:`, a field, a constant, a command and its
  parameter, a move of `states:`, a port's method, a setting of `env.yml`; two methods of a repository with one `id:` or with none; an
  entity and an enum of one name in one package, which are one class (the layout of `namespace.base`), and a DTO and an enum of one name
  for the TypeScript client; two domain folders with one `domainName` and one package.
- Not said, as meant: a DTO declared beside the one generated for an entity, a field over a `@template`'s, a command in `commands:` and
  `states:`. A type name two domains have keeps its own warning.
- What is generated does not change, in the 3.0 code nor in 2.x's. The 2.x generator, which fails a build on a DSL warning, prints it and
  goes on; a metric in two files still fails it, as before.
- **When upgrading:** `elcoreValidate -Pstrict` fails on a model that has one. Put the two together or rename one.
- Checked: `DeclaredTwiceTest` (each kind with its lines, CRLF, quoted keys, a byte order mark, three files), `ValidateTest`; 16 such models
  generated before and after with the 3.0 code and the 2.x generator are the same; no template or sample of this repository has one.
- Files: `DeclaredTwice` (new), `DslLocations`, `YamlFileMainModelLoader`, `DomainLevelModelLoader`; DSL, env and migration guides.
