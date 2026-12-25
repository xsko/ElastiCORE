### Bug Fixes (ddd, hexagonal - an entity that extends one with rows of its own)

#### `FerryBoat: @extend(Vessel)` compiles and starts where `Vessel` is a root
- What happened: under ddd and hexagonal a root has a behavior class, and so has an entity that extends it. The child's `creation()` could not override the parent's (Java), or `settleOnLoad`, `settleOnPersist` and `creation` hid the parent's
  (Kotlin), and the mapper wrote the parent's closed fields through a protected setter. So the guide's own example of `@rollup` (`Album: @extend(Item) @rollup`) did not compile there. JPA and MongoDB; a parent with `@editable` was not affected.
- Now the child's creation writer extends its parent's, and the mapper writes the fields of both through it. What the parent keeps for itself, a request sets while the row is new, whichever class it is of.
- JPA: `@jpa:Inheritance(strategy = InheritanceType.JOINED)` on such a root is on the class with the table (`Vessel`), no longer on its mapped superclass (`VesselBase`). Hibernate 6.6 refuses to start with it there (`may not specify an '@Inheritance'
  mapping strategy`), and the project DDL did not see it and had one table for all.
- MongoDB: what the child does before a row is saved or deleted, it does after its parent's. Before, a child with an `@invariant` of its own lost its parent's, an `@editable` one too.
- When upgrading: a root that no entity extends does not change. `Vessel.java` is yours: the build merges the `@Inheritance` line into it, or says that it differs. The code 2.x generates does not change.
- Checked: `ExtendedRootTest`; 14 pairs of parent and child (with a DTO, without, `@editable`, `@rollup`, served or not) and 8 with lifecycles, invariants, members, events and defaults on either side, compiled in Java and Kotlin over JPA and MongoDB,
  and started on H2 over JPA; `elasticore-behavior` `InheritanceTest`.
- Files: `DddBehaviorRules.java`, `JpaEntityAnnotationRules.java`, `AggregateLifecycle.java`, `SpecFactory.java`, `EntitySpec.java`; annotation guide `@extend` (en and ko).
