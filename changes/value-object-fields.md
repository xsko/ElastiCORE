### Bug Fixes (value objects - the columns of an `@embeddable`)

#### What a value object inherits is stored, in every place it is embedded
- Why: the fields a value object takes over from the one it extends (`Site: entity @embeddable @extend(Spot)`) were stored nowhere, and
  every answer had `null` for them, after a 200. JPA reads what a class inherits off a mapped superclass alone, and `Spot` was
  `@Embeddable`; the generated DDL had no column for them either. The MyBatis mapper and its DDL read the value's own fields, so there those of
  an `@abstract` parent were lost as well. In Kotlin such a value did not compile under MyBatis and MongoDB: no compiler plugin opens the parent.
  An entity that embeds the parent itself (`kiosk: Spot`) got, from Hibernate 6.6 on, the child's columns and a `kiosk_dtype`: on the
  generated DDL it did not start, and embedding the parent twice it started nowhere.
- Now a value object another one extends is written `@MappedSuperclass` (Kotlin: `open class`), and can still be embedded by itself. The
  overrides of `@embedded(prefix)`, the DDL and `orm.xml`, the MyBatis XML, the naming dictionary, the TypeScript type and the request of
  the contract tests have the inherited fields, encrypted and money ones included. A parent of an optional value keeps its columns
  nullable, as the value does.
- In ddd and hexagonal Java the value has a constructor with all its values, its own first (`new Site(city, spotNo, fee)`; the one with its own
  alone stays), `withFee(...)` answers a `Site`, and two values are equal where what they inherit is, too - in Kotlin as well. A value
  object that holds a list no longer fails to compile there: the with-methods left the list out of the constructor's call.
- MyBatis stops the build for a value object that extends an entity with a table: `base: Place extends Frame, which is no value object
  (@embeddable) and not @abstract`.
- A value declared in an `@abstract` parent of the entity (`base: Place @embedded(base)`) stopped the build under MyBatis and MongoDB:
  the derived search asked for the whole value. It is no longer derived there; a search DTO that declares the whole value still stops the
  build. JPA keeps its property.

#### A value object inside a value object, behind a prefix
- Why: the override was named after the inner object (`name = "geo", column = "home_geo"`), which JPA ignores: its columns had no prefix,
  the generated DDL had one column `home_geo` no one read, and a value embedded twice did not start (`Column 'lat' is duplicated`).
- Now each field is overridden by its path: `name = "geo.lat", column = @Column(name = "home_lat", ...)`, and `home_pos_lat` for
  `pos: Geo @embedded(pos)`. The DDL reads the same names, the naming dictionary names and checks them, and the semantic model
  has the columns, which it left out - not those of an inner value marked `@sensitive`. MyBatis stops the build, as before.
- In layered JPA such a value was left out of every answer and stored by no create, only by an update: each value took one of the two
  levels the mapper follows nested rows. A value lies in the columns of its row and takes none (`MappingContext.forValue()`, new in
  the runtime); the same holds for a value of a row shown inside another.

#### An override of `@embedded(prefix)` says the whole column
- Why: an `@AttributeOverride` replaces the field's `@Column`, and said its name alone (since #572 the length of an encrypted one). Where Hibernate
  makes the tables, `decimal(12.5)` and `money(10.3)` became `numeric(38,2)`: 3.23456 was read back as 3.23, 12.125 as 12.13. A `string(500)` had
  255 characters and a `text` too, and a longer value answered 409.
- Now it says what the field's own does: length, precision and scale, `columnDefinition`, `updatable = false`. Not `nullable` and not `unique`:
  no prefixed column of Hibernate's has been either, and NOT NULL would refuse a row without the value.
- The generated DDL, `schema.yml` and the migrations were right and are the same bytes: compared before and after for the samples and
  for a value with every kind of field, on the four databases.
- `@updatable(false)` on a part of a value is kept by the UPDATE of MyBatis, which wrote it.
- A `@formula` of a value reads the columns without the prefix - `upper(city)` answered the city of another value of the row - and nothing can
  rename it there. A DSL warning says so: `[Shop] Store.home @embedded(home): the @formula of Place.loud reads the column city, which is
  home_city here`.

- **When upgrading:** the text of the overrides changes on the next generation. With the generated DDL or a schema of your own the next
  migration adds the columns of the inherited fields, empty, and lists a `home_geo` to drop; nothing else changes. Where Hibernate made the tables
  (`ddl-auto`), `update` widens and renames nothing: widen the decimals (`ALTER TABLE ... TYPE numeric(12,5)`; values already
  rounded are lost), rename the columns that get their prefix (`memo` -> `home_memo`, `lat` -> `home_lat`), and drop `spot_dtype`, which is NOT NULL
  and which nothing fills any more. The migration guide, "Value objects: inherited fields and prefixed columns", has the statements. The
  libraries have to be of the same version, as always: the mapper calls `MappingContext.forValue()`.
- The 2.x generator and the 2.x-compatible output write what they did.
- Checked: `ValueObjectFieldsTest` (new), `PhysicalNamesTest`, `JpaEntityGapCoverageTest`, `MappingContextTest` (new); over HTTP on H2, with the
  rows read by JDBC: `elasticore-behavior` `ValueObjectTest` (JPA and MyBatis x Java and Kotlin x layered and hexagonal; MongoDB on CI).
  Every kind of field - text, number, date, money, quantity, an enumeration by code, by name and by ordinal, boolean, json, clob,
  `@encrypt`, `!`, `@column`, `@formula` - own and inherited, embedded plainly, with a prefix, twice and in an `@abstract` parent, with and without
  `@dto`: 36 combinations of store, language and architecture generated and compiled, the 24 of JPA and MyBatis run. The mapping
  was tried on Hibernate 6.5, 6.6 and 7.4.
- `EncryptFieldTest.onlyAnEncryptedFieldsOverrideSaysMoreThanItsName` held the short text and is replaced by
  `anEncryptedFieldsOverrideIsAsLongAsTheCiphertext`.
- Files: `ValuePart.java` (new), `EntitySpec.java`, `SpecFactory.java`, `JpaEntityBaseRules.java`, `JpaEntityAnnotationRules.java`,
  `JpaSchemaReader.java`, `PhysicalNames.java`, `OssieSemanticModelExporter.java`, `MyBatisSql.java`, `MyBatisMapperRules.java`,
  `SearchDtoBaseRules.java`, `MapperBaseRules.java`, `DddValueObjectRules.java`, `DddKotlinValueObjectRules.java`, `KotlinEntityFileRules.java`,
  `ContractTestSource.java`, `RulesGenRunner.java`, `MappingContext.java`; annotation and migration guides (en, ko).
