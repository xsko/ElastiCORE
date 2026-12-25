### Bug Fixes (lists in value objects, JPA)

#### A list in a value object has a table in each place the value is
- Why: JPA names the table of a list after the entity and the list. An entity with a value twice (`home` and `work`, both a `Place` with `helpers: List<Clerk> @ManyToMany`) had one table
  for both lists: each read the rows of both, and every save wrote them again. So did a value and the entity where both have a list of the name.
- Now each has its own, named by the prefix as its columns are: `store_home_helpers`, `store_work_helpers` - in the entity (`@AssociationOverride` with a `@JoinTable`), its `orm.xml`, the DDL and
  the migrations. It holds for a value inside a value, for the values of an `@abstract` class, and with a naming dictionary, which names these tables now. The build says which tables it
  made. A value an entity has once keeps `store_helpers`.
- JPA has no word for a list of codes, of plain values or of value objects there. With the value twice in one entity the build stops, and names the two lists. It stops for a list of values
  that hold a list themselves too, on which Hibernate did not start.
- A list of codes in a value object two entities have, or in an `@abstract` class two extend, was one table named after that class. Its foreign keys to both refused every row (409). Each entity has
  its own now, `store_roles` and `desk_roles`; with one entity the name is what it was, `place_roles`.
- Under a prefix the DDL has the column the entity says for such a list, `home_roles`; it had `code`, and the application did not start with `validate`.
- **When upgrading:** the next migration creates the new tables. The rows of the one table are to be divided by hand, or entered again (migration guide, 3.0 -> 3.1).

#### A value object takes over a list of references from an `@abstract` class
- Why: `helpers: List<Clerk> @ManyToMany` in the `@abstract` class a value object extends did not compile, in ddd and hexagonal, Java and Kotlin.
- Now the Java class lets the classes below set the list, and none else; in Kotlin the value has the type of the class above.
- Checked: `ValueListTablesTest`, `ValueObjectColumnsTest`, `PhysicalNamesTest`; written, read and written again over HTTP on H2 on the generated DDL, ddd and hexagonal, Java and Kotlin, annotations and
  `mapping: xml`, with a naming dictionary and without; layered starts on it; `elasticore-behavior` `ReferenceInValueTest`.
- Files: `ValueLists`, `JpaEntityBaseRules`, `JpaEntityAnnotationRules`, `JpaSchemaReader`, `OrmMapping`, `PhysicalNames`, `ValuePart`, `SpecFactory`, `ValueObjectBoundaryRules`, `DddReferenceRules`,
  `DddCollectionRules`; annotation guide, migration guide
