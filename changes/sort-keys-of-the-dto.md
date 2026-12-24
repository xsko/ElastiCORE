### Bug Fixes (3.0 code - a search follows what the DTO leaves out)

#### A field the DTO takes out is no sort key
- The annotation guide says it (4.2.1): a search sorts only by a property its response shows. A field a DTO takes out with `--`, in the DTO a
  search answers with or in one it nests, is not one of them. `SORTABLE_PROPERTIES` of the search DTO leaves it out now, in every store,
  language and architecture. A default `@sort` by one gets the DSL warning other values no response shows get.
- **When upgrading**: a sort by such a field answers 400 `no-such-property`, as by any other property the response does not show. A screen that sorts by one has
  to show it, or sort by another.
- Checked: `SortablePathsTest.aFieldTheDtoTakesOutIsNoSortKey`.

#### A date no answer shows is searched by its value
- Why: the type-based condition of an `@expose` search (annotation guide 3.3) is `eq` for a text no answer shows, and was `between` for a date all the same.
- Now both are `eq`. A date an answer shows, under its own name or another's (`@ref`), and one with `@search(between)` keep the range.
- **When upgrading**: the search DTO, its TypeScript type and `/schema/info` have `birth` where they had `birthFrom` and `birthTo`. A request that still sends those is not
  refused: they are ignored, and the search finds more. Where a screen needs the range write `birth: date @search(between)`. The build that takes a
  property off a search DTO names it, once, and `elcoreMigrationCheck` lists it.
- Checked: `DerivedRangeTest`, over JPA, MyBatis and MongoDB, Java and Kotlin, each architecture: no file of the project has the range of such a date.
  `GeneratedMergeTest.aBuildThatTakesASearchPropertyAwaySaysSoOnce`.
- Files: `SortablePaths`, `SearchDtoBaseRules`, `UpgradeSection`, `RulesGenRunner`; annotation and migration guides.
