### Bug Fixes (DSL - `Set` and `Map`)

#### An entity's field of a type the DSL does not have stops the build at its line
- What happened: the DSL guide listed `Set<T>` and `Map<K,V>` among the collections. Neither compiled in an entity, in Java over any store and in Kotlin over JPA: `cannot find symbol class Set`, or an unknown type in the query class.
  The build warned of an `unresolved type 'Set'` and did not say what to write. Over MyBatis it advised to keep the domain on JPA, which has no such field either. `HashMap` alone did not compile in Kotlin.
- Now the build stops, with the file and the line: `[shop] Order.extra: the DSL has no type Set, and the code would not compile - write List<String>`; for a map, a list of a value object that has the key and the value.
- Kotlin over MongoDB compiles such a field with its types said (`Set<String>`), and goes on doing so. A DTO leaves one out, as before. The warning says what to write there too. A class by its full name (`model: java.util.Map` in a DTO) is written as it is;
  in Kotlin it needs its types (`java.util.Map<String,Object>`), and the build stops where it has none.
- When upgrading: no project whose code compiled stops. `HashMap` alone in Java, an entity or an enumeration of the project called `Set` or `Map`, and the arrays (`string[]`, `int[]`) are as they were. The code 2.x generates does not change.
- Checked: `CollectionTypesTest`; 19 types in an entity and 11 in a DTO generated and compiled, Java and Kotlin; `Set`, `Map` and `HashMap` with 3.1.0-rc5 too, where no Java entity with a `Set` or a `Map` compiled over any store.
- Files: `CollectionTypes.java` (new), `BaseFieldType.java`, `MyBatisSql.java`, `RulesGenRunner.java`; DSL guide 3 and migration guide (en and ko).
