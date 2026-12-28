### Fixed (3.0 code - names of the model that lead nowhere)

#### A relation joined on a field that is not there compiles, and is the same over every store
- Why: `other: Customer @ManyToOne @joinBy(other_cust_no)` without a field `other_cust_no` was warned of. Over JPA the
  entity got a relation with a key column of its own while the mapper called `setOther_cust_no()`, so the code did not
  compile; over MyBatis and MongoDB the build stopped. The same for `partner @joinBy(customerId)` beside `customer` in
  layered, where no field holds that identity.
- After: the warning stays, and the relation is read as one without the `@joinBy`, over JPA, MyBatis and MongoDB. In ddd
  and hexagonal it gets an identity field as any other reference does.
- One that names a relation (`guest @joinBy(host)`) is said and read the same way: a relation holds no key to join on.
- Existing projects: over JPA the table is what it was.

#### MongoDB: a relation read through `@joinBy` no longer stops the build of an `@expose` entity
- Why: the search DTO has the key of every relation, and the build said that `guest.custId` is not stored in the document.
- After: the key is searched by the value of the document it is joined on (`guestNo`).

#### `@snapshot(customerId.name)` is said instead of written
- Why: `customerId` is the identity field of `customer` in ddd and hexagonal, and the code read a name of a number.
- After: a warning names the path to write, `@snapshot(customer.name)`, and the field is left as it is.

#### A namespace that is no package stops the build
- Why: `base: com.acme.shop-order` was written into every file, and none of them compiled.
- After: the build stops where a file is about to be written to it, and names the key in `env.yml` and the part. A
  namespace nothing is written to may be called anything, as before. A 2.x-compatible build is not touched.
- Checked: `NamesOfNothingTest`, `UnresolvedNamesTest`.
- Files: `IdReferences`, `RulesGenRunner`, `UnresolvedNames`, `DddDeriveRules`, `LanguageWords`,
  `MongoRepositoryRules`.

#### A `@ref` of one part under a name of its own is said
- Why: `asked: Spot @ref(place)` in a DTO without a field `place`, or `asked: string @ref(memo)`, was answered as null and not stored, in every store and architecture, and nothing said so.
- After: a warning names the field to write (`call the field memo, as Purchase does`). A path that goes on (`@ref(customer.name)`) and the `@ref` of a search DTO are as they were.
