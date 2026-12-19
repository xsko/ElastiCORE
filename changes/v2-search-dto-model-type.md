### Bug Fixes (2.x-compatible output - what 2.x writes, issue 475)

#### A search DTO field with `@dtype` keeps the model's type in the 2.x-compatible output
- Why: the `srchdto-type` rule (`SearchDtoBaseRules`) declared a search DTO field with its `@dtype` in the
  2.x-compatible output too. 2.x declares every search property with the model's type (`SearchDtoSrcFilePublisher`).
  A field an `@extend` child inherits from `bizInfo: BusinessInfo @Embedded @dtype(BusinessInfoDTO)` was
  `private BusinessInfoDTO bizInfo;` in the child's search DTO, with an `import ...dto.*;` 2.x does not write; in 2.x
  it is `private BusinessInfo bizInfo;`. A 2.x project moving to `elcore3` with `output = 'v2'` saw the type of the
  property change.
- After: in the 2.x-compatible output the rule leaves the model's type, and the search DTO's import list takes the
  packages of the model types, as 2.x's does (`SpecFactory.collectShadowImports`; only the 2.x-compatible file rules
  read that list). The file is the one 2.x writes. So is a `@dtype` of another base type:
  `code: string(20) @dtype(Integer)` is `private String code;` where it was `Integer`, as 2.x writes it.
- Not changed: the 3.0 Java and Kotlin search DTOs.
- Checked: `SearchDtoTest.dtoType_compatibleOutputKeepsTheModelType` (a field a search DTO declares itself,
  `bizInfo: BusinessInfo @dtype(BusinessInfoDTO) @search(eq)`, is `private BusinessInfo bizInfo;` in the
  2.x-compatible output and `private BusinessInfoDTO bizInfo;` in the 3.0 one) fails without the fix, and so does
  `BaseTypeDtypeTest.jpaSearchesByTheModelTypeButABareSearchKeepsItsText`, which now asserts the 2.x-compatible
  `String code` (the 2.x generator writes `private String code;`). The issue's `SupplierSrchDTO` is the 2.x
  generator's file (`InheritedKeyTest.theIssuesModelWritesWhat2xWrites`, with the mapper change). `elcoreRulesCheck
  -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra. The same change is on
  `main` (#492).
- Files: `SearchDtoBaseRules.java`, `SpecFactory.java`, `SearchDtoTest`, `BaseTypeDtypeTest`.
