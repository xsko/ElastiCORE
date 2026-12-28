### Bug Fixes (JPA, MongoDB - what a create, an update and a command answer)

#### The answer of a write is what the next `GET` says
- Why: over JPA a service answered the row as it had it in memory, before it was written. An update answered the old `version`, so a client that sent that answer back got a 409 for a row nobody
  else had touched; a value sent for an `@updatable(false)` field was answered and not stored; a price sent as `2` was answered as `2` and read as `2.00`; a `@formula` was missing. Layered in
  every case, ddd and hexagonal for a root that refers to no other by its id. MyBatis was right, layered too.
- Now the row in memory is the row in the table, and the answer is made from it without reading it again. The mapper of an update leaves an `@updatable(false)` field as it is. The service hands the saved row to the
  runtime (`WrittenRow`): the row is flushed for its version, a decimal gets the digits of its column, a time those the database keeps, a value object without a value is none, and the row a key names is
  the one named. A write that the database refuses is said there, with the status it had at the commit.
- Only a `@formula` has to be asked for: one `SELECT` of these values for the root, one for all the members of a kind. A write that hides its own row is answered with what was written.
- A write inside a longer transaction - an import that saves many rows, a batch, a service of yours that calls this one - is not flushed for its answer: it has the old version and the digits it was given, as before. So has one
  without a transaction (`@PostConstruct`).
- **Statements** (Hibernate's count, H2, before and now): a `POST` of a root with 50 members 51 and 51, a `PUT` of it unchanged 2 and 2, one with 50 new members 103 and 103, a `POST` with a `@formula` 1 and 2. `PUT /batch`
  of 20 rows 40 and 21, and 60 and 21 for a ddd or hexagonal root that holds a reference, which was read back after each write: it reads its rows in one statement first (`WrittenRow.ahead`), but with `@deleted` or a key of
  several fields. 4,000 creates in one transaction take as long as before.
- When upgrading: an answer changes only where it was not what is stored. The generated services change by the line that saves, the mappers by a condition on an `@updatable(false)` field; the private `readBack`
  method of a ddd service is gone from it.
- Checked: a model with every mark, each answer beside the next `GET`, over HTTP on H2: JPA and MyBatis, Java and Kotlin, layered, ddd and hexagonal, Hibernate 6.6 and 7.2. The generated service tests of Kotlin
  run as they are. `elasticore-behavior` `AnswerOfAWriteTest`, `WriteAnswerTest`, `WrittenRowTest` (Hibernate 6.4.10, 6.6.53, 7.2.25).
- MongoDB, layered: a create and a command answered the document in memory, so a reference had the key it was given and none of the row's other fields, and a member a key no read shows. They read the stored document again, as an update did: one read more for each. Run by the same test, layered and hexagonal.

#### An update that does not say which row it is for is a 400
- `PUT` without the key answered 500 over JPA (`The given id must not be null`) and 404 `Invalid ItemDTO ID` over MyBatis and MongoDB. Now it is a 400 in every store and architecture, `PUT /batch`
  too, where no row is changed then: `itemId is missing: it says which row to update`, code `key.required`, which the message bundle can say in other languages (`{0}` the field).
- A `null` among the rows of `PUT /batch` was a 500, and is a 400: `Row 2 is null: a batch has a row in every place`, code `row.required`.
- Files: `WrittenRow`, `RowKey` (new, runtime libraries), `JpaServiceFileRules`, `MapperBaseRules`, `JsonViews`, `DddReferenceRules`, `DddCommandRules`, `ServiceStateRules`, `ErrorCatalog`; the service templates; rule and
  migration guides (en, ko); `elasticore-behavior` (`deed.yml`).
