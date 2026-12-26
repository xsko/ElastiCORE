### Bug Fixes (JPA - the class lines of `@jpa:`)

#### The class lines of `@jpa:` stand on the entity class
- What: `@jpa:SQLRestriction(...)`, `@jpa:Where(...)`, `@jpa:SQLDelete(...)`, `@jpa:Immutable`, `@jpa:Cache(...)` and the like on `meta:` are read by Hibernate
  and JPA off the `@Entity` class. Under ddd and hexagonal they were on the generated mapped superclass (`NoteBase`), and those of an `@abstract` parent on the parent
  alone. Now they are on the class with the table (`Note`), and each entity that extends the parent has its row filter, `@Immutable`,
  `@OptimisticLocking`, `@Cache`, `@Cacheable`, `@Check` and `@Synchronize`, as 2.x's code of a parent with a key had. Java and Kotlin, every architecture, also with
  `mapping: xml`. What Hibernate reads on both (`@Filter`, the named queries, `@SoftDelete`) stays where it was. A row filter stands on both classes: Hibernate 7
  reads it on the superclass too, and there it holds whatever the developer's class has; twice does no harm on 6.4, 6.6 and 7.2.
- Hibernate takes one filter for a class. The entity's own goes before its parent's, a near parent's before a farther one's, and a DSL warning gives the
  clause that has both. An entity that extends one with rows of its own has the filter of that entity; one of its own is left out with a warning (Hibernate 6 read none
  there, and 7 did not start with it).
- `Note` is the developer's class: the build merges the line into it. Where the class has no such line, each build says so with the line to paste, as a DSL
  warning. The generation does not fail by it; `elcoreValidate -Pstrict` does, as for every warning.
- MyBatis, MongoDB: a class line that changes a statement is a DSL warning that says what to write instead, for a filter `<sql id="from">` of the mapper. Nothing
  is generated for it, as before.
- `ossie-export` of the 3.0 code has a parent's filter as `row_filter` of each entity that extends it, from the same place (`ClassLines`), so the document and
  the classes say the same.
- A line of the DSL stands for the annotation a rule writes on the class (`@jpa:Table(...)`, `@jpa:DynamicUpdate(false)`), and `@deleted` goes before
  `@jpa:SQLDelete`: each stood there twice, which does not compile. Nor did `@jpa:Cache(...)`, a name both JPA and Hibernate have; it is imported now.
