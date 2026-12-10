### New Features (enumerations - `enumInputByName`)

#### `config: enumInputByName: true` - an enumeration sent by its code also reads its constant's name in JSON
- Why (issue 482): an enumeration with `@json(code)` read a JSON value by the code only, through the same `fromCode`
  that reads the column. A client that sent the constant's name in a request body (`"APPROVED"` for `"02"`) was
  refused, and accepting names by hand meant editing `fromCode`, which would change how the column is read too - and
  on Spring Boot 4 (Jackson 3) `@JsonCreator` sits on `fromCode` itself.
- Now: env.yml `config: enumInputByName: true` (domain-wide, default false; in `blueprint/env.yml` for every domain of
  the folder, the domain's own value winning). Every enumeration of the domain whose
  `@json` field is text gets a `fromJson(String)`: the code first, then the constant's name; an unknown value is
  `Unknown ApprovalStatus code or name: X`. The Jackson 2 `CustomDeserializer` calls it, and on Boot 4 the
  `@JsonCreator(mode = DELEGATING)` moves from `fromCode` onto it - so a request body reads both, which is where the
  3.0 search and export take their values too. The generated `PropertyEditor` calls it as well, for code that uses
  it. With a `@json` field apart from the `@db` one, the JSON field's lookup reads the name too and the column's
  does not. Kotlin the same (the companion's `fromJson`, the deserializer; Boot 4: `@JsonCreator`). The `@Schema`
  example of a field of that type adds `(the constant names are read too)`. The TypeScript client's `xxxOf` takes the
  name too.
- Not changed by the switch: query and path parameters (`@RequestParam`, `@PathVariable`). Nothing registers the
  nested `PropertyEditor` with Spring, so Spring binds them itself, by the constant's name, with the switch on or off.
- Refused: a constant whose name is another constant's code, since the value would mean both - `[shop] ApprovalStatus:
  with enumInputByName the constant APPROVED is also read by its name, which is the code of PENDING - "APPROVED" would
  mean both. ...`; the build ends non-zero (ModelCheck). Only with the switch on.
- A value other than `true` or `false` is a DSL warning (`[shop] enumInputByName: 'yes' is not a value it takes - ...`),
  said for every domain that has it, one without enumerations too, and read as false.
- Unchanged: the output (`"02"`), the database column and `fromCode` - which the JPA `EntityConverter`, the MyBatis
  `ConvertedEnumTypeHandler` and the MongoDB `AttributeValueConverter` read with (all through the `EntityConverter`).
  A domain without the switch generates the same code byte for byte. The 2.x generator and the 2.x-compatible output
  (output = 'v2') do not read it and do not warn. Not covered: a `@json` field that is not text (a number has no
  constant name to stand for), and an enumeration whose `@json` or `@db` field is called `json`, whose own lookup is
  already a `fromJson` - it generates what it did.
- Checked: `EnumArtifactTest` - off: the deserializer and `PropertyEditor` read `fromCode`, no `fromJson`; on in the
  2.x-compatible output: the golden `CustomerType` unchanged; on (v3): the exact `fromJson`, the deserializer and
  `PropertyEditor` call it, the converter calls `fromCode`; Jackson 3: `@JsonCreator` on `fromJson`, not on
  `fromCode`; separate `@json`/`@db` fields; a numeric `@json` field untouched; a `@json` or `@db` field called
  `json` (or `Json`) keeps a single `fromJson` in Java and Kotlin; Kotlin (Boot 3 and 4); the TypeScript `xxxOf`; the
  collision finder. `SharedEnumExampleTest` - the example's note in v3 only. `EnumInputByNameTest` (the runner):
  hexagonal Java and layered Kotlin generate it, off and unset generate the same file, the 2.x-compatible output is
  the same with and without it and says nothing, JPA, MyBatis and MongoDB keep `fromCode` in the converter, the
  collision ends the run with 1 (0 without the switch), +
+  enumeration too.
  enumeration too. The new tests failed before the change. End to end, with the switch set in a sample and the sources
  generated and compiled: `elasticore-template-ddd` (Boot 3, Jackson 2) and `elasticore-sample-petstore` (Boot 4,
  Jackson 3) read `"CFM"` and `"CONFIRMED"` (`"PLC"` and `"PLACED"`) as the constant, write the code, refuse an unknown
  value; the `PropertyEditor` takes both when called; `fromCode` still refuses the name; `elasticore-template-kt`
  (Kotlin, Jackson 2) the same for JSON and `fromCode`, and its TypeScript client with the new `orderStatusOf` passes
  `tsc` (`elcore3tsVerify`). `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ
  / 0 missing / 0 extra.
- Files: `EnumSpec`, `SpecFactory`, `RulesGenRunner`, `EnumBaseRules`, `KotlinEnumRules`, `TypeScriptEnumRules`,
  `FieldDoc`, `EnumArtifactTest`, `SharedEnumExampleTest`, `EnumInputByNameTest`, env guide (6-8) and DSL guide
  (`@json(field)`), en and ko.
