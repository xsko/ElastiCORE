### Bug Fixes (3.0 code over JPA - the naming dictionary)

#### The dictionary names a relation in a value object and the table of a list of values
- Why: the column of a relation in a value embedded with a prefix (`care: Care @embedded(care)` with `keeper: Keeper @ManyToOne`) was
  `care_keeper` where a relation of the entity is `kpr_id`, and the table of `tags: List<Tag>` was `crate_tags` beside `sh_crate`: neither came from
  the dictionary, and nothing said so. In no release: the dictionary is new in 3.1.0-rc6.
- Now they are `care_kpr_id`, and `sh_crate_tags` with the owner's key `crate_id`, in the JPA annotations and the DDL; so is the table of a list of plain
  values (`tags: List<String> @jpa:ElementCollection`). Where a field of the value has the
  name of that key, the owner's entity goes before it (`crate_crate_id`). A `@jpa:CollectionTable` of your own stays as you wrote it.
- A list of references in an `@abstract` class above a value object is named in each place the value is held, and the build says no more that its table keeps JPA's name.
- The build lists both when the dictionary is turned on, changed or taken out over a history (`ddl { migration = 'flyway' }`), stops where such a
  column gets the name of another, and an `@index` may name one.
- Without a dictionary nothing changes.
- Checked: `PhysicalNamesTest` (`theFieldsOfAValue`, `theTableOfAListOfValues`, `theTableOfAListOfPlainValues`, `theCollectionsAboveAValue`), `DdlMigrationTest` (what is listed is all there is to rename: every column
  compared on H2); by requests on the generated DDL in layered and hexagonal Java, ddd Kotlin and `mapping: xml`. The words of the value
  objects in `elasticore-behavior` are in its dictionary, so four combinations run them named.
- Files: `PhysicalNames`, `Field`, `JpaEntityBaseRules`; env guide 9-3
