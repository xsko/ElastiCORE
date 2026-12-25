### Bug Fixes (JPA in Java - a domain with many searched fields)

#### A domain of some 40 entities with ten searched fields each compiles
- What happened: `code too large` at the mapper's class. A `Specification` is `Serializable`, and javac writes the way back of every such lambda of a class into one method, which may have 64 KB. The mapper of a domain
  holds a lambda for each searched field of each of its entities: 360 of them compiled, 480 did not. Java over JPA, each architecture, Spring Boot 3 and 4. MyBatis and MongoDB were not affected. Kotlin over JPA has such an end too, further on, and is written this way from the same 301 on: its own entry.
- Now, where a domain has more than 300 of them, the conditions of each search DTO are in a private class of the mapper, `OrderSrchDTOToSpec`, and `toSpec(searchDTO, sp)` calls it. What calls the mapper does not change, nor
  does the mapper of a domain with fewer.
- When upgrading: the mapper of a Java domain over JPA with 301 conditions and more, which compiled up to some 400, is written in that form. The code 2.x generates does not change.
- Checked: `FieldKindsTest.moreConditionsThanOneClassHolds`; 40 and 60 entities of ten searched fields generated and compiled.
- Files: `MapperSpecShellRules.java`, `RulesGenRunner.java`.
