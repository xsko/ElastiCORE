### Bug Fixes (names - a field called as the first part of a package)

#### Java: a field called `io`, `java`, `lombok` or as the first part of the project's package compiles
- What happened: the generated code names some classes in full, `io.elasticore.springboot3.validation.Label.of(...)`. Where a variable called `io` is in reach, Java reads that as a member of the variable, and the class does not compile
  (`cannot find symbol`). A key `io: long @id` stopped the service of its entity (its methods take the key as a parameter) and, under ddd and hexagonal, the entity's class; a field `java` stopped its search DTO
  (`java.util.Collections.unmodifiableSet`), a field `lombok` the entity's class (`lombok.AccessLevel.NONE`). The build of the generator ended with 0.
- Now a file that has such a variable imports the class instead: `import io.elasticore.springboot3.validation.Label;` and `Label.of(...)`. The field, its getter, the JSON, the path and the column keep the model's name. But for the case named below it holds for a name
  and a package of any kind, the project's own among them (`org` in `org.acme.shop`), wherever the field stands: a key, a value, a state, a reference, a member, a value object, a DTO, an enumeration, a parameter of a port or of a repository.
- Files without such a variable are written as before, and so is the code 2.x generates and its compatible output.
- A model with a type called as the class such a file would import (an entity `Html`, `Bidx` or `FixedAtCreation` beside a field `io`, `Safelist` beside a field `org`) still does not compile where the file needs both: Java imports no class under
  another name. The build says so with a DSL warning that names the file, the field and the type.
- In Kotlin such a file imports the class too, under another name where its own is taken (`import ...Label as Label_`).
- When upgrading: a class that reads such a name may import what it wrote in full before; what it does is the same. A model without such a name is written as before. Run on 3.1.0-rc5: a key called `io` or `java` over JPA, in layered and
  hexagonal, and a field `java` that is searched did not compile. The other names were not run on it.
- Checked: the three names `io`, `java` and `lombok` in every place (about 30 entities each) generated and compiled over JPA, MyBatis and MongoDB in layered, ddd and hexagonal, over JPA in hexagonal on Spring Boot 4 too; `org`, `com`,
  `jakarta`, `javax` and the parts of the project's own package in three of these. `HiddenPackagesTest` reads the first parts off the generated code and gives a field each of them. `PackageNamesTest` of `elasticore-behavior` creates,
  reads, searches, sorts, changes and deletes rows with a key called `io` and one called `java`, over JPA, MyBatis and MongoDB in layered and hexagonal, in Java and Kotlin. A project in the package `org.acme.shop` with a key, a field and
  a reference called `org` created, read, searched, sorted and changed its rows over HTTP, over JPA and MyBatis in the three architectures. MongoDB was compiled and not run.
- Files: `HiddenPackages.java`, `RulesGenRunner.java`; `elasticore-behavior` (`blueprint-package-names`).
