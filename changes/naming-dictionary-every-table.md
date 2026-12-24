### Bug Fixes (3.0 code over JPA and MyBatis - the naming dictionary)

#### Turning the dictionary on, changing it or taking it out lists every table it renames
- Why: with `ddl { migration = 'flyway' }` the build stops where the dictionary renames tables of the history, because a migration would make them
  again, empty. It looked for the entities' tables only. The join table of a `@ManyToMany` or of a `@OneToMany` without `mappedBy`, the table of a
  list of codes, the audit tables (`{table}_aud`) and the column of a blind index (`phone_bidx`) were missing in the list, and where the
  entities have an `@table` of their own the build did not stop at all: it wrote a migration with the empty tables, and the links and codes stayed
  behind in the old ones. In no release: the dictionary is new in 3.1.0-rc6.
- An abbreviation changed later, and the dictionary taken out of the build, had a migration with empty tables or columns too.
- Now the build stops and lists each with its columns: `member_clubs -> mbr_clbs (member_member_id -> mbr_id, clubs_club_id -> clb_id)`. The names are
  compared as they are without a dictionary, which `schema-state.json` keeps for a history written with one (`withoutNaming`). A field or an entity you
  rename in the DSL, and a reference to another entity, are a new column or table as before.
- Two words that change abbreviations with each other keep their rows: both renames are listed, with the hint that they need a name in between. What
  has no pair on the other side - a name given by hand before and left to the dictionary now - is said by its own name.
- The state of a project without a dictionary is what it was.
- Checked: `DdlMigrationTest` turns the dictionary on, changes its words and takes it out, does what the list says on H2, for entities with and without an
  `@table` of their own, and compares every column with the database the new schema makes.

#### Two names in one row of a hierarchy
- Why: a field of a `@rollup` entity that the dictionary gives the name of a column of its parent was not refused, and Hibernate stopped the
  application (`Column 'tp' is duplicated in mapping`).
- Two entities rolled up into one parent, `Car.kind: int` and `Home.type: string(30)`, both became `tp`: the application started, and saving the
  second failed. A name that became the discriminator's (`dtype`), or `rev` in the audit table of an `@audited` entity, stopped the application.
- Now the build stops and names both. The same for a hierarchy mapped `TABLE_PER_CLASS`; with `JOINED` each has a table of its own. Two such
  entities whose fields have one name in the model share the column, as they do without a dictionary.
- The parent an entity names by `@rollup(entity=X)` alone, without `@extend`, is one here too.
- Checked: `PhysicalNamesTest.aNameOfTheParentsRow`, `aNameInTheOneTableOfAHierarchy`, `aNameOfTheAuditTable` and `theParentARollupNames`.

#### A collection the dictionary cannot name is said
- A collection declared in an `@abstract` class is a table for each entity that extends it, and one in a `@rollup` entity lies beside its parent's.
  Their tables keep the names JPA gives them. Nothing said so; a DSL warning does now, and the env guide.

#### Words
- A letter without a case (Hangul, for one) ends its word before a capital, as a small letter does.
- A word missing in the prefix of an `@embedded(ship)` is said with the file and the line of the field.
- Files: `PhysicalNames`, `NamingDictionary`, `Schema`, `DdlRun`; env guide 9-3, migration guide (a join table mapped by hand).
