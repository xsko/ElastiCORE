### Bug Fixes (`@dtype` - a list of members typed as the entity itself)

#### `lines: List<Line> @dtype(List<Line>)` compiles, and is written by no request
- What happened: the mapper of the root called `memberOf(Line, ...)`, which is written for a DTO only: `cannot find symbol`. ddd and hexagonal over every store, layered over MyBatis and MongoDB, Java and Kotlin. Layered JPA compiled, and maps such a list in neither direction.
- Now it is so everywhere. The entity itself would take from a request what its DTO keeps back, so nothing of it is written, and a DSL warning says what to write instead:
  `Order.lines: @dtype(List<Line>) is the entity itself and not a DTO, so no request writes it and no answer shows it - say @dtype(List<LineDTO>), with @dto on Line`.
- When upgrading: where the warning is given, the project did not compile. Layered JPA is as it was, without a warning.
- Checked: `FieldKindsTest.aListOfTheEntityItself`.
- Files: `DddMapperRules.java`; annotation guide, "@dtype" (en and ko).
