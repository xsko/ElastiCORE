### Bug Fixes (ports and repositories - the DSL's words in `return:`)

#### `return: List<string>` compiles
- Why: a method's result was copied as it is written, and only a port knew `string` and `decimal` in it. `List<string>`, `List<long>`, `Page<string>`, `date` and `datetime` of a port, and every word but the primitives of a repository's
  method, `string` and `decimal` among them, came out as classes Java and Kotlin do not have.
- Now each word is the type a field of it has: `String`, `java.math.BigDecimal`, `java.time.LocalDate`, `java.time.LocalDateTime`, and a number in a list its class (`List<Long>`). `long`, `int` and `boolean` alone are as they
  were: a repository's primitives, a port's classes. A class of the project's is its own type.
- So are `text`, `longtext`, `clob`, `html` and `json` (`String`), `blob` (`byte[]`), `money` and `quantity` (the runtime's `Money` and `Quantity`): alone or in a list none of them compiled, in 3.1.0-rc5 as well.
- A port answers `money`, `quantity` and bytes: the runtime took these types for a DTO and failed (`NoSuchMethodException`).
- Over JPA a port's `String` read from a `CLOB` column is its text. It was the name of the driver's locator (`clob2: 'long'` on H2). Over MyBatis it was the text already.
- The 2.x generator reads the same files and has it too; nothing it wrote that compiled changes.
- Checked: `ResultWordsTest`, for a port and a repository, Java and Kotlin; the generated code compiled. `PortTablesTest` has each value type of the DSL guide, and `DbTransactionGatewayValueTest` reads them on H2; generated Java ports read each on H2 over JPA and MyBatis.
- Files: `AbstractModelLoader`, `PortModelLoader`, `RepositoryModelLoader`, `SqlPortGateway`.
