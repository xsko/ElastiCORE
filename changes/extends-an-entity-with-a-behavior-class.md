### Bug Fixes (ddd, hexagonal - an entity that extends one with rows of its own)

#### `FerryBoat: @extend(Vessel)` compiles and starts where `Vessel` is a root
- What happened: under ddd and hexagonal a root has a behavior class, and so has an entity that extends it. The child's `creation()` could not override the parent's (Java), or `settleOnLoad`, `settleOnPersist` and `creation` hid the parent's
  (Kotlin), and the mapper wrote the parent's closed fields through a protected setter. So the guide's own example of `@rollup` (`Album: @extend(Item) @rollup`) did not compile there. JPA and MongoDB; a parent with `@editable` was not affected.
- Now the child's creation writer extends its parent's, and the mapper writes the fields of both through it. What the parent keeps for itself, a request sets while the row is new, whichever class it is of.
- JPA: `@jpa:Inheritance`, `@jpa:DiscriminatorColumn` and `@jpa:DiscriminatorValue` on such a root are on the class with the table (`Vessel`), no longer on its mapped superclass (`VesselBase`).
- A root that no entity extends keeps `@jpa:DiscriminatorColumn` and `@jpa:DiscriminatorValue` where they were: there is nothing to tell apart, and on the class with the table Hibernate would ask for the column.
- The project DDL has the column `@jpa:DiscriminatorColumn(name = "kind")` asks for also where no entity extends the root, and in a `JOINED` root, as Hibernate does. Layered too, where the application with the project DDL failed at
  its first row: `Column "KIND" not found`.
- MongoDB: what the child does before a row is saved or deleted, it does after its parent's. Before, a child with an `@invariant` of its own lost its parent's, an `@editable` one too.
- When upgrading, `@jpa:Inheritance(strategy = InheritanceType.JOINED)` moves no row. Hibernate 6.5 and later (Spring Boot 3.3 and later, and 4) did not start with it on the mapped superclass (`Mapped superclass 'VesselBase' may not specify an
  '@Inheritance' mapping strategy`). Hibernate 6.4 did, and had a table for each class already, as it has now. Only the project DDL was wrong: it had one table for all, with a `dtype` that is `NOT NULL` and that the application does not fill.
- When upgrading, `@jpa:DiscriminatorColumn(name = "kind")` and `@jpa:DiscriminatorValue("P")` **change what the rows need**, for a root that other entities extend. On the mapped superclass every Hibernate took them for nothing, and the rows are told
  apart by the column `dtype` and the name `Vessel`; now the application reads `kind` and `P`. The build says so once, when it moves the lines, with the statements that change the rows:
  `ALTER TABLE vessel RENAME COLUMN dtype TO kind; UPDATE vessel SET kind = 'P' WHERE kind = 'Vessel'`. With `ddl { migration }` the next migration adds an empty `kind`: write the statements there in place of it.
- Otherwise a root that no entity extends does not change. `Vessel.java` is yours: the build puts the lines above the class, your edits stay. The code 2.x generates does not change.
- Checked: `ExtendedRootTest`; 14 pairs of parent and child (with a DTO, without, `@editable`, `@rollup`, served or not) and 8 with lifecycles, invariants, members, events and defaults on either side, compiled in Java and Kotlin over JPA and MongoDB,
  and started on H2 over JPA; `elasticore-behavior` `InheritanceTest`. The projects 3.0.261221 and 3.1.0-rc5 write, each run with Hibernate 6.4.10, 6.5.2, 6.6.15, 6.6.53 and 7.2.25 and their tables read; the files of an rc5 project, edited and
  not, generated again; rows as rc5 leaves them changed with the two statements and read by the upgraded application (6.6.53, 7.2.25).
- Files: `DddBehaviorRules.java`, `JpaEntityAnnotationRules.java`, `JpaSchemaReader.java`, `RulesGenRunner.java`, `AggregateLifecycle.java`, `SpecFactory.java`, `EntitySpec.java`; annotation guide `@extend` (en and ko).
