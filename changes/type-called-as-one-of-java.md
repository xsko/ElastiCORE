### Bug Fixes (3.0 Java code - names of types)

#### An entity called `Currency`, `Record`, `Locale` or `Module` compiles
- Why: the generated classes import the model's package by its wildcard. A type of `java.lang` came before the model's
  own, and one of `java.util` beside it was ambiguous: `Record`, `Module`, `Process`, `Number`, `Character`, `System`,
  `Currency`, `Locale`, `Calendar`, `Date`, `Timer`, `Set`, `UUID`, `Iterator`, `Arrays` as the name of an entity did
  not compile, in any store and architecture.
- After: such a class imports the model's type by its name. The repository helper, which means Java's `Class` and
  `Number`, imports those.
- Existing projects: a class of a model without such a name is what it was. The 2.x-compatible output and Kotlin are not
  touched.

#### A name the generated code needs itself is said
- Why: an entity with a repository called `Page`, `List`, `Function`, `Optional`, `Sort` or as another type the code uses
  did not compile, and one called `Return`, `Case`, `Package`, `Default` or `Import` did not either, as the code calls
  its repository `return`. Nothing said why.
- After: a DSL warning for the first, with the line of the entity. The second stops the build there. An entity without a
  repository may have any of these names, as before.
- Checked: `GeneratedNamesTest`; 97 names of an entity generated and compiled, in
  `layered` and `ddd` over JPA and MyBatis, 25 of them over MongoDB.
- Files: `JavaNames` (new), `SourceCode`, `LanguageWords`, `RulesGenRunner`; the DSL guide (en, ko).

#### A word of `@search` that is no condition is said over MyBatis and MongoDB too
- Why: `title: string @search(likes)` searches by equality in every store, and only JPA said so.
- After: the same DSL warning in each.
- Checked: `GeneratedNamesTest`.
- Files: `MapperSpecRules`, `MyBatisSearchRules`.
