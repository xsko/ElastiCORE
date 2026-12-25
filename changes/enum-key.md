### Bug Fixes (a key of an enumeration)

#### `level: Level @id` compiles
- What happened: the files that name a row by its key - the controller, the repository, and under ddd and hexagonal the use case, the ports and their
  adapter - named the enumeration and did not import it: `cannot find symbol class Level`. Java and Kotlin, JPA, MyBatis and MongoDB. A composite key with an
  enumeration in it too (JPA).
- So did, over MyBatis and MongoDB, the files of another entity that name it: the repository of one that points at such a row (`grade: Grade @ManyToOne`), the adapter of its aggregate's root, the repository of a member.
- Now each file that names it imports it. No other key changes a line.
- JPA: the column of a key has the enumeration's code (`GLD` of `@db(code)`), as any other column of it. JPA applies no converter to an `@Id`: Hibernate 6 took the constant's number there, so an application on the project DDL did not start
  (`wrong column type encountered in column [metal]; found [character varying], but expecting [tinyint]`), and with Hibernate 7 none did (`'AttributeConverter' not allowed on attribute ... annotated '@Id'`). The key says `@Type(EnumKeyType.class)` now, a class of the runtime library that applies the enumeration's own converter, in the entity
  and in the key class of a composite key. An enumeration without `@db` is kept by its number, in the DDL as in Hibernate, as in any other column. With `mapping: xml` such a key keeps its annotations on the field, which the build says: `orm.xml` has no converter for an `<id>`. The generated architecture test (`archTest`) lets the domain name these.
- What Hibernate asks of a key's type is each database's own, and `EnumKeyType` answers it: a constant in a query (`where t.urgency.grade = UrgencyLevel.HIGH`) as its code, and on PostgreSQL an array of codes, by which it loads several rows at once. A type without these
  is well on H2, and the application does not start on PostgreSQL. A code that is a `decimal` or a `boolean` has a column of that type.
- MyBatis: a key kept by its code (`@db(code)`) was written as the code and looked for as the constant's name, so no read, update or delete by it found the row, a search ended in a 500, and so did a write that named the row from another.
  Every column with a handler of its own is bound by one method and read by one now: the key in each `WHERE`, `IN` and `<id>`, that of a joined row, of a member and of a reference. The same holds for a key of money or of a quantity.
- MongoDB: the `_id` of such a row was the constant's name (`GOLD`), and every read, update, delete and search by the key asked for the code (`GLD`), so none found it: Spring Data applies the converter the field names to what a query asks, and not to an `_id` it writes. The key names no converter
  now and is the constant's name in both directions, as it was already in a member's `_id` and in a reference to the row. Any other field of the enumeration has its code. The rows that are there stay as they are.
  This differs from JPA and MyBatis, where the key's column has the code: Spring Data takes a converter for every field but the id.
- The path takes the constant's name (`GET /api/shop/grade/HIGH`), as Spring MVC reads an enum, where the JSON has its code (`"H"`).
- The TypeScript client of an entity whose key is an enumeration imports the enumeration (it named the type without importing it, so `tsc` stopped with "Cannot find name") and puts the name of the constant in the path, also where its value is the code.
- Checked: `KeyKindsTest.anEnumKeyIsImported`, `anotherEntitysEnumKeyIsImported`; `anEnumKeyIsBoundAndReadAsItIsKept`, `anEnumKeyIsItsNameInADocument`; `AttributeValueConverterTest.anIdIsWrittenPastTheConverterAndAskedThroughIt`, with the mapping of Spring Data itself; `elasticore-behavior` `KindsTest.aKeyOfAnEnumeration`, `aMemberWithAKeyOfAnEnumeration`: such rows made, read,
  changed, found by the key and by the reference and deleted on H2, JPA and MyBatis, Java and Kotlin, layered and hexagonal.
