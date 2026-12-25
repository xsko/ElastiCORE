### Bug Fixes (a key of an enumeration)

#### `level: Level @id` compiles
- What happened: the files that name a row by its key - the controller, the repository, and under ddd and hexagonal the use case, the ports and their
  adapter - named the enumeration and did not import it: `cannot find symbol class Level`. Java and Kotlin, JPA, MyBatis and MongoDB. A composite key with an
  enumeration in it too (JPA).
- So did, over MyBatis and MongoDB, the files of another entity that name it: the repository of one that points at such a row (`grade: Grade @ManyToOne`), the adapter of its aggregate's root, the repository of a member.
- Now each file that names it imports it. No other key changes a line.
- MyBatis: a key kept by its code (`@db(code)`) was written as the code and looked for as the constant's name, so no read, update or delete by it found the row, a search ended in a 500, and so did a write that named the row from another.
  Every column with a handler of its own is bound by one method and read by one now: the key in each `WHERE`, `IN` and `<id>`, that of a joined row, of a member and of a reference. The same holds for a key of money or of a quantity.
- The path takes the constant's name (`GET /api/shop/grade/HIGH`), as Spring MVC reads an enum, where the JSON has its code (`"H"`).
- Checked: `KeyKindsTest.anEnumKeyIsImported`, `anotherEntitysEnumKeyIsImported`; `anEnumKeyIsBoundAndReadAsItIsKept`; `elasticore-behavior` `KindsTest.aKeyOfAnEnumeration`, `aMemberWithAKeyOfAnEnumeration`: such rows made, read,
  changed, found by the key and by the reference and deleted on H2, JPA and MyBatis, Java and Kotlin, layered and hexagonal.
- Files: `SourceCode.java`, `SpecFactory.java`, `MyBatisMapperRules.java`, `MyBatisQueries.java`.
