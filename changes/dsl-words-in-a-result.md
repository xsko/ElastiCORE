### Bug Fixes (ports and repositories - the DSL's words in `return:`)

#### `return: List<string>` compiles
- Why: a method's result was copied as it is written, and only a port knew `string` and `decimal` in it. `List<string>`, `List<long>`, `Page<string>`, `date` and `datetime` of a port, and every word but the primitives of a repository's
  method, `string` and `decimal` among them, came out as classes Java and Kotlin do not have.
- Now each word is the type a field of it has: `String`, `java.math.BigDecimal`, `java.time.LocalDate`, `java.time.LocalDateTime`, and a number in a list its class (`List<Long>`). `long`, `int` and `boolean` alone are as they
  were: a repository's primitives, a port's classes. A class of the project's is its own type.
- So are `text`, `longtext`, `clob`, `html` and `json` (`String`), `blob` (`byte[]`), `money` and `quantity` (the runtime's `Money` and `Quantity`): alone or in a list none of them compiled, in 3.1.0-rc5 as well.
- A port answers `money`, `quantity` and bytes: the runtime took these types for a DTO and failed (`NoSuchMethodException`).
- Over JPA a port's `String` read from a `CLOB` column is its text. It was the name of the driver's locator (`clob2: 'long'` on H2). Over MyBatis it was the text already.
- **A repository's native query over JPA answers them when it is called.** Spring Data makes no list of `LocalDate`, `LocalTime`, `LocalDateTime` or `byte[]` from what the driver answers, and no text from a `CLOB`: such a
  method failed (`ConverterNotFoundException`, `ClassCastException`), `return: List<LocalDate>` in 3.1.0-rc5 as well. An `Optional<text>` held the driver's locator, and one `timestamp` failed on Spring Boot 4.
  - The repository has the query as `<name>Values` now, and the declared method, a default one, answers its values as the declared type: in a list, a page, a slice or an `Optional`.
  - In Kotlin the declared method is of an interface beside the repository, `<Entity>RepositoryValues`, which the repository extends and Spring Data finds the class of by its name: Spring Data takes a function with a body in
    the repository itself for a query of its own.
  - The text of a `CLOB` takes `text` or `clob` in `return:`; `string` is read as it was. One date, plain numbers and JPQL are as they were.
- Over MyBatis a repository's `blob` was read as `Byte[]`: alone the call failed, and a list held arrays of the other class. Now it is `byte[]`. One alone is taken out of the statement `<name>Rows`, since MyBatis
  reads a method that answers an array as one of many rows; in Kotlin an extension function of the repository answers it.
- **When upgrading**: a repository with such a result gets the second method, and is called as before. In Kotlin over MyBatis a call of a query with one `blob` imports the function (`import ...PaperRepository`'s package, `.<name>`) where it stands in another package.
- The 2.x generator reads the same files and has it too; nothing it wrote that compiled changes.
- Checked: `elasticore-behavior` `NativeQueryTest` calls a repository for each; `ResultWordsTest`, for a port and a repository, Java and Kotlin; the generated code compiled. `PortTablesTest` has each value type of the DSL guide, and `DbTransactionGatewayValueTest` reads them on H2; generated Java ports read each on H2 over JPA and MyBatis.
- Files: `AbstractModelLoader`, `PortModelLoader`, `RepositoryModelLoader`, `SqlPortGateway`, `PortRows`, `RepositoryBaseRules`, `MyBatisQueries`, `MyBatisMapperRules`.
