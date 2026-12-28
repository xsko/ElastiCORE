### Bug Fixes (Kotlin entities over JPA)

#### A lazy reference in Kotlin is read when it is asked for, as in Java
- Why: Hibernate reads a lazy reference through a class it makes below the entity's, for which the class and its getters have to be open. The generated entities left that to the all-open
  plugin. Under ddd and hexagonal a reference was a `final var` with a `private set` even so: one of them, and Hibernate made no proxy of the class (`HHH000305` in the log) and read each
  reference to its rows at once, with a statement for each. In a build without the all-open plugin that was so for every entity, layered too, and nothing was logged.
- Now the code says it: `open class`, `open var`, `open fun`, and `protected set` where the setter was private. The build needs no plugin for it. A value object stays as it was, and so does the code of MyBatis and
  MongoDB.
- Statements for a page of 20 rows, the same on 3.1.0-rc5 and on main before this, and now those of the Java code (Hibernate 6.6 and 7.2, H2):

  | ddd and hexagonal | Kotlin before | without all-open | Java, and Kotlin now |
  |---|---|---|---|
  | rows that refer to another, which the answer leaves out | 22 | 42 | 2 |
  | rows with members that refer to another | 42 | 62 | 22 |
  | rows that refer to an aggregate with members, left out | 2 (22 with Kotlin 2.2) | 22 | 2 |
  | rows with a reference that has one itself, in the answer | 22 | 42 | 22 |

  In layered a reference is read with its row, unless the field says otherwise: 22 in each case, before and after, Java and Kotlin. With `@fetch(LAZY)` on it the numbers are those of the table; Kotlin with the all-open plugin
  had Java's before, and without it the word made it worse (42, 62, 22 and 42).
- **On regeneration** each Kotlin JPA entity the build wrote whole changes by these words, in whatever layout a formatter has put it.
- **A class with code of the developer's in it, or in a class it extends, stays as 3.1.0-rc5 wrote it**, with its base and its `final` references: a reference to it is read at once, which is more
  statements and the same answers. With a proxy in front of the row some code answers otherwise (a property that is not open, a comparison of classes, an `init` that names a member, a default value
  worked out on the reference), and the build does not judge it. A note once a build names these classes, which `-Pstrict` does not count: `Kotlin entities with code of yours in them, or in a class they extend, are left as
  they were, without open: Card, Tag. A reference to one is loaded at once and not on first use: more statements, the same answers.` The rule guide says how to open one, and lists what to look for before.
  - The developer's `open class Card` counts once a build has left the class without it. One that said `open` before had no proxy, as its base was final, and gets none by the upgrade either: the note says to
    take the word off, build once and write it again. `.elasticore/generated-base.zip` keeps the names of the classes that were left. With `elasticore.merge=false` the word is not read.
  - Two domains may each have a `Card`: they are told apart by the full names of the classes, which the note gives for them.
  - A class that says `open`, as the build writes a new one, keeps it whatever the developer writes into it. A second line of the note names those that hold code now.
  - Where the build has the all-open plugin, which opens the developer's class itself, an abstract entity above it stays as it was too: its final getters kept the proxy away. The Gradle and the Maven plugin
    tell the generator whose classes the all-open plugin opens in the build (`elasticore.kotlin.allOpen`, `none` where it opens none).
  - A class that plugin opened whole before (in layered, and in ddd one without a reference or a list) had its proxy in 3.1.0-rc5 and has it now: its files are as they were too, and it is not named.
- An entity with rows that others extend, in the model or by a class of the developer's in the project, keeps its properties as they were, and references to it are read at once as before: `loan.pay is CardPay` is true of the row
  and false of a proxy. In Java it is false.
- When upgrading: code of your own that reads a reference after its transaction got the row by accident, and meets a `LazyInitializationException` now, also where it only prints it. The migration guide ("Smaller changes") says how to find it.
- The generated entities have no `equals`, `hashCode` or `toString`. In one transaction a reference and its row are one object, by a find or by a query, before the reference is read and after: the same in 3.1.0-rc5, now, and in Java. (Of an
  entity that refers to no other, a build with all-open made proxies before: an `equals` by class was wrong there, and stays so until it is changed.)
- The aggregate class can assign a reference and a list, as the setters are protected: the rule guide says what is stored then and what is not.
- Checked: one model in Java and Kotlin, with the all-open plugin and without, layered, ddd and hexagonal, over HTTP on H2 with `open-in-view: false`: the same answers, the statements above, and a proxy of every entity that no other extends.
  Applications of 3.1.0-rc5 with code of the developer's in 137 forms, each in an aggregate of its own, asked over a reference and beside its row before this version generated into them and after, in ddd with the all-open
  plugin and without, up to 27 of the forms also in layered and hexagonal, below an abstract entity, with Spring Boot 4, and in a class that said `open` already: the same answers, the files of each class as they were, and a second build that writes
  nothing. An aggregate without code beside them, in another layout too, has a proxy. With `open class` written after that build the classes have one too, and the forms the rule guide lists answer as it says.
  `mapping: xml` and a `JOINED` hierarchy without the all-open plugin.
  `KotlinOwnCodeTest`, `KotlinOpenTest`, `GeneratedMergeTest`, `ElastiCorePluginTest`, `GeneratorMojoTest`; `elasticore-template-kt` has no all-open plugin any more (`LazyReferencesTest`).
- Files: `KotlinOpen`, `KotlinOwnCode`, `KotlinSource`, `ClosedEntities` (new), `GeneratedCache`, `KotlinEntityFileRules`, `DddBehaviorRules`, `DddCollectionRules`, `DddReferenceRules`, `RulesGenRunner`, `BuildSettings`, `ElastiCorePlugin`, `ElasticoreMojo`; rule, env and migration guides (en, ko).
