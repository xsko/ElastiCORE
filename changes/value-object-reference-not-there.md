### Bug Fixes (ddd and hexagonal - a reference in a value object)

#### A reference in a value object to a row that is not there is a 404
- Why: `loan.memberId` is looked up before a save, and a row that is not there is a 404 with the code `reference.Loan.member`. A reference in a value object (`clerk: Clerk @ManyToOne` in `Place`,
  `home: Place` in `Store`) was not: over JPA the save ended at the foreign key (409) or in a 500, by the kind of the key, and over MongoDB nothing asked.
- Now it is looked up with the others: 404, code `reference.Store.home.clerk`, `Clerk 99 does not exist`. In a value of the value, in a list of values, in a list of references, in a class above and in a
  member of the aggregate too; by a key of several fields as well. One without its key, or with a part of it, is a 400, code `reference-incomplete`, which names the missing fields.
- Not looked up: a reference written with the entity (`@cascade`), one joined on another field (`@joinBy`), and one that is not read from the database yet, which is a row there is.
- MyBatis keeps no reference in a value object, and the layered code is as it was.
- How: the generated `requireReferences` of the entity calls `ReferencedRows` of the runtime library.
- **When upgrading:** a value that points at a row deleted since is refused when it is sent again, as a reference of the entity is (migration guide, 3.0 -> 3.1).
- Checked: `ValueReferencesTest`, `ReferencedRowsTest`; `elasticore-behavior` `ReferenceInValueTest`; created and updated over HTTP on H2, ddd in Java and hexagonal in Kotlin.
- Files: `ValueReference` (new), `ValueReferences` (new), `ReferencedRows` (new, `io.elasticore.springboot3.domain`), `DddReferenceRules`, `EntitySpec`, `SpecFactory`, `ErrorCatalog`; annotation guide, rule
  guide, migration guide
