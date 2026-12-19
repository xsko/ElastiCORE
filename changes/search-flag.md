### New Features (search - `@searchFlag`)

#### `@searchFlag(<property>, <condition>)` - a yes-or-no search condition: one `Boolean` the request sends
- Why: "loans not yet returned", "orders without a memo", "only overdue loans", "loans with no items" are checkboxes
  on a search screen. `@search(isnull)` covered only the first, took the field's own condition away and named the
  property itself; a boolean or a collection was written by hand in the service with `Q`/`Op`.
- Now: `@searchFlag(notReturned, isNull)` adds `Boolean notReturned` to the entity's search DTO (the `@expose` one
  and a declared `@searchable(entity=X)` one alike): absent - no condition, `true` - the condition, `false` - its
  pair. Conditions, any case: `isNull`/`isNotNull`, `isTrue`/`isFalse` (a boolean), `isEmpty`/`isNotEmpty` (a to-many
  relation). The field keeps its own search; the annotation repeats; the flag follows its field in the DTO, or the
  last field when the DTO does not hold its field (a relation, a collection).
- Generated: JPA `toSpec`, Java and Kotlin, every architecture (`c.isNull(r.get("returnedDate"))` and the five
  others; a relation whose key the row holds by that key, `c.isNull(r.get("holder"))`); the TypeScript client
  (`notReturned?: boolean`); MyBatis `IS NULL`/`IS NOT NULL`, a boolean bound as `jdbcType=BOOLEAN`, a collection as
  `NOT EXISTS (SELECT 1 FROM loan_item sf WHERE sf.loan_loan_id = t.loan_id)` without `@deleted` members; MongoDB,
  Java and Kotlin, `is(null)` (a missing field too), `ne(null)`, `is(true)`, and for an array of members `is(null)` or
  `size(0)` - on a value, an embedded value, a reference or its flattened id (`@ref(product.productCode)`).
- Misuse is a DSL warning and the flag is left out, the build goes on (`[Library] Book.title: @searchFlag(noTitle,
  isNull) is left out - title is required (!), so it is never empty.`): no name or condition, an unknown condition,
  a name that is taken, starts with a capital, or is a Java/Kotlin keyword, an OGNL operator (`and`, `or`) or a name
  of the generated search code (`searchDTO`, `sp`, `r`, `q`, `c`, `s`); `isNull`/`isNotNull` on the key, a `!` field,
  a list or a relation whose key the other table holds (`@OneToOne(mappedBy="holder")` - put it on the other side);
  `isTrue`/`isFalse` off a boolean; `isEmpty`/`isNotEmpty` off a to-many relation; a flag of an entity no search DTO
  searches; under `mode: mybatis` what the XML has no column for (an embedded value as a whole, a collection without
  `mappedBy` or of a many-column key), under `mode: mongo` a path not stored in the document.
- A flag the MyBatis XML or the MongoDB Criteria cannot ask is left out of the search DTO and the TypeScript client
  too, not only of the query: declared, a request that sent it beside another condition was searched - or updated
  or deleted by condition - by that other condition alone. The runner hands the search DTO's spec the entity it
  searches, related as the query reads it (`EntitySpec.searchedEntity`), and `SearchFlags` asks the mapper
  (`MyBatisMapperRules.asksFlag`) or the repository (`MongoRepositoryRules.asksFlag`).
- 2.x: the 2.x generator and the 2.x-compatible output (`output = 'v2'`) write no flag and say so with a DSL warning.
  A model without `@searchFlag` generates what it did.
- `@search(isnull)` is deprecated - still generated, with a notice under the deprecated DSL that `-Pstrict` does not
  count (its heading, on the console and in `validate.md`, is now `[elcore3] Deprecated DSL - still generated (a
  notice: -Pstrict does not count it):`). The notice advises `@searchFlag(<field>Empty, isNull)` only where the flag
  is taken, and says what the DTO gains: `... placed after returnedDateFrom and returnedDateTo - under @expose the
  field then searches by its type as well, so the search DTO gains returnedDateFrom and returnedDateTo.` Where the
  flag would be refused it says why instead (`... cannot take its place - title is required (!), so it is never
  empty.`). The MyBatis and MongoDB templates' `deliveredAt @search(isnull)` became `@searchFlag(deliveredAtEmpty,
  isNull)`; their search DTO gains `deliveredAtFrom`/`To`.
- Checked: `SearchFlagGenerationTest` (15 tests) generates projects through `RulesGenRunner`: the DTOs, every
  condition and its pair in JPA Java/Kotlin, TypeScript, MyBatis layered/hexagonal and MongoDB Java/Kotlin, a
  reference's flattened id under MongoDB, every misuse, the inverse one-to-one in every mode, a flag the query cannot
  ask (an embedded value under MyBatis, a collection of another collection's documents under MongoDB: kept by JPA,
  left out of the Java and Kotlin search DTO, the TypeScript client and the query; an enumeration's flag kept), the
  2.x-compatible output, the notice with and without its advice, and the replacement against `@search(isnull)` - the
  same condition in every mode, the whole DTO equal but for the two range properties. Over HTTP:
  `elasticore-template-ddd` and `elasticore-template-kt` (`SearchFlagApiTest`: `topLevel` on a many-to-one,
  `childless` on a collection; true, false, absent, both), `elasticore-template-kt` a ticket whose only entry was
  taken out (kept as `@deleted`) has no entries (`noEntries`), `elasticore-template-mybatis` on H2
  (`deliveredAtEmpty`, `hasMemo`, `noOrders` on a collection, `inactive` isFalse on a boolean).
  `elasticore-template-mongo`/`-kt-mongo` (`noProduct` on a reference, `noLines` on the array) generated and
  compiled; their tests need Docker (CI). `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED,
  `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `SearchFlags` (new), `SourceCode`, `SearchDtoBaseRules`, `MapperSpecRules`, `MyBatisSearchRules`,
  `MyBatisMapperRules`, `MongoRepositoryRules`, `MongoKotlinRepository`, `AbstractModelLoader`, `EntitySpec`,
  `DeprecatedDsl`, `RulesGenRunner`; tests `SearchFlagGenerationTest`, `SearchFlagAnnotationTest` (new),
  `DeprecatedDslTest`; the ddd, kt, mybatis, mongo and kt-mongo templates' models and tests; annotation guide (3.2,
  3.4.1, 3.4.2 new, 3.8, 8), DSL, dev and env guides - en and ko.
