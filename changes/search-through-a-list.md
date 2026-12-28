### Bug Fixes (JPA, Java - searches)

#### A search by a field of the rows in a list gives an entity once
- Why: `sku: string @search(eq) @ref(lines.sku)` in a search DTO, and each condition but a list's `@search(eq)`, was
  written `r.get("lines").get("sku")`. Hibernate joins the list for it: an order with two lines that match came twice,
  the total counted it twice, and a page held fewer orders than its size.
- After: the condition asks with `EXISTS` whether a line meets it, by `Members.any` of the runtime, and so for a list
  further on (`@ref(order.lines.sku)`). `@search(in)` and `@search(eq)` use `Members.in` and `Members.equal`, which read
  such a path now too.
- Existing projects: only a mapper with such a search changes, and it answers each row once. A condition through a
  reference to one row, or a value object, is as it was. Kotlin and the 2.x-compatible output still join. MyBatis and
  MongoDB stop the build for such a path, as before.
- Checked: `FetchedSortsTest` (over HTTP, with pages), `MembersTest` (the rows and the count, on Hibernate and H2), `SearchThroughAListTest`; the mapper of nine such
  conditions compiled, `layered` and `hexagonal`.
- Files: `Members`, `Words` (runtime), `MapperSpecRules`; the annotation guide 3.6 and 3.7 (en, ko).
