### Bug Fixes (names - a field called as the generated code calls something of its own)

#### A field may be called `q`, `root`, `org` or `pageSize`
- Why: a search DTO field called `q`, `r`, `c`, `sp` or `searchDTO` did not compile (`variable q is already defined`), nor one called `root`, `query` or `join` beside a searched list, nor a field called `p` in
  the Q class. A field with the first word of a package - `org`, `com`, `io`, `java` - hid the package: `java.util.Arrays` in the Java search DTO, and in Kotlin the Q object, a value object's `hashCode`
  and the checks of an entity. Over MyBatis a finder with a parameter called `or`, `and`, `not` or `gt` for a list or a LIKE ended in a `BuilderException`: OGNL reads it as an operator.
- Now the generated name steps aside: the value searched for is `q_`, the member of the Q type `p_`, and in a MyBatis statement `_parameter['or']`. A file whose field hides a package imports what it named by
  that package. A model without such names generates what it did.
- A field an entity has and a search request has too - `pageSize`, `pageNumber`, `sortCode`, `sortColumn`, `sortAscending`, `sort`, `maxPageSize`, `pageable` - gave a search DTO that did not compile. It is now left
  out of the search `@expose` derives, with a warning; written with a `@search`, it stops the build. Another name searches it: `sheetSize: int @ref(pageSize) @search(eq)`.

#### Kotlin, layered JPA: `@cascade` on a list compiles
- Why: `lines: List<Line> @OneToMany(mappedBy="order") @cascade` was `cascade = [CascadeType.ALL, orphanRemoval = true]`.
- Now `cascade = [CascadeType.ALL], orphanRemoval = true`.
- Checked: `GeneratedNamesTest`, `HiddenPackagesTest`; about 175 names - every one the generated code uses for a variable, a parameter or a member, and the first words of packages - as fields of an entity, a value object, a
  member, a relation, a command, an event and a factory, compiled over JPA, MyBatis and MongoDB, Java and Kotlin, layered and hexagonal; `elasticore-behavior` `ValueObjectPartsTest` searches by seventeen of them in
  every combination.
- Files: `MapperSpecRules`, `QBaseRules`, `KotlinQRules`, `RuleText`, `HiddenPackages` (new), `SourceCode`, `MyBatisQueries`, `SpecFactory`,
  `JpaEntityBaseRules`
