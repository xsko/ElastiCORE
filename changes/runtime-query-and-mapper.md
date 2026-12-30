### Bug Fixes (runtime - Query API, Mapper, converters)

#### `deleteSpec()` and `updateSpec()` need a condition that is there
- Why: a condition with `chkEmpty` whose value is null narrows nothing, and it counted as a condition all the same.
  `Q.AuditLog.deleteSpec().where(Q.AuditLog.status(Op.EQ, status, true)).execute(em)` without a status emptied the table.
- Now: a statement whose WHERE would hold for every row is refused as one without a condition is; `whereAll()` is how to
  ask for it.
- When upgrading: a condition of your own that is always true (`(root, query, cb) -> cb.conjunction()`) is no condition
  either, where it is the only one.
- Checked: `WholeTableGuardTest`, red before.
- Files: `WholeTable` (new), `DeleteSpec`, `UpdateSpec`.

#### `updateSpec().setFromDTO(dto)` sets the fields the DTO inherits
- Why: it read the DTO's own fields alone, so a DTO that extends another updated a part of the row and said nothing.
- When upgrading: such an update writes more columns than before, as the DTO says.
- Checked: `WholeTableGuardTest`, red before.
- Files: `UpdateSpec`, `ReflectUtils`.

#### `JoinSpec`: a first `or`, the total and the columns of a page, a fetch join
- `or(spec)` as the first condition is that condition. It was dropped, and every row came back.
- The total of `distinct()` with selected columns counts the distinct rows, one with NULL among them. It counted the
  entities.
- A page has the columns of `selectSubquery(...)`. They were null, while a list had them.
- `fetchJoin` of a list reads each member once. It joined the table a second time, so two items came as four.
- `count(em)`, and a repository's `count`, `exists` and page, take a spec with a fetch join.
- Checked: `JoinSpecPageTest`, red before.
- Files: `JoinSpec`.

#### `Mapper` fills the fields it left null
- Why: a `Set`, a `Map`, an `Object`, and a number for a `BigDecimal` were left out with a line on the error stream, and a map
  as the target got a key `class`.
- Now: they are copied, with the elements made into the kind the target declares, as those of a list are. A text goes into an
  enumeration by its name. What still cannot be taken is logged as a warning.
- When upgrading: a DTO filled by `Mapper.of(...)` can hold values that were null.
- Checked: `MapperKindsTest`, red before.
- Files: `MappingUtils`.

#### An array in one text column keeps its empty texts and can always be read
- Why: `StringArrayConverter` read `["a",""]` back as `["a"]` and an empty array as `[""]`. `IntegerArrayConverter` stored
  `[1,null]` as `1|null` and failed to read it, and with it every list that held the row. A text with a `|` in it was read as
  two, and an empty `Integer[]` as null.
- Now: both are read back as they were stored, and rows stored before are read as they were. A `|` inside a text is stored as
  the character U+001F, and the text `null` with a U+001E before it; every other text is stored as it was. An empty array of
  either kind is an empty text in the column.
- When upgrading: a column that holds an empty text is an empty array. A program of your own that splits the column at `|`
  sees those two characters. An array whose text holds U+001E or U+001F is refused with a message that names the character,
  because it could not be told from the marks.
- What stays: a null in a `String[]` is stored as `null` and read as that text, an array of one empty text is read as an
  empty array, and Oracle keeps an empty text as NULL, which is read as null. A DBMS port and a repository query that answers
  a DTO do not read such a column into an array.
- Checked: `ArrayConvertersTest`, red before.
- Files: `StringArrayConverter`, `IntegerArrayConverter`.

#### `sortColumn` without `sortAscending` sorts ascending
- Why: a search DTO of the runtime's `SortableObject` answered 500 for it. A DBMS port passed over such a sort, where its input
  is a map.
- Checked: `SortableObjectTest`, `PortSqlTest`, red before.
- Files: `SortableObject`, `SqlPortGateway`.
