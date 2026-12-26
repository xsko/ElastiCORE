### Bug Fixes (3.0 code - an enumeration whose code is no text)

#### `code: int`, `long`, `decimal` and `boolean` compile and work
- Why: `@json(code)` on a number wrote `gen.writeString(value.getCode())`, which does not compile; a `long` constant had no `L`, a `decimal` one was a `double`; and with `@json` and no `@db` the class of
  a text code did not compile either on Spring Boot 3, for want of an import. Such a project did not build, but for a number with `@db` alone, and in Kotlin on Spring Boot 4.
- Now a code of each type is itself in the constant, in the JSON (`"speed": 20`, not `"20"`), in the look-up, the JPA column, the TypeScript client and `GET /schema/info`. A number sent as text is read; a code nobody
  has is a 400 that names the field.
- Such an enumeration is a key too (`speed: Speed @id`): over JPA and MyBatis the key's column and every column that refers to it have the code; over MongoDB the `_id` is the constant's name, as with a text code. The
  path takes the name, `GET /shop/toll/FAST`.
- **What cannot be a code stops the build** with the file and the line: a word, a fraction or a number too large for its field, a value left out, `Y` for a boolean (a text: `string(1)`), and a code that is a date or a list.
  Those did not compile.
- **A decimal code is kept whole.** `code: decimal(9,4)` gives the JPA column four digits behind the point. It was Hibernate's `numeric(38,2)`, which rounds `2.2525` to `2.25`: the create answered 200, and every read of
  the row 500. Where a code has more digits than its field (a `decimal` without digits has two behind the point), the field is taken as the type every code of the enumeration fits, in every output alike, and the build
  names it with the file and the line: `value '0.0125' has 4 digits behind the point, and the field keeps 2. It is taken as decimal(9,4), which every code fits: write code: decimal(9,4)`. The model with that type gives the same files.
  Over JPA it also says where that is more than 38 digits, which no column of Oracle and SQL Server has.
  The message is a DSL warning where 3.1.0-rc5 did not keep the code (more than two digits behind the point over JPA, any decimal code over MyBatis), and a notice, which `-Pstrict` does not count, where it did.
- **A code written as Java with a comma in it**, `ONE: java.math.BigDecimal.valueOf(125, 4), one`, is one value. The line was cut at the comma, and the enumeration did not compile. One whose bracket is not closed stops
  the build with the file and the line. In a text a comma still ends the value.
  Over JPA a code the build cannot work out (`BigDecimal.valueOf(Math.max(1, 125), 4)`) is named in a notice, since its digits do not count for the column: one with more of them is stored rounded, and its row is not read.
- **Two constants of one code** (`ONE: 1`, `TWO: 1`, also `1.5` and `1.50`, or the text `AAA` twice) are a DSL warning now: a `TWO` is read back as `ONE`, and was before.
- **`null` as the code of a number or a boolean**: in Java a DSL warning, since a row of such a constant has no value. The look-up passes over it; until now a row with a constant
  behind it in the list was answered 500 over JPA, and could not be written over MyBatis. In Kotlin it stops the build, where it did not compile.
- **When upgrading**, a project that compiled:
  - over MyBatis the column of a code of any type stays the `VARCHAR(50)` it was, and there is no migration: the code is written, compared and read as text (`20`, `0.0125`, `true`). Until now it was bound as a number, which
    PostgreSQL does not compare with a text. A column you made a number yourself works as before, and takes a null on PostgreSQL too. Rows of 3.1.0-rc5 with a number code were read and found by the new code on H2.
  - a decimal code, which compiled as `new java.math.BigDecimal("2.2525")` alone: with two digits the rows are read as before. With more, over JPA, those rows were stored rounded, also with `code: decimal(9,4)`,
    and never read. Now they are written whole once the column has the digits. Change it (`ALTER TABLE item ALTER COLUMN rate SET DATA TYPE DECIMAL(9,4);`, which a Flyway migration has commented out, for
    review) and the rows (`UPDATE item SET rate = 2.2525 WHERE rate = 2.25;`): "Rows with a rounded decimal code" in the migration guide. Where two codes were rounded to one, the rows do not say which it was.
  - over JPA a field that says fewer digits than its code, which that column kept all the same (`decimal(9,1)` with `2.25`, `decimal(5,2)` with `123456.00`, written as above), builds and works as before, with the notice. A new
    database gets `DECIMAL(10,2)`; in one that is there the column may stay `DECIMAL(38,2)`: its rows are read and found, and new ones stored. A Flyway migration has the narrower type commented out, for review.
  - over MyBatis there are no rows with a decimal or a boolean code: 3.1.0-rc5 answered 500 to every write of one, and rolled it back.
  - over JPA a key whose code is a decimal or a boolean had the constant's number, as one with a text code: the build gives the statements for it (see "A key that is an enumeration" in the migration guide). Those for a
    boolean are to be run once only, which they say.
  - the TypeScript client of a number code: `Speed.SLOW` is `10`, where it was `"10"` and equal to nothing the server sent.
- The 2.x generator and the 2.x-compatible output are as they were.
- Checked: `EnumCodeTypesTest`, `EnumCodesTest`, `EnumKeyTypeTest` (a key with a code of each type, in Hibernate), `EnumKeyUpgradeTest` (the statements, run on H2); `elasticore-behavior` `EnumCodeTest` and `AnyDigitsTest`. Rows of 3.1.0-rc5
  over JPA, of each kind above, were opened by the new code on H2 and PostgreSQL. Applications with each type of code, named by `@db`, `@json`, both, neither and another field, run on H2 over JPA and MyBatis, in Java
  and Kotlin, on Spring Boot 3 and 4; over MongoDB they were compiled, and a decimal code was written to a document and read from it without a server.
- Files: `EnumValues` (new), `EnumBaseRules`, `KotlinEnumRules`, `TypeScriptEnumRules`, `RulesGenRunner`, `JpaEntityBaseRules`, `ConvertedEnumTypeHandler`; DSL and migration guides.
