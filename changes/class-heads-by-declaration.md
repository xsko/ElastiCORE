### Bug Fixes (classes of the developer's, read by their declarations)

#### The head of an entity's class may be written on several lines, with a constructor, and with its annotations beside it
- Why: of a split root the class with the entity's name is the developer's. The generator looked for its `class Card : CardBase()` and for its annotations by lines, and found them only as it had written them itself.
- As it was in 3.1.0-rc5, over JPA under ddd and hexagonal:
  - Kotlin, with the head on several lines (a formatter does that), with a constructor (`class Card(\n    val since: Int = 0,\n) : CardBase()`) or with an interface before the base: **each build ended with exit 1**, `ddl: the tables are
    read off the generated entity sources, and no column read for card ... nothing was written for the project`. It also said that the class does not extend `CardBase`, and with a constructor that its annotations differ or are missing.
  - Java, with the head on several lines, and both languages with an annotation over several lines or beside the class: with `elasticore.merge=false` a table changed in the DSL was to be updated by hand in each build, and with `@deleted` the build
    ended with exit 1, `the class has no @SQLDelete`, which it had. Beside the class a second `@Entity` and `@Table` were written into it.
  - Java, with a record pattern or another word of a Java newer than 17 in one of its methods: `ddl: Card.java: not read (Parse error ...)`, and no schema.
  - A Kotlin entity written by hand with its properties in the constructor had none of those columns in the schema.
- Now such a class is read by its declarations, in Kotlin and in Java, by one reader for the schema, the class annotations, the superclass, and the constructor of a service extension; what its methods do is not read. Java that does not parse is said to be
  unread, with what is wrong in it, as before; Kotlin with a form the reader does not know is read by its lines, as before.
- In code written as the generator writes it nothing changes: the tables, columns, indexes and keys read from all samples are the same.
- Where the DSL no longer splits the entity and you changed the line of its class, both have changed one line: a merge conflict with its marks in the file, as before.
- Checked: the forms above in both languages, in ddd and hexagonal, built again without a change, with a table, an index and `@deleted` added to the DSL, and with the entity no longer split, with the merge and without, against 3.1.0-rc5.
  `ClassHeadTest`, `JavaSourceTest`, `JpaSchemaReaderTest`, `OwnedFileRepairTest`, `ConstructorDriftTest`.
- Files: `ClassHead`, `JavaSource` (new), `KotlinSource`, `JpaSchemaReader`, `PagedSearches`, `UpgradeSection`, `RulesGenRunner`.
