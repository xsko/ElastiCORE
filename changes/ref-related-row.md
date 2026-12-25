### Bug Fixes (DTO - `@ref` to a field of a related row)

#### A field of a related row reached by `@ref` is written only where the row's own API takes it
- `buyerTitle: string(30) @ref(buyer.title)` in the layered DTO of a sale, over JPA: what a request sends for it goes to the buyer where an update of the buyer writes the field, and is left out where it does
  not. The annotation guide lists the fields that are read alone. The mapper of the sale asks what the JSON of the buyer's own DTO takes and what its mapping writes, so a rule of the project that keeps a
  field out of the one keeps it out of the other. A row without a DTO and an API of its own is asked by the marks of its fields.
- A part of the row's own value object (`homeFee @ref(home.fee)`) is asked in the same way. One the value is made with (`@updatable(false)`) is written where it has none yet.
- **When upgrading:** a layered project over JPA whose clients change such a field of another row under the name a second DTO gives it: they send it to the row's own API (migration guide, "Smaller changes").
  Nothing else in the generated code changes: the repository's samples and the behaviour model are written as before. ddd and hexagonal read another aggregate's fields alone, MyBatis and MongoDB store the one
  row, and the 2.x-compatible output is 2.x's.
- Checked: `RelatedRowWriteTest` (a field of each kind, JPA, MyBatis and MongoDB, Java and Kotlin); `elasticore-behavior` `RelatedRowTest`, the stored rows read in every combination.
- Files: `WriteGuardRules.java`, `FieldAccess.java`, `MapperBaseRules.java`, `ControllerBaseRules.java`, `RulesGenRunner.java`, `SourceCode.java`, `EntitySpec.java`; annotation guide "@ref(fieldPath)", migration guide (en, ko).
