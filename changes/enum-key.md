### Bug Fixes (a key of an enumeration)

#### `level: Level @id` compiles
- What happened: the files that name a row by its key - the controller, the repository, and under ddd and hexagonal the use case, the ports and their
  adapter - named the enumeration and did not import it: `cannot find symbol class Level`. Java and Kotlin, JPA, MyBatis and MongoDB. A composite key with an
  enumeration in it too (JPA).
- So did, over MyBatis and MongoDB, the files of another entity that name it: the repository of one that points at such a row (`grade: Grade @ManyToOne`), the adapter of its aggregate's root, the repository of a member.
- Now each file that names it imports it. No other key changes a line.
- JPA: the column of a key has the enumeration's code (`GLD` of `@db(code)`), as any other column of it. JPA applies no converter to an `@Id`: Hibernate 6 took the constant's number there, so an application on the project DDL did not start
  (`wrong column type encountered in column [metal]; found [character varying], but expecting [tinyint]`), and Hibernate 7 did not start in Kotlin. The key says `@Type(EnumKeyType.class)` now, a class of the runtime library that applies the enumeration's own converter, in the entity
  and in the key class of a composite key. An enumeration without `@db` is kept by its number, in the DDL as in Hibernate, as in any other column. With `mapping: xml` such a key keeps its annotations on the field, which the build says: `orm.xml` has no converter for an `<id>`.
- MyBatis: a key kept by its code (`@db(code)`) was written as the code and looked for as the constant's name, so no read, update or delete by it found the row, a search ended in a 500, and so did a write that named the row from another.
  Every column with a handler of its own is bound by one method and read by one now: the key in each `WHERE`, `IN` and `<id>`, that of a joined row, of a member and of a reference. The same holds for a key of money or of a quantity.
- The path takes the constant's name (`GET /api/shop/grade/HIGH`), as Spring MVC reads an enum, where the JSON has its code (`"H"`).
- Checked: `KeyKindsTest.anEnumKeyIsImported`, `anotherEntitysEnumKeyIsImported`; `anEnumKeyIsBoundAndReadAsItIsKept`; `elasticore-behavior` `KindsTest.aKeyOfAnEnumeration`, `aMemberWithAKeyOfAnEnumeration`: such rows made, read,
  changed, found by the key and by the reference and deleted on H2, JPA and MyBatis, Java and Kotlin, layered and hexagonal.
- When upgrading: nothing. No project with such a key compiled, so no database has rows of one.
- Checked on Hibernate too: such keys, by a text and by a number, alone, in a composite key, behind a reference and behind a relation in a key, stored, found and queried against the project DDL with `ddl-auto: validate`, on Hibernate 6.4, 6.5, 6.6 and 7.2, Java and Kotlin, layered and ddd,
  annotations and `mapping: xml`.
- Files: `SourceCode.java`, `SpecFactory.java`, `JpaEntityBaseRules.java`, `JpaIdentityRules.java`, `KotlinIdentityFileRules.java`, `JpaSchemaReader.java`, `OrmMapping.java`, `MyBatisMapperRules.java`, `MyBatisQueries.java`; `EnumKeyType.java` (the runtime libraries).
