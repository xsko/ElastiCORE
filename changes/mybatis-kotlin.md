### New Features (MyBatis - Kotlin)

#### `mode: mybatis` is generated in Kotlin: `language = 'kotlin'`, layered, ddd and hexagonal
- Why (issue 411): a Kotlin build over MyBatis stopped (`[elcore3] domain '<d>' is mode: mybatis, but MyBatis code is
  written in Java; language = 'kotlin' is generated for JPA only. No source was written.`). Every DSL word is meant to work
  in every mode, and a Kotlin team on MyBatis could not use the generator.
- Now: three bundles - `mybatis-springboot-kt`, `ddd-mybatis-springboot-kt`, `hexagonal-mybatis-springboot-kt` - chosen by
  `architecture`, `language` and `mode` as the Java ones are; a Kotlin domain naming `jpa-springboot-kt`, `ddd-springboot-kt` or
  `hexagonal-springboot-kt` (in `publisher.rules` or `publisher.rules.kt`) gets the MyBatis one. Nothing in the DSL changes: no new
  word, setting or option.
  - The XML, the schema and the DDL are the Java ones, byte for byte (the `kt/` skeletons `mybatis_xml`, `mybatis_schema`,
    `mybatis_portXml` are copies of the `v3/` ones).
  - The entity is a Kotlin class of `var` properties (the Kotlin entity shell, without Lombok or JPA), which MyBatis fills
    through its no-arg constructor.
  - The mapper is a Kotlin interface whose functions are its statements. MyBatis runs only the interface's own functions, and
    a body in a Kotlin interface is not a JVM default method unless the build says `-Xjvm-default=all`; so what the Java
    interface writes as a `default` method is an extension function in the same file (`existsById`, a declared query's page,
    an `existsBy...`, a native query's rows read whole, `whole`), and what it writes as a `static` one (`SORT_COLUMNS`,
    `hasCondition`, `orderBy`) is the interface's `companion object`, each function `@JvmStatic`. No compiler flag is needed.
    The generated callers import the extensions; the repository adapter, in another package, imports them by name.
  - The layered service (`kt/mybatis_service.tmpl`) keeps the Java service's methods and signatures: the collections read for
    a page of rows in batches of 500 keys, the members written, replaced and deleted with their root, the stamps, the version
    check, the refused write discarded (`RefusedWrite`).
  - ddd and hexagonal: the root implements `Lifecycle` (`AggregateLifecycle`, as in Java and over MongoDB), the query port takes
    the search DTO and holds the declared queries, the application service takes the ports and the `Lookup`, and the repository
    adapter (`DddMyBatisPortsKt`, new) does what the Java one does - INSERT or a versioned UPDATE, members against the stored
    rows, to-one members before the root, the delete's version lock, a derived delete row by row, the events published,
    `Lookup.Source`.
  - A dbms port is a Kotlin mapper and adapter; the outbox is a Kotlin mapper (`save` and the relay's read are extensions),
    message and relay.
- Said, not stopped: `testCode` writes no service test under MyBatis in Kotlin (its skeleton is JPA's), once per domain.
- Refused, with the bundle to name: a Java build naming `mybatis-springboot-kt` (and the other Kotlin MyBatis bundles) in
  `publisher.rules`; a Kotlin build naming a Java or JPA rule set there; `ddd-*`/`hex-*` sets without `mybatis-ddd`, as in Java.
- Unchanged: the Java MyBatis output and every other output - `elasticore-template-mybatis`, `-ddd-mybatis`,
  `elasticore-sample-petstore-mybatis`, `elasticore-template-kt`, `-mongo`, `-kt-mongo`, `-ddd-mongo`, `-kt-ddd-mongo`,
  `elasticore-template-ddd` and `elasticore-sample-petstore` regenerate byte-identical to the previous commit. The per-entity
  generation of the runner was split into methods (the MyBatis and the 2.x-compatible artifacts); what each writes is the same.
- Checked: `elasticore-template-kt-mybatis` (new: `elasticore-template-mybatis`'s shop and its HTTP tests - not its
  `MigrationTest`, which checks the DDL and not the language - and a cart domain whose basket holds member lines and is read with
  tags through `@joinBy`, `CartApiTest`) - generated, compiled, 21 tests on H2; `elasticore-template-kt-ddd-mybatis`
  (new: `elasticore-template-ddd-mybatis`'s blueprint - shop hexagonal with the outbox, ports and declared queries, billing ddd,
  catalog layered - and its tests, run against the Kotlin application) - generated, compiled, 149 tests on H2, among them the
  generated Kotlin contract tests and `ShopArchitectureTest`. Of the Java tests, `BoundaryInvariantTest` (it reads the Java
  sources) and `ValueObjectTest` (Lombok's value object) are left out: the Kotlin value object is the Kotlin JPA one; a factory
  is a Kotlin `object`. Both samples run on Oracle, PostgreSQL and SQL Server in CI's database job (`dbTest`).
  `MyBatisGenerationTest` (Kotlin: the mapper, extensions and companion, the XML equal to Java's, collections and members,
  declared queries, the hexagon and its adapter, to-one members and versions, a dbms port, the outbox, the refusals),
  `PageSizeBoundTest` (Kotlin MyBatis, layered and hexagonal),
  `PersistenceAxisTest`; `elcoreRulesCheck -Pstrict` (158 MATCH / 0 DIFF / 2 ACCEPTED), `elcoreTreeCheck` (0 / 0 / 0).
- Files: `RulesConfig`, `RuleCatalog`, `RulesGenRunner`, `MyBatisEntityFileRules`, `MyBatisMapperRules`, `MyBatisQueries`,
  `MyBatisServiceFileRules`, `MyBatisDddRules`, `MyBatisPortRules`, `DddMyBatisPorts`, `DddMyBatisPortsKt` (new); templates
  `kt/mybatis_*.tmpl` (new); samples `elasticore-template-kt-mybatis` and `elasticore-template-kt-ddd-mybatis` (new); CI's database
  job; environment and rule guides (en, ko) 2.3 and the bundle tables.
