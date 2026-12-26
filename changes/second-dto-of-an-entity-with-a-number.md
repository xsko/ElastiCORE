### Bug Fixes (names - the mapper's list methods of a second DTO)

#### An entity called as another with a number, `Item` and `Item2`, compiles where the first has two DTOs
- What happened: the list method of an entity's second DTO has a number, `toItem2List(List<ItemBriefDTO>)`, and the first one of an entity `Item2` is `toItem2List(List<Item2DTO>)`. The compiler takes them for one method
  (`name clash: ... have the same erasure`) and the mapper of the domain did not compile. `Address` and `Address2`, `Plan1` and `Plan12` are the same. The build of the generator ended with 0.
- Now the number passes over a method another entity has: the second DTO of `Item` has `toItem3List`, its third `toItem4List`. `toItem2List` is that of `Item2`. In the 3.0 code and in the code 2.x generates.
- When upgrading: nothing. A mapper that compiled has the methods it had; one with the two names did not compile in 2.x and in 3.1.0-rc5.
- Not run: Kotlin, which numbers by the same rule.
- Checked: `MapperListNamesTest` reads every method off the mappers of `Item`/`Item2` and `Plan1`/`Plan12` with several DTOs each, over JPA, MyBatis and MongoDB in layered, ddd and hexagonal and in the 2.x output, and finds none twice;
  compiled over JPA and MyBatis in the three architectures.
- Files: `RulesGenRunner.java`, `MapperSrcPublisher.java`.
