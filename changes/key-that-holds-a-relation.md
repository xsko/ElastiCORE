### Bug Fixes (JPA - a key that holds a relation)

#### `bill: Bill @id @ManyToOne` beside `seq: int @id`
- What happened: the key class held the entity (`private Bill bill` in `LineIdentity`), where JPA asks for its key. Hibernate then kept a serialized `Bill` in a column of its own, `bill varbinary(255)`, beside `bill_bill_id`, and a row
  could not be found by its key's values. The project DDL left the key's column out of every table that refers to such a row, with the warning `a key that is a relation is not read`. With `@service` the code did not compile
  (`BillDTO cannot be converted to Bill`).
- Now `LineIdentity` has `private Long bill`, or the related entity's own key class where that key has several fields, and the DDL has the tables Hibernate maps. Java and Kotlin.
- A member keyed by its root (`bill: Bill @id @ManyToOne` beside `no: int @id`, `@aggregate(Bill)`) answered every `POST` of the root with 500; it is made, read, changed and deleted with it now.
- With `mapping: xml` the relation is a `<many-to-one id="true">`, no `<id>`.
- With `@service` the build stops and says what to write, as it did with `@expose`:
  `[elcore3] Shop.Line: its composite key holds the relation bill: Bill, and @service finds a row by its key's value, which a relation is not - key it by the related key's value (billId: long @id), or take @service off`.

#### `person: Person @id @OneToOne` as the only key
- What happened: with `@expose`, `@service` or `@repository` the code did not compile (`JpaRepository<Passport, Person>`). Spring Data starts no repository for such an entity either.
- Now the build stops at the three with the sentence above, over MyBatis and MongoDB too, wherever a repository is written for the entity. Without them the entity is written as before, and so is a member under ddd and hexagonal, which has no repository.
- Under ddd and hexagonal a reference to another aggregate's root is held by its id, and so it is in a key now: `vesselId` is the key, and `vessel` is there to read. Before, the read-only relation was, and no row could be saved. Such an entity may have `@expose`,
  `@service` and `@repository`. The id stands where the relation does in the model, in the key class, the path, the table's key and the TypeScript client: `GET /line/{billId}/{seq}`. No contract test is written for a key of several fields, as before; one of a
  single such key makes the row it refers to and sends its id.
- A member keyed by its number and such a reference (`lineNo: int @id` beside `item: Item @id @ManyToOne`) is matched by both: one that stays in an update is changed where it stands and keeps what the server set. No entry said which it was before, so each was
  inserted, or refused.
- A reference to a root whose key is such a reference (`passport: Passport @ManyToOne`) is held by its id too, `passportBillId`. Before, the DTO showed it at most, and what a request sent was dropped with a 200.
- Over MyBatis, with the DDL, an entity keyed by a relation that has no repository ended the build with a stack trace (`no column type for OTHER`). The build stops with a sentence now.

#### A reference a request cannot write is said
- `line: Line @ManyToOne`, where `Line` has a key of several fields, or one that is a relation in the layered code: the DTO shows what it can of it, and the mapper writes none, so a request that sent it was answered 200 without it. That is as it was, and a DSL warning says it now:
  `[shop] Note.line: Line is keyed by 2 fields, and a request cannot point at such a row: what it sends for line is not written. Keep the key in fields of Note's own in its place (lineBillId: long, lineSeq: int), or mark it @readonly where your service sets it.`
  Nothing is said where the model says itself that no request writes it: `@readonly` or `@noinput` on the reference, a `@readonly` entity, `line: --` in its DTO.
- When upgrading: `elcoreValidate -Pstrict` fails on a DSL warning, and so on this one.

#### Upgrading, and what was checked
- When upgrading: the key class of an entity with a relation in its composite key changes its type, and code that makes one hands over the key (`new LineIdentity(bill.getBillId(), 1)`). No row has to change. In Java the
  code of 3.0.261221 and 3.1.0-rc5 saved none (Hibernate 6.4 and 6.6: `BasicTypeImpl cannot be cast to class EntityType`, or `attempted to assign id from null one-to-one property`). There a table Hibernate made is empty and has the extra
  column, which is `NOT NULL`, and the key as `varbinary`: drop the table, and what refers to it, and let it be made again - before the statements for a key that is an enumeration, where it has one. In Kotlin the rows of a member keyed by its root were saved, and they are read as they are. The code 2.x generates does not change.
- Checked: `KeyKindsTest.aRelationInACompositeKey`, `EntityChecksTest`; `elasticore-behavior` `InheritanceTest.aRelationInAKey`; relations of relations, and one to a key of an enumeration, started on H2 with Hibernate's tables beside the DDL's. `ReferenceKeyTest`: the order with the
  reference first, in the middle and last, Java, Kotlin and the client; `elasticore-behavior` `ReferenceKeyTest` makes, reads, changes and deletes two rows whose keys have the same numbers the other way round, over HTTP.
- Files: `JpaIdentityRules.java`, `KotlinIdentityFileRules.java`, `JpaSchemaReader.java`, `EntityChecks.java`, `SpecFactory.java`, `EntitySpec.java`, `RulesGenRunner.java`, `IdReferences.java`, `Entity.java`, `Field.java`, `Items.java`, `MyBatisTables.java`, `DdlRun.java`; annotation guide 8.3, DSL guide 10.3 (en and ko).
