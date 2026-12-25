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
- After it wrote the classes the build reads the table of every list of theirs off them, as Hibernate does, and stops where the names the generator gives bring two lists into one table: it says both, and
  to hold the list on the entity or to give each place a value type of its own. It asks the classes of the domains and modules it wrote, not those of the others.
- Two lists whose table the DSL names itself (`@jpa:JoinTable`, `@jpa:CollectionTable`) build as before. A DSL warning says they are the same rows, `Store.tags and Store.sorted are the same rows of
  table store_tags`, unless a condition tells the rows apart (`@jpa:SQLJoinTableRestriction`) or they are one relation seen from its two ends, as `friends` and `friendOf` are.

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
  its rows, and the build's own words are compared with the tables Hibernate uses: Hibernate 6 and 7, annotations and `orm.xml`. Each build runs a sample of them, `ELCORE_NIGHTLY=true` all.
- Checked too: `ValueListTablesTest`, `HierarchyDdlTest`, `DdlMigrationTest` (rows on H2 before and after each rename, there and back), `ValueObjectColumnsTest`, `PhysicalNamesTest`; written, read and written again over HTTP on H2 on the
  generated DDL, ddd and hexagonal, Java and Kotlin, annotations and `mapping: xml`, with a naming dictionary and without; the overrides alone on Hibernate 6.4, 6.6, 7.2 and 7.4; `elasticore-behavior`
  `ReferenceInValueTest`, and a value that takes over a field of every type.
- Files: `ValueLists`, `JpaEntityBaseRules`, `JpaEntityAnnotationRules`, `JpaSchemaReader`, `OrmMapping`, `SchemaDiff`, `Schema`, `Table`, `Database`, `ListTables`, `RulesGenRunner`, `PhysicalNames`, `ValuePart`, `SpecFactory`,
  `ValueObjectBoundaryRules`, `DddReferenceRules`, `DddCollectionRules`; annotation guide, migration guide
