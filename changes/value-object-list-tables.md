### Bug Fixes (lists in value objects and @abstract classes, JPA)

#### A list has a table in each place its value object is
- Why: JPA names the table of a list after the entity and the list. An entity with a value twice (`home` and `work`, both a `Place` with `helpers: List<Clerk> @ManyToMany`) had one table
  for both lists, and each read the rows of both. So did a value and the entity where both have a list of the name.
- Now each has its own, named by the prefix as its columns are: `store_home_helpers`, `store_work_helpers` - for a list of references, of codes, of plain values and of value objects, in the entity
  (`@AssociationOverride` with a `@JoinTable`), its `orm.xml`, the DDL and the migrations; for a value inside a value and the values of an `@abstract` class too. A naming dictionary names the join
  tables of a value's references now. The build says which tables it made. A value an entity has once keeps the names it had.
- What stops the build, with the two lists named: a table the DSL names itself on the value (`@jpa:CollectionTable`), once for two places; two such lists in one value with `mapping: xml` on Spring
  Boot 4, for Hibernate 7 reads one table alone of a value from `orm.xml`; and a list of values that hold a list themselves, on which Hibernate did not start.
- A list of codes in a value object two entities have, or in an `@abstract` class two extend, was one table named after that class, whose foreign keys to both refused every row (409). Each entity has
  its own now, `store_roles` and `desk_roles`; with one entity the name is what it was, `place_roles`.
- Under a prefix the DDL has the column the entity says for such a list, `home_roles`; it had `code`, and the application did not start with `validate`.
- After it wrote the classes the build reads the table of every list of theirs off them, as Hibernate does, and stops where two lists meet in one table the DSL names on neither, or in one the generator named for a
  further place of a value. It says both, and what to write: `Give StoreHome.items a table of its own: @jpa:JoinTable(name="...")`; where neither is an entity's own list, to hold the list on the entity or to give each
  place a value type of its own. It asks the classes of the domains and modules it wrote, not those of the others.
- `homeItems: List<Clerk> @ManyToMany` in `Store` and `items` in `StoreHome` are such a pair without a value object: JPA calls both tables `store_home_items`. In 3.1.0-rc5 no row could be stored in either on the
  generated DDL (`NULL not allowed for column "STORE_HOME_STORE_HOME_ID"`), and with `ddl-auto` the application did not start.
- Two lists in a table the DSL names (`@jpa:JoinTable`, `@jpa:CollectionTable`) build as before, also where one of them has that name from JPA, with a DSL warning of what comes of it. With the same columns: `Store.tags and
  Store.sorted are the same rows of table crew: give one a @jpa:org.hibernate.annotations.SQLJoinTableRestriction("...") or a table of its own` - unless one has a condition, or they are one relation seen from its two
  ends, as `friends` and `friendOf` are. With a column each, as JPA names them, or as lists of two entities: `Desk.helpers and Store.helpers both write table crew, and each leaves out a column of the other that is NOT NULL
  (desk_desk_id, store_store_id), so no row can be stored in either. Give Store.helpers a table of its own: @jpa:JoinTable(name="...")`. It was so in 3.1.0-rc5; a table of your own making whose columns take `NULL` works.

#### `@jpa:CollectionTable` on a list of codes names its table
- Why: `roles: List<Role> @jpa:CollectionTable(name="own_roles")`, with `Role` an enumeration, had the generator's annotation and yours, and did not compile: `CollectionTable is not a repeatable annotation type`,
  in 3.1.0-rc5 too. It is what the build says to write where two lists of codes get one table by themselves (`Store.homeRoles` and `StoreHome.roles`, both `store_home_roles`).
- Now yours takes the place of the generator's, as on a list of value objects: in the class, with `mapping: xml` too, the DDL and the migration, which renames the table with its rows. So do `@jpa:ElementCollection` and
  `@jpa:Column`. Without `joinColumns` the key's column is the one JPA names, `store_home_store_home_id`, and no longer `map_seq`. A naming dictionary leaves such a table as you named it.
- Checked: `ValueListTablesTest`, `PhysicalNamesTest` and `ListTablesOnHibernateTest`, which does what the build says for a pair of codes as for the other kinds, on Hibernate 6 and 7. The pair does not compile on
  3.1.0-rc5; now it is stored, read and changed over HTTP on the generated DDL in hexagonal, layered (Java) and ddd (Kotlin), with `mapping: xml` too, and in `elasticore-behavior` `CodeListTest`. With MyBatis the build
  stops at a list of codes, as before; MongoDB keeps the list in the document and leaves the annotation out.

