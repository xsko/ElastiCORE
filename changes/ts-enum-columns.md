### New Features (TypeScript client - an enumeration's other columns)

#### `XxxColumns`: the columns of an enumeration besides its code and labels, by value (issue 397)
- Why: the TypeScript client of an enumeration held its constants (the `@json` value), `xxxOf`, `XxxLabel` and, with
  `label_<language>` columns, `XxxLabels` - not its other columns. A `mutable: boolean` column the server reads with
  `getMutable()` had to be repeated by hand on the screen, and did not follow a model change.
- Now: every column that is not the `@json` code, the `@db` code, the label column (`@label`, else `label`, `name`,
  `desc`, `description`, `title`) or one of its `label_<language>` translations is in one record, keyed as `XxxLabel` is:
  ```ts
  /** The enumeration's other columns, by value. */
  export const NotificationKindColumns: Record<NotificationKind, { mutable: boolean }> = {
      [NotificationKind.COMMENT]: { mutable: true },
      [NotificationKind.VERIFIED]: { mutable: false },
  };
  ```
  The type follows the column (`boolean`; `number` for the number types and `decimal`; `string` for text, dates and the
  rest). The values are the ones the Java enum's constructor receives: `10L`, `1_000`, `0x10` are numbers, a text is
  what its quotes hold, a text the line leaves out is the constant's name and a text column's `null` the text `"null"`.
  `null`, a value not of the column's type (`TRUE`, a Java constant such as `Integer.MAX_VALUE`, an unquoted date or
  enumeration value) and a number or boolean the line leaves out are `null` and add `| null` to the column's type; all
  but `null` warn once (`DSL_WARN`).
- The `@db` code is left out where it differs from `@json`: it is how the database stores the value, which the browser
  never sends or receives; a screen that shows it would tie itself to the storage encoding.
- One record rather than one per column: a column called `labels` or `of` is a key of it, not a name beside
  `XxxLabels` or `xxxOf`.
- On by default, without a switch (the owner's decision on the issue): an enumeration that has such a column gains the
  export in its `.ts` - nothing already there changes - and may now print a `DSL_WARN` for a value not of its column's
  type. An enumeration with no such column is byte for byte as before: the clients of every sample were generated before
  and after and compared (613 identical; only the sample changed below differs). Java, Kotlin and the 2.x output are not
  touched.
- Note: a column that only looks like a translation (`label_long`, `name_kor`, `name_no: int`) is an ordinary column, so it
  is in `XxxColumns`. A quoted text with a comma needs the quote right after the comma (`true,'a, b'`), as the loader has
  always read it.
- Sample: `elasticore-template-kt`'s `PaymentMethod` has `online` and `feePercent`, type-checked by `elcore3tsVerify` and
  run by `check/enumColumns.test.ts` (`elcore3tsTest`).
- Checked: `EnumColumnsTypeScriptTest` (the issue's example, every column type, an enumeration with code and labels only,
  the `@db` code and a `@label` column left out, quoting and escaping, Java text and number literals, values not of their
  type and the warning), `ScreenLabelsGenerationTest` (from the YAML through the loader, against the Java enum);
  `elcore3tsVerify -Pstrict`, `elcore3tsTest`; `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED,
  `elcoreTreeCheck` 0 differ.
- Files: `FieldFacts` (`enumColumns`, `enumColumnKind`, `enumColumnValue`), `TypeScriptEnumRules`,
  `EnumColumnsTypeScriptTest`, `ScreenLabelsGenerationTest`, the DSL guide (en, ko, "5. Enumeration definition"),
  `elasticore-template-kt` (`shop/model/enum.yml`, `blueprint/schema.yml`, `check/enumColumns.test.ts`).
