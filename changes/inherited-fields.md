### Bug Fixes (3.0 code - fields an entity takes over from an `@abstract` class)

#### A field of an `@abstract` class does for the entity that extends it what a field of its own does
- Why: many rules asked for the fields the entity declares itself (`EntitySpec.fields()`), and an entity with `@extend(Base)` got less than one
  that writes the same line itself, mostly without a word:
  - a relation of `Base` (`buyer: Buyer @ManyToOne`, `@OneToOne`, a list) was not in the DTO, the search DTO or the client. A create that
    sent it answered 200, and the column stayed `NULL` - in every store, architecture and language;
  - with `@editable` on fields of `Base` only, a root under `ddd` and `hexagonal` had no `PUT` (405);
  - `states:` over a field of `Base` was left out (with a DSL warning), `@stamp`, `@snapshot` and `@compute` of `Base` were not filled in;
  - `@signin` did not find its `@login` and `@password`, `@fetchjoin` fetched nothing, and the messages of a lifecycle or a bound
    said the field's name in place of its label;
  - the Apache Ossie export filtered the rows of a single table by `dtype`, where a `@discriminator` of `Base` names the column.
- After: the two are generated alike. A relation of `Base` is in the DTO, stored, answered, searched and sorted by; members of a list that `Base`
  declares belong to the root that extends it. Each entity is checked and named by itself (`reference.Sale.buyer`, not `reference.Base.buyer`).
- A value object (`@embeddable @dto`) that extends `Base` goes by the same rule: a reference of `Base` is in its DTO, and the row it names is stored in each
  place the value is held. With `@dto` in Java under `ddd` and `hexagonal`, where the value is made whole from its DTO, the build refuses one of `Base` as it
  refuses the value's own, and says what to write: the reference on the entity that holds the value, or (not over MyBatis) no `@dto` on the value, which the
  DTOs carry itself then. In Java under `ddd` and `hexagonal` such a model compiled on neither 3.0.261221 nor 3.1.0-rc5. In Kotlin it
  ran on both and builds here: an update that leaves the value alone and a read of a row with a stored reference answered 500 there and answer 200 now.
- Over MyBatis a value object has no column for a reference, a collection, another value or a `java.time.Period`. One of `Base` was dropped without a word in 3.1.0-rc5: the model
  goes on building, it is not stored, and a DSL warning says so and what to write. Required (`!`), it is asked of no request, or a row could not be sent back as it was read; so where the class above is a value object itself, whose field stopped every create in 3.1.0-rc5 too. The value's own is refused, as before.
- Under `ddd` and `hexagonal` a relation of `Base` to another root is held by its identity (`buyerId`, the relation beside it to read), as one of the
  entity's own is, once every entity that extends `Base` would hold it that way. The column stays. `setBuyer(buyer)` stays too, for code of the
  application, and sets `buyerId`: it is deprecated and goes after 3.1. A buyer that is new when it is set has its key stored
  whether it is saved before the sale or after it, as before; one that is never saved is refused by Hibernate, as before.
- Kept so: `EntitySpec.fields()` is `ownFields()` now, beside `rowFields()` (with those of the `@abstract` classes above) and `allFields()`; the old name stays for a
  project's own rule sets. `OwnFieldsTest` has the list of the places that ask for the own ones, each with its reason, and fails for a new one.
- One thing goes on differing, so that no request that works is refused: a root under `ddd` and `hexagonal` with an `@editable` field of its own takes the
  fields of `Base` that say nothing in a `PUT`, as in every release, where one it declares without the word is refused (422). The build names them:
  `[Shop] Sale: PUT sets note, rank of the @abstract class above, which say no @editable - ... Write @editable on each there to keep it, or @readonly to
  close it`. What a word closes (`@readonly`, `@behavior`, `@jsonignore`, a state, `@snapshot`, `@compute`) is closed for both.
- **What a client notices**: answers of such entities have the relations of the class above (`buyer`, `buyerId`); a create and an update store the reference
  they send, and a key that names no row is refused as one of a declared relation is (404 `reference.Sale.buyer` under `ddd` and
  `hexagonal`, 409 `referenced` in layered; the property was dropped and the answer was 200). A required relation of `Base` that is left out answers 400 `invalid` with its `fieldErrors`; before, such a row could not be stored at all.
  A search narrows by `buyerId`, which it ignored, and sorts by the
  fields of `Base`; a root whose only `@editable` fields are `Base`'s has a `PUT`.
- **When upgrading**: the DTOs of such entities gain the relations of the class above, each with its key (`buyerBuyerId` in layered, `buyerId` under `ddd` and
  `hexagonal`): a client that sends the key is heard now, and a required one must be sent, where before no such row could be made through the API at all. In
  layered the DTO of an entity gains the relations of an entity above it too (`Engine.maker` in `Diesel @extend(Engine)`), as `ddd` and `hexagonal` had them.
  A sign-in or a lifecycle that was left out is generated. Where its
  commands are written they alone move the state - a client that set it with `PUT` sends the command (`POST /sale/1/close`); a root that has none (`@editable` on its `meta:` under `ddd` and `hexagonal`) goes on taking the state in a
  `PUT`, and the build says so. No model that built is refused. Migration guide, "Fields an entity takes over from an @abstract class".
- New DSL warnings, on which a `-Pstrict` build that passed stops: the fields a `PUT` sets (above), a reference of `Base` in a value object over MyBatis, and in layered an `@abstract` class with `@snapshot` or `@compute`, which only
  `ddd` and `hexagonal` work out - said of an entity's own fields before.
- The DSL warning on a native query that answers two columns of one name counts the columns of `Base` too: with one of those twice the build said nothing, and
  the call failed (`NonUniqueDiscoveredSqlAliasException`).
- What stays: the 2.x-compatible output and 2.x itself; a key over MyBatis and MongoDB, which is the entity's own (a DSL warning says so); a value object
  and a row of `Base`, which a search DTO over JPA goes on comparing as a whole, beside the row's key; an `@abstract(entity)` root, which has an API of
  its own; the column, under `referenceColumn: short` and `field` too. Where a DTO of the project's own names the key (`buyerBuyerId: long
  @ref(buyer.buyerId)`), the one way there was, the relation stays an object and that line goes on working.
- Checked: `DeclaredBesideInheritedTest` generates one entity for each word a field can have, once with the field its own and once from an
  `@abstract` class, over JPA, MyBatis and MongoDB, layered and hexagonal, Java and Kotlin, and the client: all but the class files are the same.
  `elasticore-behavior` `InheritedFieldsTest` sends both the same requests in every combination and compares the answers and the stored rows. Code
  that calls `setBuyer`, a JPQL query, a `Specification` and a lazy read over `buyer` were run on 3.1.0-rc5 and on this: the same results.
- Files: `InheritedRelations` and `ReadByGetter` (new; a project with its own copy of the runtime, `runtimePackages`, copies the second), `IdReferences`, `SpecFactory`, `EntitySpec`, `RulesGenRunner`, the `ddd`, access, state and MongoDB rules; annotation
  and migration guides (en, ko); tests `DeclaredBesideInheritedTest`, `InheritedReferenceTest`, `OwnFieldsTest`, `InheritedFieldsTest`.
