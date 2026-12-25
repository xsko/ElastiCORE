### Bug Fixes (search and sort - a part of a value object)

#### A search path may go on through a value object inside a value object
- What happened: `pinTel: string(20) @ref(box.pin.tel) @search(eq)` was `r.get("box.pin.tel")` over JPA, and every request that sent it answered 500; so did any path of more than two parts, through a relation
  as well (`@ref(buyer.place.city)`), and a `@searchFlag` on one. MongoDB stopped the build: `box.pin.tel is not stored in the Sale document`. `@search(words: box.pin.tel)` worked in both.
- Now it is `r.get("box").get("pin").get("tel")`, in Java and Kotlin, for every condition, and `Criteria.where("box.pin.tel")`. MyBatis has no value object inside another, and reads `buyer.place.city` as before.

#### JPA: a bare `@search` with a `@ref`
- What happened: `companyName: string @ref(company.name) @search` compared the text with the relation, `setSpec(sp, "company", ...)`, and every request that sent it answered 500. MyBatis and
  MongoDB compared the name.
- Now JPA does too: a pattern when the value has a `%` at an end, an equality otherwise.

#### A sort names the parts of a value object the answer shows
- What happened: of a value object inside another a sort could name `box.pin`, the whole of it, and not `box.pin.tel`. Layered JPA refused a sort by any part of a value object (400), though the
  answer shows one that has `@dto`; every other combination sorted by it, and the guide says it does.
- Now each part the answer shows can be named, inherited ones and those of a value inside too, in every store and architecture.
- **When upgrading:** a request that sorts by a whole value inside a value (`box.pin+`) is answered 400 `no-such-property`: name its parts (`box.pin.tel+`). The list of what a sort may name
  (`SORTABLE_PROPERTIES`) grows in layered JPA projects with a value object that has `@dto`. The 2.x-compatible output is as it was.
- Checked: `ValuePartSearchTest` (JPA and MongoDB, Java and Kotlin, layered, ddd and hexagonal); each condition and sort over HTTP on H2, in layered and hexagonal JPA and MyBatis;
  `elasticore-behavior` `ValueSearchTest` in every combination (MongoDB on CI).
- Files: `MapperSpecRules.java`, `SearchFlags.java`, `MongoRepositoryRules.java`, `SortablePaths.java`; annotation guide 3.7 and 4.2.1, env guide "MongoDB", migration guide (en, ko).
