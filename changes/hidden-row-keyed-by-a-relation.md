### Bug Fixes (a hidden row whose key is a relation)

#### An update keeps the key of a hidden row whose key is a relation, or holds one
- Why: `Card` has a row filter (`@jpa:SQLRestriction(...)`) and is keyed by `seat: Seat @id @OneToOne`. A row that names a hidden card reads it with itself, as `null`, and keeps no key beside it: such a field
  is there for a key of plain values only. In layered an update then wrote `NULL` over the key of an optional reference in a value object, and a required one answered 404.
- Now such a reference is written `fetch = FetchType.LAZY`: the row is read, found and written, and the key stays. The build says so once, with the file and the line; `@fetch(LAZY)` in the DSL says the same
  and ends the note. `@fetchjoin` on it is not done, since it reads the row at once.
- Where: JPA, where all three hold: the entity it refers to has a row filter, its key is a relation or holds one, and the reference is eager. No other reference changes. In ddd and hexagonal
  the key of such an entity holds the id of the other aggregate (`seatId`), a plain value that is kept beside the reference as before.
- **When upgrading:** outside a transaction such a reference is a proxy. No application made by the DDL of 3.1.0-rc5 or before has one: that DDL leaves the column out. One with tables of its own gets the note.
- Checked: `HiddenReferenceTest`; `elasticore-behavior` `HiddenRelationKeysTest` over HTTP on H2, Java, layered and hexagonal.
- Files: `IdReferences`, `RulesGenRunner`, `SpecFactory`, `JpaEntityBaseRules`; environment guide
