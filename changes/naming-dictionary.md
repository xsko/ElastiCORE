### Features (3.0 code over JPA and MyBatis - table and column names)

#### Table and column names from a naming dictionary: `elasticore { naming { } }`
- Why (issue 326): where a data dictionary fixes the physical names, every entity and field had to repeat its own in `@table` and
  `@column`, and nothing checked them against the dictionary. A rule cannot do it: it changes the annotations of an entity, not
  the mapper XML or the DDL.
- Now the build names a YAML file with the registered abbreviations, and the names are written into the model when it is loaded:

  ```gradle
  elasticore {
      naming {
          dictionary = 'meta/words.yml'
          table = '{area}_{words}'     // {words} by default
          unknownWord = 'fail'         // default; warn or snake keep that name as it is without the dictionary
          letterCase = 'upper'         // lower by default
      }
  }
  ```

  The file has `words:` (one or several words and their abbreviation), `classes:` (the word a column ends in, with the types it is
  for), `defaults:` (the class word a type gets) and `area:` (the code of each domain). With the issue's words `PolicyQuote` is
  `PL_QUOT`, `phoneNumber` `PHONE_NO`, `totalPremium: money(15.0)` `TOT_PREM_AMT`, `role: UserRole` `ROLE_CD` and
  `product: Product @ManyToOne` `PRDT_CD`.
- The JPA annotations and `orm.xml`, the mapper XML, the DDL, `schema.yml`, the diagrams and the semantic model read the same names,
  in Java and Kotlin, in every architecture. `@table` and `@column` win. The prefix of `@embedded(ship)`, the table of a
  `@ManyToMany` and that of a list of codes are named too.
- The build stops, naming each field, on a word the dictionary has not (all of them in one run), a class word on a field of another
  type, two names that became one, and a name longer than a database of `ddl.databases` takes.
- `letterCase = 'upper'` writes every table and column in upper case, the ones `@table` and `@column` give too: a dictionary and a
  DBA's catalogue are in upper case. The setting is not called `case`: that is a keyword of Groovy, and
  a `build.gradle` with it does not compile.
- A MongoDB domain keeps the names of the model, and `output = 'v2'` ignores the block; both are said.
- **When turning it on in a project that has tables**, they are renamed in the model and nothing renames them in the database. With
  `ddl { migration = 'flyway' }` the build stops and lists each old and new name rather than writing a migration that would create every
  table again, empty: rename them in a migration of your own, delete `schema-state.json` and build once with `-PddlBaseline`.
- SQL written by hand (`@formula`, a native query) says the names of the database; a native query that lists no `params` finds its entity by them.
- **Without the block nothing changes**, but for one fix below.
- Checked: `PhysicalNamesTest` generates a model with the dictionary and the same model with `@table` and `@column` on everything, over
  JPA and MyBatis, Java and Kotlin, layered, ddd and hexagonal, and compares every file. `DdlMigrationTest` turns the
  dictionary on over a history, renames the tables by hand, takes the state up again and runs the migrations on H2. Four of the
  behaviour combinations (`elasticore-behavior`) now have their tables named by a dictionary and pass the same HTTP tests, the JPA
  ones with Hibernate's `ddl-auto=validate`.
- Not covered: a rename migration written by the generator; an abbreviation changed after the tables exist is a new column, with
  the old one left for review. The names of a relation to an entity with a composite key stay JPA's, with a warning.
- Files: `NamingDictionary`, `PhysicalNames`, `RulesGenRunner`, `DdlRun`, `MigrationSquash`, `Schema`, `Database`, `Field`, `SqlQueryInfo`,
  `EntitySpec`, `SpecFactory`, `JpaEntityBaseRules`, `MyBatisSql`, `MyBatisSchemaRules`, `OssieSemanticModelExporter`; plugin
  `NamingSpec`, `ElastiCoreExtension`, `ElastiCorePlugin`; env guide 9-3.

### Bug Fixes (project DDL - a join table's columns)

#### The DDL has the columns `@JoinTable(joinColumns, inverseJoinColumns)` names
- Why: the project DDL read the name of a `@JoinTable` and not its columns, so a join table mapped by hand
  (`@jpa:JoinTable(...)`, an entity of your own) was created with Hibernate's default columns, which the application does not use.
- Now its `joinColumns` and `inverseJoinColumns` are read, from the annotation and from `orm.xml`.
- **On regeneration** `db/schema-{db}.sql` changes for a project that names them; with `ddl { migration }` the next migration adds the
  columns and leaves the old ones for review. Any other project gets what it had.
- Checked: `JpaSchemaReaderTest` (named and unnamed), `PhysicalNamesTest` (the generated annotation, and `mapping: xml`).
- Files: `JpaSchemaReader`.
