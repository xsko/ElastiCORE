### Bug Fixes (JPA - an entity that extends one with a table)

#### It starts on Spring Boot 3.3 and later
- Why: `Card: entity @extend(Payment)`, with `Payment` an entity of its own and nothing said of the inheritance, was generated with
  `@Table(name = "card")`. JPA keeps the rows of both in `payment`, as the generated DDL has them, and Hibernate from 6.5 on refuses the annotation:
  `Entity 'Card' is a subclass in a 'SINGLE_TABLE' hierarchy and may not be annotated '@Table'`. The project compiled and did not start.
- Now such a class says no table. The table, the columns and the `dtype` of the rows are what they were. An `@Index` on it is written on
  `Payment`'s table, where the DDL had it. With `@jpa:Inheritance(strategy=InheritanceType.JOINED)` or `TABLE_PER_CLASS` on the parent, and with
  `@rollup`, nothing changes.
- **When upgrading**: nothing moves, also where the application started before, on Spring Boot 3.2 (Hibernate 6.4). There was never a table `card`: a
  database the old code made and filled on Hibernate 6.4.10, by `ddl-auto=update` and by the generated DDL, has `payment` alone, with the columns of both,
  the `dtype` and the index of `Card`. The new code opened it with `ddl-auto=validate`, read those rows and stored more beside them. An `@table(...)` on such an entity was never used - Spring Boot 3.2 (Hibernate 6.4) overlooked it and kept the rows in
  `payment` - and is a DSL warning now: `Card: @table(tb_card) is not used`. A build with `-Pstrict` stops on it; take the word out.
- Checked: `SubclassTableTest`, Java and Kotlin, layered and hexagonal. The old code was started on Hibernate 6.4, 6.5 and 6.6, and the new on each of
  them, with a row stored.
- Files: `JpaEntityAnnotationRules`, `SpecFactory`, `EntitySpec`; annotation and migration guides.
