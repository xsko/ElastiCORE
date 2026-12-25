### Bug Fixes (names - an enumeration of Java and the members its class has)

#### An enumeration read by a field called `type` compiles, and a name its class has already stops the build
- What happened: with `type: string(5) @code` the generated `fromType(String type)` declared `for (Phase type : Phase.values())`, a second variable `type`, and javac refused the class. A constant called as a field of its own enumeration,
  a field called `declaringClass`, a field called as the enumeration itself, a field `allEnumInfo` the code is read from and, with Spring Boot 4, a constant or a field `JsonCreator` in an enumeration read from JSON did not compile either;
  the build ended with 0.
- Now the loop's variable is `each` where the field is called `type`: `for (Phase each : Phase.values())`. The others stop the build with the file and the line, and the message says what is in the way:
  `src/main/resources/blueprint/shop/model/loan.yml:14: [shop] enum Phase.code: it has a field code, and no constant can be called that - give it another name`,
  `[shop] Phase.declaringClass: its class has a getDeclaringClass() of its own, and no field can be called that - give it another name`.
- A name is refused only where it does not compile: `JsonCreator` is free with Spring Boot 3 and in an enumeration nothing is read from JSON with, `allEnumInfo` where the code is read from another field.
- 2.x and its compatible output are as they were. Kotlin is not part of this change: there `type` as the field a code is read from, and names of nested classes and types (`Companion`, `String`), still do not compile.
- When upgrading: nothing. Each of these names was generated and compiled with 3.1.0-rc5, Java with Spring Boot 3 and 4: none compiled. The class of an enumeration is the same text for JPA, MyBatis and MongoDB.
- Checked: `EnumerationMembersTest` reads every name off a generated enumeration (some 95 with Spring Boot 3, 77 with 4) and compiles each as a constant, as a field and as the field the code is read from: it compiles, or it is refused and does not.
  `FieldKindsTest.aNameTheClassOfAnEnumerationHas` checks the messages.
- Files: `LanguageWords.java`, `RulesGenRunner.java`, `EnumBaseRules.java`; DSL guide 10.3 (en and ko).
