### Bug Fixes (JPA in Kotlin - a domain with many searched fields)

#### A domain of more than some 540 search conditions compiles
- What happened: kotlinc ended with `MethodTooLargeException: Method too large: ShopMapper.$deserializeLambda$`. As with javac, the way back of every `Specification` of the mapper is written into one method, which may have 64 KB: some 120 bytes for each,
  so that it ends at about 540 conditions, or at 500 where each keeps two values (`@search(between)`). Each search has one condition for each searched field and one it begins with; the key is a searched field too. Layered, ddd and hexagonal.
- Now, where a domain has more than 500 of them, the conditions of each search DTO are in a private object of the mapper, `OrderSrchDTOToSpec`, and `toSpec(searchDTO, spec)` calls it, as the Java mapper has it from 301 on. What calls the mapper does not
  change. The mapper of a domain with 500 or fewer is written as before.
- When upgrading: a Kotlin mapper over JPA with 501 to some 540 conditions compiled, and is written in that form now. What you wrote into such a `toSpec` by hand stands in the object after the merge, or is reported as a conflict.
- Checked: `FieldKindsTest.moreConditionsThanOneKotlinClassHolds`; `elasticore-behavior` has a domain of 572 conditions, compiled and searched over HTTP in Java and in Kotlin, layered and hexagonal (`ManySearchesTest`).
- Files: `KotlinMapperSpecShellRules.java`, `MapperSpecShellRules.java`, `RulesGenRunner.java`.
