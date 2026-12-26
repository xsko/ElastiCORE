### Bug Fixes (JPA - a reference to a row whose key has several fields)

#### `line: Line @ManyToOne`, where `Line` is keyed by `room` and `seq`, is written
- What happened: the DTO had `lineRoom` and `lineSeq`, showed them, and took neither. A create answered 200 without the reference. An update in ddd and hexagonal answered 200 and kept the old one; in the layered code the mapper wrote them into the key of the
  row the reference points at (`to.getLine().setSeq(from.getLineSeq())`), and the update ended in a 500 (Hibernate refuses a changed key; no row was changed).
- Now all of them together name the row, as the one of a single key does: it is looked up and set, and one that is not there is a 404 (`reference.Note.line`). An update that sends none keeps the reference. Some of them alone are refused:
  400, code `reference-incomplete`, `line is named by all the fields of its key together; missing: lineRoom`. Java and Kotlin, every architecture, a member's reference and one into another domain too. MyBatis and MongoDB have no key of several fields.
- A required one (`line: Line!`), or one with `@column`, did not start: `has 1 '@JoinColumn's but the primary key has 2 columns`. It is required by the relation now, `@ManyToOne(optional = false)`, and each of its columns is `NOT NULL`; a `@column`, which names one column, is said in a DSL
  warning and not read. `@updatable(false)` keeps the row it was made with.
- No mapper of the 3.0 code writes into the key of a related row any more, whatever DTO shows it. In the layered code a key that holds a relation cannot be named by a request; what the DTO shows of it is read-only there (`READ_ONLY` in the class, the
  schema and the client), and the DSL warning stays.
- When upgrading: a client that sent one of the fields alone, or a row that is not there, and got a 200, gets the 400 or the 404. The generated mapper calls `References` of the runtime library, so generator and library go together, as ever. The code 2.x generates does not change.
- Checked: `CompositeReferenceTest`, `ReferencesTest`; `elasticore-behavior` `CompositeReferenceTest`, over HTTP: stored, sent back with one value changed, left out, a part, no such row, searched; and to an entity with `@jpa:SQLRestriction`, required and not, eager and lazy, by a text or a code beside a number.
- Files: `MapperBaseRules.java`, `SpecFactory.java`, `IdReferences.java`, `ErrorCatalog.java`, `ContractTestSource.java`; `References.java` (new, the runtime libraries); DSL guide 10.3, annotation guide 8.3, rule guide (en and ko).
