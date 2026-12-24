### Bug Fixes (`schema.yml` - an embedded value)

#### `schema.yml` says the prefix of an embedded value
- Why: `home: Site @embedded(home)` and `work: Site @embedded(work)` were both `Site @Embedded`, so the file did not say which columns belong to which.
- Now they are `Site @Embedded(prefix = "home")` and `Site @Embedded(prefix = "work")`; without a prefix the line is what it was.
- The 3.0 code only: `schema.yml` beside the 2.x-compatible output is the same text.
- Checked: `ValueObjectColumnsTest`; the files of `elasticore-template-ddd` and `elasticore-template-mybatis`.
- Files: `SchemaCodePublisher`, `RulesGenRunner`
