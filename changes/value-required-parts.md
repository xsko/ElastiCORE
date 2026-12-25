### Bug Fixes (value objects - required parts)

#### A value object an update brings is stored with the parts it requires, or refused
- What happened: `Site` with `spotNo: string(10)!` and `city`, `site: Site @embedded` in an entity. A create that sends `{"site": {"city": "Busan"}}` was answered 400, an update 200, and the row kept a site
  without its `spotNo`: a new one in every store, language and architecture; in ddd, hexagonal, MyBatis and MongoDB, which replace a value whole, the `spotNo` the row had was gone too. The check of an update
  asks for what a request sends alone, since the rest of a row stays; the rest of a replaced value does not.
- Now the mapper checks a value the row takes as a new one, or in the place of the one it has, as a create does: 400, `site.spotNo: must not be null`, in `PUT`, `PUT /batch` and an update by condition. Layered
  JPA writes the parts sent into the value a row has, as before.
- A value made of the parts of a layered DTO (`siteCity @ref(site.city)`) is asked for the same: `siteSpotNo is required` (`value.part-required` in the messages file), named as the DTO has it, or by its path.
- A required part the server sets (`! @readonly`) is asked of no request where the DTO holds the value itself. Each create of such a value was refused.
- **When upgrading:** clients that sent a part of a value in an update and left out one it requires get a 400 (migration guide, "Value objects"). A row that holds such a value is read as before, and takes any
  update that does not send the value. Regenerated mappers change where a value has a required part; `BeanValidation.validateHeld` is new in the runtime, so the two are upgraded together, as ever.
- Checked: `ValueHasItsRequiredPartsTest` (JPA, MyBatis and MongoDB, Java and Kotlin, each architecture), `HeldValueValidationTest`; whole and by parts, create, update and batch, over HTTP on H2 with the rows
  read by JDBC; `elasticore-behavior` `ValueObjectTest`, `ValueSearchTest`.
- Files: `MapperBaseRules.java`, `DtoBaseRules.java`, `BeanValidation.java`; annotation guide (`@embeddable`, "@ref(fieldPath)"), migration guide (en, ko).
