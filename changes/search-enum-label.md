### Bug Fixes (a search DTO - a field that reads what a constant of an enumeration says)

#### The build says to search by the enumeration itself
- What happened: `gradeName: string(20) @search(eq) @ref(member.grade.label)` in a search DTO compiled over JPA, and every search that sent it was answered 500: the column holds the constant, and no column what it
  says. Of the row itself (`@ref(grade.label)`), of a value object and through relations alike; so in 3.1.0-rc5. MyBatis and MongoDB refused it with a sentence about how far a search goes.
- Now the build stops in every store, with the file and the line, and says what to write: `gradeName: Grade @search(eq) @ref(member.grade)`. In a DTO that answers, `@ref(member.grade.label)` is read as before.
- **When upgrading:** a model with such a field built over JPA and has to be changed. No request that sent the field was answered.
- Checked: `SearchedByAPathTest`; 3.1.0-rc5 and this change over HTTP on H2.
- Files: `SearchDtoBaseRules.java`; annotation guide 3.7 (en, ko).
