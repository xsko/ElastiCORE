# Behaviour tests: one model, one set of requests, every combination

What the DSL promises does not depend on where it is generated: an `@owner` row is its owner's over JPA, MyBatis and
MongoDB, in Java and Kotlin, layered and hexagonal. The other samples each have a model and tests of their own, so a
promise kept in one and broken in another went unseen. Here every combination runs the same tests.

```
blueprint/          the model, with @mode@ for the store
blueprint-one-row/  one row held by a to-one relation, which layered MyBatis refuses: not in that combination
blueprint-joined-row/  such a row joined on a field no request writes: ddd and hexagonal, JPA and MyBatis
blueprint-joined-owner/  a relation joined on the owner's field, or on the row's own key: JPA and MyBatis
blueprint-closed-relation/  a relation only the behaviour class changes: ddd and hexagonal
blueprint-encrypt/  encrypted columns, which MongoDB refuses: not in its combinations
blueprint-nested-values/  a value object inside a value object, one that refers to a row and a list of them, which MyBatis
                    refuses: not in its combinations
blueprint-value-lists/    a list of an enumeration, which MyBatis refuses: not in its combinations
blueprint-value-reference/  a value object with @dto that refers to a row: not over MyBatis, and in Java layered alone
blueprint-value-unstored/   a value object that takes from an @abstract class what MyBatis has no column for: over MyBatis
blueprint-hierarchies/    entities that extend one another, each with rows, which is JPA's: in its combinations alone
blueprint-many-searches/  a domain with more searched fields than one class can hold the conditions of, and one at the limit: JPA alone
blueprint-fetched-sorts/  relations a search fetches, and sorts by others: JPA
blueprint-native-query/  a query in SQL, which MongoDB does not run, and two domains' ports of one name: not in its combinations
blueprint-hidden-rows/  a row filter in SQL, an entity's own and its parent's: not in MongoDB's combinations
blueprint-hidden-values/  a value object that refers to a row such a filter hides: layered JPA
blueprint-hidden-whole-values/  the same where the API holds the value itself: ddd and hexagonal over JPA
blueprint-native-page/  a page of what SQL finds, which MyBatis refuses too: in JPA's combinations only
blueprint-inheritance/  an entity that extends one with rows of its own, and a relation in a composite key: JPA alone
blueprint-package-names/  fields called as the first part of a package (io, java, org)
blueprint-reference-key/  a key that refers to another aggregate, held by its id: ddd and hexagonal
blueprint-reference-keys/ the same in a key of several fields: JPA
blueprint-shared-query/   two domains whose entities are in one package, and one Q of both: JPA
overrides/          what the application writes itself: the methods its Talk, Paper and Reel services override, and the
                    condition of its MyBatis statements - put into the generated files behind each elcore3
                    (the condition of the two mappers of blueprint-hidden-rows is in behavior.gradle)
tests/java/         the tests: requests, answers, and what is stored
tests/boot3, boot4/ the one annotation that has another package on each Spring Boot
tests/sql, mongo/   how "what is stored" is read, and the tests of one of the two alone
behavior.gradle     what the combinations share
words.yml           the naming dictionary of the four that say ext.naming
warnings.txt        the DSL warnings the model is known to give: another one stops the build
<store>-<language>-<architecture>/build.gradle     the combination: three words
jpa-java-layered-boot4/     the same on Spring Boot 4: the whole model compiled, FetchedSortsTest and CapitalNamesTest run
```

```bash
./gradlew :elasticore-project:elasticore-behavior:jpa-java-hexagonal:test
./gradlew :elasticore-project:elasticore-behavior:mybatis-java-layered:test --tests '*MembersTest*'
```

`-PbehaviorBoot=4` runs any of them on Spring Boot 4; the nightly CI run does so with all.

MongoDB runs against the server `ELASTICORE_IT_MONGODB_URI` names (`mongodb://localhost:27017`), or on a container on CI;
without either its tests are skipped. Everything under a combination's `src/` is generated and not committed.

## Adding a test

- Say the promise, not the code: send a request, look at the answer and at `stored`. No test names a generated class, so the
  same test runs in Kotlin.
- Send what a client should not: another row's key, a field left out, `null`, an empty list, the same key twice.
- Add to the model before adding a model. A field or an entity here is generated in every combination, which is the point.
  Its words go in `words.yml`: the build says which are missing. A type has one name in all the model's folders, and a DSL
  warning you mean to have goes in `warnings.txt`: the build stops on both otherwise.
- Where the guides state that a combination does something else, ask for the capability by name (`membersAreWritten()`), with the
  sentence of the guide. A difference the guides do not state is a defect, not a capability.
- A defect fixed anywhere in the generator gets its test here if a request can show it.

## Adding a combination

A directory with a `build.gradle` like the others, and its name in `settings.gradle`.
