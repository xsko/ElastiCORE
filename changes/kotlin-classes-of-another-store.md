### Bug Fixes (Kotlin - entities over MongoDB and MyBatis)

#### MongoDB: an entity that extends one with no collection of its own compiles
- What happened: `Gift: @extend(Card)`, where `Card` has neither `@expose`, `@service` nor `@repository`, wrote `class Card`, which is final in Kotlin: `this type is final, so it cannot be inherited from`. Layered, ddd and hexagonal.
  The all-open plugin the env guide asks for opens the classes with `@Document`, and `Card` has none. Java, and a parent with a collection, compiled.
- Now it is `open class Card`, also where `Card` is the behaviour class of `CardBase`. The classes with `@Document` are as they were.
- When upgrading: 3.1.0-rc5 did not compile such a pair either.

#### Layered, MyBatis and MongoDB: a `@jpa:` line leaves no import behind
- What happened: `Card: @expose @jpa:DynamicUpdate` had the annotation taken off the class, as neither store reads it, and kept `import jakarta.persistence.*` and `import org.hibernate.annotations.*`, packages such a project does not have:
  `unresolved reference: annotations`. Java, ddd and hexagonal wrote neither.
- Now the class imports neither. Over JPA it imports both, as before.
- When upgrading: 3.1.0-rc5 did not compile it either, unless the project has Hibernate and the JPA API for something else. There the class loses the two imports, which nothing generated in it uses.
- Checked: `ExtendedRootTest.aParentThatIsNoDocument`, `aJpaLineInAnotherStore`; 14 pairs of parent and child over MongoDB compiled in the three architectures.
- Files: `KotlinEntityFileRules.java`, `DddBehaviorRules.java`, `MongoDocs.java`, `JpaEntityAnnotationRules.java`.