#### Kotlin: the columns you give a list's table are in the DDL
- Why: in Kotlin an annotation inside another has no `@`, `@jpa:JoinTable(name="crew", joinColumns=[jakarta.persistence.JoinColumn(name="store_id")])`. Written with its package it was not read, so the DDL and `orm.xml`
  had JPA's column, `store_store_id`, beside a class that says `store_id`, and the application did not start on that DDL.
- Now they have the column you wrote, as in Java. The next migration adds it and has the `DROP COLUMN` of JPA's as a comment to review.
- Checked: `ValueListTablesTest` (`theColumnsOfAJoinTable`, Java and Kotlin, annotations and `orm.xml`); a hexagonal Kotlin application starts on its DDL with `validate` (H2); the migration after a history of 3.1.0-rc5.

#### The table of a list is renamed, with its rows, when its name changes
- A second entity on the `@abstract` class, or a second place for the value, gives the table another name. The migration renames it, its columns and its keys, on the four databases, with the audit table of an
  `@audited` entity; the rows stay the first one's. `schema-state.json` says for each such table which list it is. Where an earlier release kept the rows of two entities in one table, the statements that copy them are in
  the migration as a comment to review.
- Without migrations the build that changes the name says so once, with the names of before and now.
- **When upgrading:** migration guide, 3.0 -> 3.1.

#### `mapping: xml`: the tables of a value from an `@abstract` class are said on the entity
- Why: an entity with behaviour of its own is two classes, `Store` and the generated `StoreBase`, and `orm.xml` had the overrides on the second, where its schema has none: Hibernate did not read the file.
- Now they are in the entity's element.

#### Under `TABLE_PER_CLASS` no foreign key refuses the rows of the classes below
- Why: rows of an entity that others extend with tables of their own lie in those tables too. The generated DDL had a foreign key at the one table for its lists and for a relation to it, which refused a list,
  or a reference, of an entity further down. Hibernate makes none.
- Now the DDL has none either; the next migration drops those there are.

#### A value object takes over a list from an `@abstract` class
- Why: `helpers: List<Clerk> @ManyToMany` in the `@abstract` class a value object extends did not compile in ddd and hexagonal, Java and Kotlin, and in layered Java the type of an inherited list was not imported.
- Now the Java class lets the classes below set the list, and none else; in Kotlin the value has the type of the class above; and what a value says over an inherited field imports the field's type.
- Checked: `ListTablesOnHibernateTest` has every form of such a list, 167 for each kind: where it is declared (in the value, one and two classes above it, in a value of the value, three deep) by how it is held
  (once, twice, in two entities, beside a list of the name, from a class above, in an heir under each strategy, with a key of two fields). On the generated DDL one place is written and every other has to keep
  its rows, and the build's own words are compared with the tables Hibernate uses: Hibernate 6 and 7, annotations and `orm.xml`. Each build runs a sample of them, `ELCORE_NIGHTLY=true` all. It also takes the line
  the build says to write of two lists in one table, in a warning or where it stops, puts it into the model, compiles it and writes both lists.
- Checked too: `ValueListTablesTest`, `HierarchyDdlTest`, `DdlMigrationTest` (rows on H2 before and after each rename, there and back), `ValueObjectColumnsTest`, `PhysicalNamesTest`; written, read and written again over HTTP on H2 on the
  generated DDL, ddd and hexagonal, Java and Kotlin, annotations and `mapping: xml`, with a naming dictionary and without; the overrides alone on Hibernate 6.4, 6.6, 7.2 and 7.4; `elasticore-behavior`
  `ReferenceInValueTest`, and a value that takes over a field of every type.
- Files: `ValueLists`, `JpaEntityBaseRules`, `JpaEntityAnnotationRules`, `JpaSchemaReader`, `OrmMapping`, `SchemaDiff`, `Schema`, `Table`, `Database`, `ListTables`, `RulesGenRunner`, `PhysicalNames`, `ValuePart`, `SpecFactory`,
  `ValueObjectBoundaryRules`, `DddReferenceRules`, `DddCollectionRules`; annotation guide, migration guide
