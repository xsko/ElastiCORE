### Bug Fixes (lists of values, lists of value objects, arrays)

#### A list of values is stored
- Why: `tags: List<String>` in an entity was in its DTO, and the mapper copied it neither way: a create answered 200 and stored nothing of it. `List<string>`, in the DSL's own type, did not compile
  in an entity, nor in a search DTO that reads it through a path (`@ref(shelves.label) @search(eq)`).
- Now the mapper copies it both ways, in Java's type wherever it stands. The DTO has a list of its own, so an answer is written with `spring.jpa.open-in-view: false` too.

#### The DDL has the table of a list of codes as Hibernate reads it
- Why: `moods: List<Mood>` with `@db(code)` got `code TINYINT` in the generated DDL where the enumeration is stored as its code, and in Kotlin no table at all: the application did not start on that DDL.
- Now the column has the type the enumeration is stored in, `code VARCHAR(255)`, and Kotlin has the table.

#### A list of value objects is a table of its own, and a request writes it
- Why: `spots: List<Pin>` over JPA was `@Embedded` alone, and the application did not start on the generated DDL, which had no table for it. With `@jpa:ElementCollection` and `@dtype(List<PinDTO>)` the
  answers showed the list, and a request wrote nothing of it - 2.x writes it - because the mapper took it for the rows of another entity. The layered MongoDB code and a value of another domain
  did not compile. In hexagonal Java the list had no setter.
- Now the class says `@ElementCollection`, the DDL has `place_spots`, and what the DTO holds with `@dtype(List<PinDTO>)` is written as it is sent, in every architecture over JPA and MongoDB.
  Without it the list is in no DTO, and the build says what to write: `Place.spots: a list of value objects is in no DTO by itself, ...`. MyBatis stops the build, as before.
- The table of such a list has the unique index of a `@unique` part (`uk_place_spots_no`, one over the entries of all rows) and the foreign key of a relation in the value; the project DDL
  had neither, also where you wrote `@jpa:ElementCollection` yourself. MongoDB declares the index on the document; it does not refuse a number twice in one document.

#### An array without a column says what to write
- Why: `tags: string[]` got no column in the generated DDL, with `no column type for String[] - left out` and no way on. `string(20)[]` was read as one `string(20)`, without a word.
- Now the message names it: `keep it in one text column: @jpa:Convert(converter=io.elasticore.springboot3.util.StringArrayConverter.class)`. A length on an array is said.
- **When upgrading:** a list of value objects you store in your service is now written by the request too, where the DTO holds it. Over JPA the next migration adds the table of a list that had none,
  and to one that was there the index and the key above. It has the change of `code` of a list of codes as a comment to review;
  where Hibernate made that table, the column is right already.
- Checked: `SeveralValuesTest`, `MaskedValueObjectTest`, `AnnotationWordsTest`; over HTTP on H2, layered, ddd and hexagonal, Java and Kotlin; MongoDB generated and compiled; `elasticore-behavior`
  `ValueObjectPartsTest`, `ListsTest`.
- Files: `MapperBaseRules`, `JpaEntityBaseRules`, `JpaSchemaReader`, `DddReferenceRules`, `MyBatisMapperMemberRules`, `SpecFactory`, `AnnotationWords`
