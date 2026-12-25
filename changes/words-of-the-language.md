### Bug Fixes (names - a word of Java or Kotlin in the model)

#### A name that is a word of the language stops the build and says where
- What happened: `long: int`, `default: boolean` or a move `return: LENT -> BACK` in Java, `object: string` or `in: string` in Kotlin were written as they are. The build ended with 0 and the code did not
  compile; under ddd and hexagonal the DDL step printed the parser's stack trace instead.
- Now the build stops at each of them, with the file and the line:
  `src/main/resources/blueprint/shop/model/loan.yml:14: [shop] Loan states.state.return: return is a word of Java, and no command can be called that - give it another name`. For a field of an entity it adds
  `; @column(long) keeps the name of its column`.
- What is checked: the fields of entities, value objects, enumerations and declared DTOs, the constants of an enumeration, the moves of `states:`, `commands:` and their parameters, the methods of
  `@factory(...)`, the methods and parameters of ports and repositories, the names of entities, DTOs, enumerations and ports, and in Java the parts of a namespace (Kotlin's are written in backticks). Not a proto port.
- Only what does not compile is refused: the 54 reserved words in Java, the 28 of Kotlin and `_`. The other language's words are free, and so are the words read by their place alone (`record`, `value`, `sealed`,
  `open`); `var`, `yield`, `record`, `sealed` and `permits` name no Java class. The code 2.x generates and its compatible output do not check.
- Nor is a name refused that nothing is written for: the moves and commands of an entity whose commands the build says it does not write, a namespace without a class, a field a DTO takes out (`default: --`).
- When upgrading: nothing. The code of such a model did not compile.
- Checked: each of 113 words in each of these places generated and compiled without the check, Java and Kotlin, and refused or taken with it; `FieldKindsTest.aWordOfTheLanguage`, `aWordOfTheLanguageAnywhere`, `aWordNothingIsWrittenOf`.
- Files: `LanguageWords.java`, `RulesGenRunner.java`; DSL guide 10.3 (en and ko).
