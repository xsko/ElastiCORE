### Bug Fixes (3.0 code - fields an entity takes over from an `@abstract` class)

#### A field of an `@abstract` class does for the entity that extends it what a field of its own does
- Why: many rules asked for the fields the entity declares itself (`EntitySpec.fields()`), and an entity with `@extend(Base)` got less than one
  that writes the same line itself, mostly without a word:
  - a relation of `Base` (`buyer: Buyer @ManyToOne`, `@OneToOne`, a list) was not in the DTO, the search DTO or the client. A create that
    sent it answered 200, and the column stayed `NULL` - in every store, architecture and language;
  - with `@editable` on fields of `Base` only, a root under `ddd` and `hexagonal` had no `PUT` (405). A field of `Base` without it was written by a
    `PUT`, where one of the root's own is refused (422);
  - `states:` over a field of `Base` was left out (with a DSL warning), `@stamp`, `@snapshot` and `@compute` of `Base` were not filled in;
  - `@signin` did not find its `@login` and `@password`, `@fetchjoin` fetched nothing, and the messages of a lifecycle or a bound
    said the field's name in place of its label;
  - the Apache Ossie export filtered the rows of a single table by `dtype`, where a `@discriminator` of `Base` names the column.
- After: the two are generated alike. A relation of `Base` is in the DTO, stored, answered, searched and sorted by; members of a list that `Base`
  declares belong to the root that extends it. Each entity is checked and named by itself (`reference.Sale.buyer`, not `reference.Base.buyer`).
- Under `ddd` and `hexagonal` a relation of `Base` to another root is held by its identity (`buyerId`, the relation beside it to read), as one of the
  entity's own is, once every entity that extends `Base` would hold it that way. The column stays. `setBuyer(buyer)` stays too, for code of the
  application, and sets `buyerId`: it is deprecated and goes after 3.1.
- Kept so: `EntitySpec.fields()` is `ownFields()` now, beside `rowFields()` (with those of the `@abstract` classes above) and `allFields()`; the old name stays for a
  project's own rule sets. `OwnFieldsTest` has the list of the places that ask for the own ones, each with its reason, and fails for a new one.
- **When upgrading**: the DTOs of such entities gain the relations of the class above, a field of it without `@editable` is refused by a `PUT`
  under `ddd` and `hexagonal`, and a sign-in or a lifecycle that was left out is generated. Migration guide, "Fields an entity takes over from an
  @abstract class".
- What stays: the 2.x-compatible output and 2.x itself; a key over MyBatis and MongoDB, which is the entity's own (a DSL warning says so); a value object
  and a row of `Base`, which a search DTO over JPA goes on comparing as a whole, beside the row's key; an `@abstract(entity)` root, which has an API of
  its own; the column, under `referenceColumn: short` and `field` too. Where a DTO of the project's own names the key (`buyerBuyerId: long
  @ref(buyer.buyerId)`), the one way there was, the relation stays an object and that line goes on working.
- Checked: `DeclaredBesideInheritedTest` generates one entity for each word a field can have, once with the field its own and once from an
  `@abstract` class, over JPA, MyBatis and MongoDB, layered and hexagonal, Java and Kotlin, and the client: all but the class files are the same.
  `elasticore-behavior` `InheritedFieldsTest` sends both the same requests in every combination and compares the answers and the stored rows. Code
  that calls `setBuyer`, a JPQL query, a `Specification` and a lazy read over `buyer` were run on 3.1.0-rc5 and on this: the same results.
- Files: `InheritedRelations` (new), `IdReferences`, `SpecFactory`, `EntitySpec`, `RulesGenRunner`, the `ddd`, access, state and MongoDB rules; annotation
  and migration guides (en, ko); tests `DeclaredBesideInheritedTest`, `InheritedReferenceTest`, `OwnFieldsTest`, `InheritedFieldsTest`.
