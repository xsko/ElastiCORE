### New Features (runtime `@Mask` - shapes with options, a class of the project's own, lists only)

#### `@Mask` takes options: `DIGITS(head, tail)`, `PARTS(separator, keep)`, `ALL`, `using` and `scope = MaskScope.LIST` (#355, #392)
- Why: the six shapes (`PHONE`, `EMAIL`, `NAME`, `PLATE`, `CARD`, `RRN`) did not cover an account number by its last
  four digits, a resident number split another way, a detail address masked whole, or a Korean base address kept up
  to the city or district (#355). And `@Mask` masked a field in every answer, so a project that masks personal data
  in lists only - the common Korean practice - declared the field again in each list DTO (#392).
- Now: options on the runtime's Java annotation, written in env.yml as today; no DSL word.
  - `MaskType.DIGITS` with `head` and `tail` (the rule `CARD` and `RRN` use), `MaskType.PARTS` with `separator`
    (a space) and `keep` (0 masks every part), `MaskType.ALL` (every character but white space).
  - `using = X.class`: a class implementing the JDK's `UnaryOperator<String>` (no ElastiCORE interface), with a
    constructor without arguments; the runtime makes one and shares it. A Kotlin DTO writes the class literals of every
    `@dto:` line as `X::class` (`DtoBaseRules`; before, `X.class` did not compile there).
  - `scope = MaskScope.LIST`: masked where the value is written inside a JSON array at any depth (Jackson 2
    `getOutputContext()`, Jackson 3 `streamWriteContext()`, parents included), and in the export, which writes its
    rows one at a time and sets the writer attribute `Masks.LIST`. One row's answer shows it plain. It is
    presentation, not access control.
  - One function per annotation, `Masks.of(Mask)`, used by the serializer (Jackson 2 and 3), the export and the
    generated update. The update of an annotation with more than a constant compares with
    `Masks.of(dto.getClass(), "field")` (Kotlin `dto.javaClass`), which reads the DTO field's own `@Mask`, whatever the
    scope - a list's row sent back carries masked text. `@Mask(MaskType.X)` keeps `MaskType.X.apply(...)`.
  - `MaskedFields` no longer refuses an annotation line with options; an option the shape does not read (`head` on
    `PHONE`, a shape option beside `using`) or a negative number is a DSL warning, never a failure. `keepWhile`
    (#355) is not built; the guide shows the Korean base address as a `using` class.
  - Contract tests (`testCode: contract`): the expected value of an annotation with options is
    `Masks.of(TheDTO.class, "field").apply(sent)`; a `LIST` field's read shows the value, its search and export show it
    masked (`assertExportedMasked`, added to the support class only where such a test is written).
- Unchanged: a project that writes only `@Mask(MaskType.X)` generates the same files and answers the same JSON; the
  2.x output.
- Checked:
  - Runtime, Jackson 2 (`elasticore-springboot3`) and Jackson 3 (`elasticore-springboot4`): `MasksTest` (each shape,
    `using` with the issue's four Korean addresses, the property lookup), `MaskJacksonTest` / `MaskJackson3Test`
    (`scope = LIST` in a single, list, page and nested answer, the `Masks.LIST` writer attribute, `valueToTree` and
    `convertValue`), `SearchExportTest.aFieldMaskedInListsOnlyIsMaskedInTheExport` (CSV and .xlsx).
  - Generator: `MaskRoundTripTest.anAnnotationWithOptionsIsComparedThroughTheRuntimesFunction` (JPA, MyBatis, MongoDB;
    Java and Kotlin; layered and hexagonal) and `ContractTestsTest.maskOptionsAndAListScopeAreTestedOverTheApi` fail on
    `origin/main` (the field is dropped with "names no MaskType constant") and pass here; `MaskArgumentsTest`.
  - Every v3 sample (`elasticore-template-ddd`, `-ddd-mybatis`, `-kt`, `-kt-mongo`, `-mongo`, `-mybatis`, both pet
    stores) generated with `elcore3` on `origin/main` and on this branch, blueprints unchanged: 1,828 files
    byte-identical, the guide index aside.
  - Over HTTP, `elasticore-template-mybatis` `Contact` (H2): the read shows `tel` plain and `account` as
    `***-***-**6789`, the search and the CSV export show `010-****-5678`; the read row and the search row sent back
    keep the stored values, new values replace them. `elasticore-template-kt` (Kotlin, JPA, hexagonal, contract
    tests): `Agent.address` with `using`, `Ticket.contactTel` with `scope = LIST` - the generated contract tests
    (read plain, search masked, export masked) pass. `elasticore-template-mongo` `Customer.phone` (`LIST`): the
    generated Java contract tests compile (they run on the CI's MongoDB).
  - `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: runtime `Mask`, `MaskType`, `MaskScope` (new), `Masks` (new), `MaskJackson` (Jackson 2 and 3), `JsonRows`
  (Jackson 2 and 3); generator `MaskedFields`, `DtoBaseRules`, `ContractTestSource`; tests `MasksTest`,
  `MaskJacksonTest`, `MaskJackson3Test`, `SearchExportTest`, `MaskRoundTripTest`, `MaskArgumentsTest`,
  `ContractTestsTest`; samples `elasticore-template-mybatis` (`Contact`, over HTTP), `elasticore-template-kt`
  (`Agent.address` with `using`, `Ticket.contactTel` with `LIST`, `BaseAddressMask.kt`, its contract support's
  `assertExportedMasked`) and `elasticore-template-mongo` (`Customer.phone`); guide `elasticore-env-guide.md` (en, ko).
- Note: a contract support class the project keeps as its own lacks `assertExportedMasked` until the member is added
  from `build/elasticore/contract/`; the run says so and leaves that entity's export tests out, as for any new member.
