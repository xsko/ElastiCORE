### Bug Fixes (JPA in Kotlin - a domain with many searched fields)

#### A domain of more than some 540 search conditions compiles
- What happened: kotlinc ended with `MethodTooLargeException: Method too large: ShopMapper.$deserializeLambda$`. As with javac, the way back of every `Specification` of the mapper is written into one method, which may have 64 KB: some 120 bytes for each,
  so that it ends at about 540 conditions, and earlier with ranges (`@search(between)`), which are three each and keep two values. Each search has one condition for each searched field and one it begins with; the key is a searched field too. Layered, ddd and hexagonal.
- Now, where a domain has more than 300 of them, the conditions of each search DTO are in a private object of the mapper, `OrderSrchDTOToSpec`, and `toSpec(searchDTO, spec)` calls it: the number the Java mapper has, well below the end of either compiler.
  What calls the mapper does not change. The mapper of a domain with 300 or fewer is written as before.
- When upgrading: a Kotlin mapper over JPA with 301 to some 540 conditions compiled with 3.1.0-rc5, and is written in that form now. An edit of yours in one of its `toSpec` is marked as a conflict in the file, and the build asks you to resolve it.
- Checked: `FieldKindsTest.moreConditionsThanOneKotlinClassHolds`; `elasticore-behavior` has a domain of 572 conditions and one of exactly 300, all of them ranges, compiled and searched over HTTP in Java and in Kotlin, layered and hexagonal (`ManySearchesTest`).
  A Kotlin build names no generation, and a layered one was not taken for 3.0 code here; it is now, everywhere the generator asks: `KotlinWithoutAGenerationTest` compares its files with those of `output = 'v3'`, in each store and architecture.
- Files: `KotlinMapperSpecShellRules.java`, `MapperSpecShellRules.java`, `RulesGenRunner.java`.
