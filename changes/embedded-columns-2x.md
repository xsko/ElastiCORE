### New setting (2.x output - `table.fullEmbeddedColumns`)

#### `@Embedded(prefix=...)` can keep the type of each column
- Where: the 2.x generator and the 2.x-compatible output (`output = 'v2'`), JPA, in a project whose tables Hibernate makes. The
  3.0 code has written it so since 3.1.0-rc5.
- Was: `@AttributeOverride(name = "detail", column = @Column(name = "slr_detail"))`. An override replaces the field's own
  `@Column`, so a `text` field became `varchar(255)`, a `string(500)` too, and a `decimal(12.5)` lost its digits.
- Now, with the setting: the override repeats what the field's own `@Column` says - the length, the digits, the definition,
  `unique` and `updatable = false` - and the name with the prefix. Not `nullable = false`: a row without the value has none.

```yaml
config:
  table:
    fullEmbeddedColumns: true   # default: false
```

- For existing projects: nothing changes without the setting. With it the text of the overrides changes once. Hibernate does not
  alter a column that is there: change those with SQL (`ALTER TABLE ... ALTER COLUMN slr_detail TYPE text` on PostgreSQL).
- Checked: `TwoXEmbeddedColumnsTest` (the two generators write the same, with the setting and without), `elcoreRulesCheck`,
  `elcoreTreeCheck`.
- Files: `EntitySrcFilePublisher`, `JpaEntityBaseRules`
