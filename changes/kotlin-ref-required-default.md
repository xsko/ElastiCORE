### Bug Fixes (Kotlin, layered - `@ref` to a required field with a default)

#### A DTO's field that writes a required field with a default compiles
- Why: `title: string(20)! @default("t")` of a buyer is `var title: String` in Kotlin, and `buyerTitle: string(20) @ref(buyer.title)` in the DTO of a sale is nullable, so `to.buyer?.title = from.buyerTitle` did not
  compile (`inferred type is String? but String was expected`). The same for a part of a value object, the row's own (`@ref(site.town)`) or the related row's.
- Now `to.buyer?.title = from.buyerTitle!!`, behind the `hasValue(from.buyerTitle)` that stood there before. Other fields are written as they were.
- Checked: `RelatedRowWriteTest`; `elasticore-behavior` `RelatedRowTest`, whose model has such a field in every combination.
- Files: `MapperBaseRules`, `FieldSpec`.
