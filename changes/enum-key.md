### Bug Fixes (a key of an enumeration)

#### `level: Level @id` compiles
- What happened: the files that name a row by its key - the controller, the repository, and under ddd and hexagonal the use case, the ports and their
  adapter - named the enumeration and did not import it: `cannot find symbol class Level`. Java and Kotlin, JPA, MyBatis and MongoDB. A composite key with an
  enumeration in it too (JPA).
- So did, over MyBatis and MongoDB, the files of another entity that name it: the repository of one that points at such a row (`grade: Grade @ManyToOne`), the adapter of its aggregate's root, the repository of a member.
- Now each file that names it imports it. No other key changes a line.
- The path takes the constant's name (`GET /api/shop/grade/HIGH`), as Spring MVC reads an enum, where the JSON has its code (`"H"`).
- Checked: `KeyKindsTest.anEnumKeyIsImported`, `anotherEntitysEnumKeyIsImported`; a row with such a key, a member and a reference to it made, changed, found and deleted on H2 over JPA.
- Files: `SourceCode.java`, `SpecFactory.java`.
