### Bug Fixes (a key written through `@joinBy`)

#### A key written through `@joinBy` is checked as a reference is
- Why: with `card: Card @ManyToOne @joinBy(cardNo)` and `cardNo: long` a request writes `cardNo`. The reference `card: Card @ManyToOne` alone is looked up before a save, and a row that is not there
  is a 404. The same row named by `cardNo` was not looked up: the key was stored, or the foreign key answered 409.
- Now it is a 404 as well, code `reference.Loan.card`, `Card 99 does not exist`, on create and update, for a required and an optional reference, one an `@abstract` parent has, and one in a value
  object or in a list of them (`reference.Visit.place.keeper`; in layered `reference.Place.keeper`). The key a row has already may be sent again.
- Where: ddd and hexagonal, JPA and MyBatis; layered over JPA where `Card` has a row filter (`@jpa:SQLRestriction(...)`). In layered an entity without one is as its plain reference is: the foreign
  key answers 409. The same check lets a reference in a value object keep the row it is stored with, where a filter hides that row by now.
- Not looked up: an optional reference by the entity's own key (`person: Person @OneToOne @joinBy(personId)` with `personId: long @id`), whose row may come later; a field that is not of the type
  of the key; MongoDB, where the field is a value of the document.
- **When upgrading:** a client that waits for the 409 gets a 404 (migration guide, 3.0 -> 3.1).
- How: ddd and hexagonal ask in `requireReferences` (`ReferencedRows.requireKey`), layered in the mapper (`HiddenRows.existing`), by the lookup of the plain reference.
- Checked: `HiddenReferenceTest`, `ReferencedRowsTest`, `HiddenRowsTest`, `HiddenKeysTest`; `elasticore-behavior` `HiddenRowsTest` in Java; created and updated over HTTP on H2 in Java, layered, ddd and
  hexagonal over JPA, hexagonal over MyBatis.
- Files: `IdReferences`, `ValueReference`, `ValueReferences`, `SpecFactory`, `DddReferenceRules`, `HiddenReference`, `MapperBaseRules`; runtime `ReferencedRows`, `HiddenRows`, `HiddenKeys`; annotation, rule and
  migration guide