- **When upgrading**, over JPA: a member of an aggregate and an entity with neither `@expose` nor `@service` did compile and run on Spring Boot 3, so a database can have rows with the constant's number as the key, `0` for `WOD`: in a
  number column where Hibernate made the table or the DDL is of a domain with `mapping: xml`, as text otherwise. The new code finds none of them. Every column that holds such a key has it too: a reference, a list of values, a subclass's table, an
  `@audited` table. Give them the codes before the new code runs. The statements are written for the project's databases and for both forms, and said in three places:
  - `elcoreMigrationCheck` lists the columns and the SQL under "A key that is an enumeration", for a project 2.x generated too. It does not read a Kotlin project: there the build says it.
  - The build that changes the class says the same, once: `A key that is an enumeration is kept by its code from this build on, and the rows made before have the constant's number - Topic.kind: remark.topic_kind, topic.kind`. It
    tells by the classes that are there; a project that keeps none of them in its tree is not told.
  - With `ddl { migration = 'flyway' }` the next migration has them among the changes to review, once: the two schemas are the same, so `schema-state.json` says `"enumKeys": "coded"` from then on. Where the state has a number column, the statements replace it, and the
    type is not changed on its own, which would leave the number in a text. `elcoreDdl --squash` leaves that
    migration alone.
  - An enumeration in a key of several fields had the code in Java with annotations, so nothing is said of it, and the number in Kotlin and with `mapping: xml`: there it is listed like the others.
  - On PostgreSQL, where a code is another constant's number (1, 2 and 3 are the usual ones), there is the form with a new column alone: that database looks at a key row by row, and refuses 0 as 1 while the row that had 1 still waits for its code
    (`duplicate key value violates unique constraint`).
  - Nothing to do: an enumeration without `@db`; an entity with a service, which did not compile; MyBatis and MongoDB.
  - Checked with rows made by 3.0.261221 and 3.1.0-rc5: a member, an entity without a service, references, a list, a joined subclass, an `@audited` entity, a code that is a number, a key of two fields; tables made by Hibernate and by the
    script, and by Hibernate with one start of the new code under `ddl-auto: update`, which makes the column a text and leaves the number in it; Java layered, ddd and hexagonal, Kotlin ddd, `mapping: xml`; Hibernate 6.4 and 6.6 on H2. After the statements the new application starts with `ddl-auto: validate`, reads every row and writes new ones.
    `EnumKeyUpgradeTest` runs both forms and the migration on H2; the pet store's `EnumKeyRowsCheck` runs them twice on H2, and in CI's `dbTest` on PostgreSQL, Oracle and SQL Server: codes that are a text, an `int`, a `long`, a `decimal` and a `boolean`,
    and those that are other constants' numbers. Rows 3.1.0-rc5 made with a `decimal` and a `boolean` code as the key, by Hibernate's tables and by the script's, were given their codes and read on H2.
- Checked on Hibernate too: such keys, by a text and by a number, alone, in a composite key, behind a reference and behind a relation in a key, stored, found and queried against the project DDL with `ddl-auto: validate`, on Hibernate 6.4, 6.5, 6.6 and 7.2, Java and Kotlin, layered and ddd,
  annotations and `mapping: xml`. `EnumKeyTypeTest`: a code of each type; several rows by their keys, in batches and by a constant in a query, on H2 as it is and with a dialect that loads by arrays as PostgreSQL's does. The pet store has two such entities (`Urgency`, by a
  text, and `Step`, by a number) and one that refers to both: `EnumKeyCheck` makes, reads, finds and deletes them on H2 and in CI's `dbTest` on PostgreSQL, Oracle and SQL Server.
- Files: `SourceCode.java`, `SpecFactory.java`, `JpaEntityBaseRules.java`, `JpaIdentityRules.java`, `KotlinIdentityFileRules.java`, `JpaSchemaReader.java`, `OrmMapping.java`, `MyBatisMapperRules.java`, `MyBatisQueries.java`, `MongoDocs.java`; `EnumKeyType.java` (the runtime libraries); for the rows
  `EnumKeys.java`, `EnumKeyCodes.java` (new), `Column.java`, `Schema.java`, `SchemaDiff.java`, `DdlRun.java`, `MigrationSquash.java`, `EnumSpec.java`, `RulesGenRunner.java`, `UpgradeSection.java`; migration guide (en and ko).