- Over MyBatis and MongoDB in Kotlin a class with such a line did not compile (`import org.hibernate.annotations.*`).
- **When upgrading, over JPA on Spring Boot 3**: two kinds of entity answer fewer rows, those their row filter leaves out: one with a filter under
  ddd or hexagonal whose class extends a generated one (`NoteBase`; an `@editable` entity's does not, and its filter held), and in every architecture one whose `@abstract` parent has a filter and that has none of its own. No entity answers more. On Spring Boot 4 (Hibernate 7) the
  filter held already. In the same places a delete runs the statement of `@jpa:SQLDelete`, and an `@Immutable` row is no longer updated.
  (A loan that was not found because of its card is found again: the entry below.) The migration guide says how to leave an entity out. A project without such a line generates what it did.
- Checked: projects made and compiled by 3.0.261119, 3.0.261221 and 3.1.0-rc5, their rows listed, counted and found by key, then generated again in the same folder by
  this version and asked the same: layered, ddd and hexagonal, `@Where` and `@SQLRestriction`, Hibernate 6.4.10, 6.6.53 and 7.2.25, H2. The same rows by Kotlin
  (layered, hexagonal, ddd on Spring Boot 4), by `mapping: xml` on Spring Boot 3 and 4, and by 2.x's code beside it. Which annotations a mapped superclass can have was
  asked of Hibernate 6.4.10, 6.6.53, 7.2.25 and 7.4.13, one by one. `elasticore-behavior` `HiddenRowsTest` over HTTP in the eight JPA and MyBatis
  combinations; `ClassLinesTest` (new), `OssieExportTest`, `OssieTablesTest`.

#### A row that refers to a row its filter hides is answered, changed and keeps its key
- Why: with `card: Card @ManyToOne` on `Loan` and a row filter on `Card`, Hibernate reads no row for a loan's hidden card. Under ddd and hexagonal the mapper opened the lazy reference
  and `GET /loan/2` was a 404, and so was the whole page of a search with one such loan in it. That was so before on Spring Boot 4 and, where the card is `@editable`, on 3; for the others on 3 it comes with the entry above. An update of anything in that loan was refused with
  `Card 2 does not exist`. In layered the reference was read with its loan, as `null`: the answer had neither the card nor its key.
  A required reference (`card: Card!`) failed both in layered as well, on every version: the loan was a 404, the page a 404 or, in Kotlin on Spring Boot 4, a 500. There a new loan with a hidden or unknown card was a 500 too, and is a 404 now.
- Now the loan is answered with the key (`cardId`, in layered `cardCardId`) and without the card. A field `@ref(card.name)` is left out. An update may leave the reference alone or send the same key; one that changes it to a hidden
  row, and a new row that names one, is a 404 (`reference.Loan.card`), as for a row that is not there. The same for the members of a root, `@snapshot`, moves, commands and an update by a search.
- A request that hides the row itself (`gone: 1` in a create or an update, a command that sets it) is stored and answered as written. Under ddd and hexagonal such a write of an entity that refers to another was read back, found no row, answered 404
  and was taken back.
- **Lost keys, layered, in the released versions** (seen with 3.0.261119 and 3.1.0-rc5): where the row filter is on the entity itself and an update writes every column - `@dynamicupdate(false)` on `Loan`, or a rule of the project that takes `@DynamicUpdate` off (customize guide, chapter 4) -
  each update of such a loan stored `NULL` for its card. A reference in a value object (`Place.keeper`, held by `Visit.place`) was lost with every change of the value, whatever `Visit` says: `PUT {"visitId": 2, "place": {"street": "u"}}` stored `NULL` for a hidden
  keeper. Both keep the key now. `SELECT * FROM loan WHERE card_card_id IS NULL` finds the loans without
  a card; which of them had one, the database does not say - a backup or the history of `@audited` does. A required one was not lost: its loan was not found, and not changed.
- How, where the reference is read with its row (layered, and a reference inside an aggregate): the class, an entity or a value object, has the column once more, read-only and without a getter, as `card$cardId`, a name no model has. A listener of the
  runtime on Hibernate's load and update events (`HiddenKeys`, found by Hibernate itself) empties it unless the row is hidden, so it never says the key of a card that code has taken away, and writes it where an update writes the column (every one of the row, every one of a value object, every row of a list of values):
  an application's own `loan.setName(...)` keeps the key as well. The `NOT NULL` of a required reference is said by that column, since Hibernate does not find a row whose required reference names a hidden one. A lazy one
  (`@fetch(LAZY)`) knows its key itself and has the column too, for a search that fetches it with the row (`@fetchjoin`): a hidden card took that page down. A request that takes the reference away (`@forceupdate`) takes a hidden one away too.
- The references are fetched as before, so an application's own code meets what it met: an `equals` by the class, `instanceof` and a cast to a subclass, an entity a controller turns into JSON, a card read after the transaction.
- Under ddd and hexagonal the mapping of a required reference (`held: Card!`) no longer says that there is a card: `nullable = false` is gone from the read-only `@JoinColumn` of `held`, and the field of its key beside it (`heldCardId`) says
  `NOT NULL`, as before. The card can be hidden, and by that promise Hibernate failed a whole page, in 3.1.0-rc5 too (404, in Kotlin on Spring Boot 4 mostly 500): each search that fetches the reference (`@fetchjoin`), and in Kotlin each
  search and each read of the loan where `Card` has a reference of its own, since Hibernate has no proxy for such a class there and reads the card at once. No answer has a value of the hidden card, no search finds the loan by one, and
  no sort tells their order. A request without the key is a 400 as before, one that names a hidden card a 404. Over MyBatis nothing changes.
- **When upgrading, for your own code**: a loan whose required card is hidden comes back where it did not. In layered, and in the Kotlin case above, from every `em.find` (which had `null`) and every query of loans (which failed with `EntityNotFoundException`). Under ddd and hexagonal in Java from
  `left join fetch l.held` (a `FetchNotFoundException` before) and from `em.find` or a query with an entity graph of `held` (which left it out). `loan.getHeld()` is `null` for it then. Not read with the loan, as in Java under ddd and hexagonal, it is what it was, a proxy that throws
  `EntityNotFoundException` at its first use. The key is `loan.getHeldCardId()` under ddd and hexagonal, and `l.held.cardId` in JPQL everywhere. `join fetch l.held` and a path (`l.held.name`) leave the loan out as before; so does, in the Kotlin case, a graph given as `fetchgraph` if another
  reference of the loan is hidden (`loadgraph` does not).
- A reference by another field's column (`@joinBy`) has its key in that field: the answer takes it from there, and a required one (`joined: Card! @joinBy(cardNo)`) no longer takes the row out of a search - in layered, ddd and hexagonal, lazy or fetched.
- A value object keeps the key in each place it is: embedded plainly, under a prefix, twice, in another value, in a list (`stops: List<Place>`). An entry a request sends back for a list may name the hidden row the list has.
- Under ddd and hexagonal in Java, where the API holds the value itself, the answer has none for a hidden row and not its key, and the row keeps it: `HiddenRows.carried` in the mapper hands the keys of the stored value to the one a request sends, and
  `withStreet(...)` those of a value to the new one. In 3.1.0-rc5 a change of any part of the value stored `NULL` for it (every update, with `mapping: xml`), a row with a required one (`keeper: Card!`) was a 404, and one with a lazy one, or one from an `@abstract`
  parent, a 500, and a search page with it. All are read and changed now. A client cannot take a hidden row away by sending the value without it, since it cannot tell it from none; it can name another one (env guide 6-9). The value class has its constructor written out
  where it has such a reference, in place of `@AllArgsConstructor`, with the same parameters.
- Kotlin: not yet, in a value object of ddd and hexagonal. It is as in 3.1.0-rc5, and the build now warns once for each required one, with its line: `Place.keeper: Card has a row filter, and a value object of ddd and hexagonal has in Kotlin no field for
  the key of a hidden one ... Put the reference on the entity that holds the value.` Over MyBatis the build refuses a reference in a value object, as before.
- An application without the listener (a session factory made without Hibernate's service loader, an own copy of the runtime without the service file) works as before and says so once at its start.
- MyBatis, ddd and hexagonal: a condition of the application's in the mapper of the row referred to had the same effect, an update that left the reference alone was refused. The check passes a row the aggregate is stored with
  (`StoredReferences`); it reads the stored aggregate only when a row is not found. Each service of a root with a reference changes by that line. Layered MyBatis checks no reference, and needed nothing.
- When upgrading, layered: the build merges `card$cardId` into an entity you have edited. In camel case the reference says its column too (`@JoinColumn(name = "firstCard_card_id")`), the one it had. An own copy of the runtime
  (`runtimePackages`) takes `HiddenRows`, `HiddenKeys` and `META-INF/services/org.hibernate.integrator.spi.Integrator`.
- Only references to an entity with a row filter change, over JPA. The DDL, the migrations, `schema.yml`, the semantic model, the query classes, the documents and the client do not (every file of a project compared, H2, PostgreSQL, Oracle and SQL
  Server, Java and Kotlin, also with `mapping: xml`): Hibernate's `@NotFound(IGNORE)`, which would have been one line, leaves the foreign key out of the tables Hibernate makes.
- Checked: over HTTP on H2, Hibernate 6.4.10, 6.6.53 and 7.2.25, Java and Kotlin, layered, ddd and hexagonal, with and without `@DynamicUpdate`: a read, a search, updates that name the card and that do not, `PUT /batch`, a move, a command, an update by a search and
  a change by hand, the key read from the table after each; the four kinds of an application's own code beside 3.1.0-rc5, with the same answers and as many statements. A project of 3.1.0-rc5 with rows generated again: no migration file for H2, PostgreSQL, Oracle or SQL Server, and on H2 the start with `ddl-auto=validate`, its rows read and changed.
  A required reference beside 3.1.0-rc5 in layered, ddd and hexagonal, Java and Kotlin: reads, searches and sorts with hidden rows among them, an application's own queries, and writes that name a hidden row, an unknown one or none. `HiddenKeysTest`
  on Hibernate 6.4.10, 6.6.53 and 7.2.25 and on both Boot versions: updates flushed twice, in a batch, with a version, merged, by a query and in a `StatelessSession`, an audited entity, the second-level cache. A value object plain, under a
  prefix, twice, in another value and in a list, Java on Spring Boot 3 and Kotlin on 4, also with `mapping: xml`: the key in the answer, and in the table after an update of another part, of all of it, and of the reference; the tables beside
  those of the version before. `HiddenRowsTest`, `HiddenReferenceTest`, `elasticore-behavior` `HiddenRowsTest` and, over JPA, `HiddenValuesTest` (layered) and `HiddenWholeValuesTest` (hexagonal, Java), both new.
- A key of several fields is said field by field (`seatHall`, `seatNo`) for a hidden row as for any other. In layered an update that sent one back wrote it into the other row: nothing, a 404 where that
  row is hidden, a 500 where the value was another. It is not written any more: the answer has the key the row keeps, and the build says that a request cannot point such a reference at another row.
- MyBatis, ddd and hexagonal: an update of a row whose `@snapshot` of the hidden row is still empty is a 404 as before, since the value is read then (guide).

#### A delete meets the rows a row filter hides
- Why: Hibernate puts the row filter into every query, so `@onDelete` did not see a post's hidden remarks, nor the cascade its hidden parts, and the foreign key they hold refused the delete with a 409 that names nobody.
- Now a hidden row counts as any other: `@onDelete(cascade)` and the members of a root (ddd, hexagonal; in layered a `@cascade` list) are removed with it, members of members too, `@onDelete(setNull)` clears the reference, and
  `@onDelete(restrict)` says how many rows there are and how many of them are hidden. The rows are asked for in SQL by the runtime (`PointingRows`), and removed through JPA. An entity in several tables (`InheritanceType.JOINED`) is left to the foreign key.
- When upgrading, layered over JPA: a delete the foreign key refused because of hidden rows removes them now. A service changes only where the entity that points, or a member, has a row filter.
- Checked: over HTTP on H2, Java and Kotlin, Hibernate 6.6 and 7.2, by the key and by a list of keys; `PointingRowsTest` on 6.4.10, 6.6.53 and 7.2.25, `OnDeleteTest`, `elasticore-behavior` `HiddenRowsTest`.

#### Files
- `HiddenRows`, `HiddenKeys`, `PointingRows`, `StoredReferences`, `ElastiCoreHiddenKeysAutoConfiguration` (new) and `Lookup` in the runtime libraries, `HiddenReference` (new), `MapperBaseRules`, `DddValueObjectRules`, `JpaEntityBaseRules`, `MembersByKey`, `DddReferenceRules`,
  `DddDeriveRules`, `OnDeleteRules`, `SourceCode`, `JpaSchemaReader`, `DdlRun`, `OrmMapping` (which writes a `@JoinColumns` to `orm.xml` now); and of the first entry
  `ClassLines` (new), `JpaEntityAnnotationRules`, `DddBehaviorRules`, `EntitySpec`, `SpecFactory`, `RulesGenRunner`, `OssieSemanticModelExporter`;
  annotation, env, rule and migration guides (en, ko); `elasticore-behavior` (`blueprint-hidden-rows`, `blueprint-hidden-values`, `blueprint-hidden-whole-values`).
