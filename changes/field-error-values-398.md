### New Features (runtime - `fieldErrors`)

#### A `fieldErrors` entry carries the constraint's values, and a message's `{0}` names the field by its label (issue 398)
- Why: a screen that says a 400 in its own words read the limit out of the sentence, or out of a generated TypeScript
  field table that only some DTOs have. And a message written with `{0}` (`Size.keyword={0}: up to {1} characters`)
  said the property name (`keyword`), although the label bundles hold the field's label in every language. The
  owner approved the design in issue 398, including the default-on runtime changes listed below.
- What:
  - The runtime builds the entry: `ErrorMessages.fieldError(FieldError)`, `fieldError(ConstraintViolation)` and
    `fieldError(field, code, message, violation)`. The entry is `field`, `code`, `message` as before, and `values`:
    what the constraint declares, by attribute name (`BeanValidation.valuesOf`), with the names the TypeScript
    `validateXxxCodes` values use. Numbers and texts only - a `DecimalMin`/`DecimalMax` bound as a number, as the
    TypeScript checks give it; a boolean (`inclusive`) is not carried. Bean Validation's own attributes (`message`,
    `groups`, `payload`) and an attribute left at its default (`Size`'s `min` 0) are left out. Only the constraints of
    Bean Validation and Hibernate Validator carry values: one of the application's own may hold names (a table) a
    client should not read. `{}` when there is none.
  - The generated `<Domain>ApiErrors` (Java and Kotlin templates) calls it for `@Valid` errors and for service-side
    violations; its own `fieldError(field, code, message)` is gone. The file is generate-once: a new project, or a
    project whose file was never edited (the merge rewrites it), gets the change. An edited file keeps answering
    without `values`; the rule guide shows the one-line change per handler. The runtime's `RequestShapeAdvice`
    (hand-written controllers, parameters) adds `values` too.
  - `{0}` of a field's message - by Spring's codes (`ErrorMessages.text(FieldError)`, `textOf`) and by
    `<Constraint>.<field>` for a service-side violation (`violation`) - is the field's label in the response's
    language: `Label` key `<Type>.<field>`, the simple name of the type that declares the field
    (`BeanValidation.labelKeyOf`; a Hibernate proxy is its entity), read from that language's own label file (`_en`
    for English), as refusals read labels. Without one, the property name, as before. Only an error a constraint
    raised on a field of an object gets the label: a `typeMismatch` binding error, a `@RequestParam` and a list's
    element (`tags[0]`) keep the name.
  - A nested path (`lines[0].quantity`) takes the element type's label (`OrderLineDTO.quantity`): the label bundle
    keys a field by the type that declares it, and a path has no key of its own. `field` keeps the whole path, so a
    screen still finds the input.
  - A name the application gave the field in its messages, Spring's way (`keyword=...`, `productSrchDTO.keyword=...`),
    is kept: the label replaces only Spring's default, the property name. An application with
    `spring.messages.use-code-as-default-message=true` therefore keeps the names.
  - The `detail`/`errors` prefix (`keyword: ...`) is the owned `ApiErrors`' and stays the property path.
  - `RequestShapeAdvice` asked Spring for a parameter's violation as `Object`, which Spring refuses ("Unexpected
    source type"); it asks for `ConstraintViolation` now. A parameter constraint's built-in message is said again in
    the request's language (`1 이상이어야 합니다` for `Accept-Language: ko`, before: the English default), and its
    values are found.
  - TypeScript `ApiError` (`apiSupport.ts`, regenerated with the model): the `fieldErrors` type has `values?`, and
    `fieldValues` (field -> values) stands beside `fieldErrors` (field -> message). Additive.
- Changed behaviour of existing projects (the owner's approval of issue 398 is the reason):
  - A project whose own bundle says `{0}` in a field's message, and whose label bundle has that field's label in the
    response's language, now gets the label there instead of the property name. The generated bundles have no such
    message, so a project that did not write one sees no change.
  - Every `fieldErrors` entry the runtime builds gains `values` (`RequestShapeAdvice`, and the regenerated
    `ApiErrors`). A client reading `field`, `code` and `message` is unaffected.
  - A parameter constraint's built-in message is said in the request's language (above).
  - The regenerated `apiSupport.ts` has `fieldValues` and the wider `fieldErrors` type.
- Checked:
  - Runtime, on both stacks (`elasticore-springboot3` Boot 3 / Spring 6.2, `elasticore-springboot4` Boot 4 /
    Spring 7), the `validation` package: `FieldErrorValuesTest` (values per constraint, label in English and Korean,
    the name without a label or label file, a nested path, a list element, a service-side violation, the
    application's own name for the field, a domain without labels), `RequestShapeErrorsTest` (a parameter's and a
    body's values, the parameter's Korean message).
  - Over HTTP, the pet store with a label on `ProductSrchDTO.keyword` (`@label(en=Search words) -- 검색어`) and
    `Size.keyword` written with `{0}` in `messages.properties` / `petstore-messages_ko.properties`: a search with a
    51-character keyword answered, before, `"message":"keyword: up to 50 characters"` and
    `"keyword은(는) 50자까지입니다"` without `values`; now `"message":"Search words: up to 50 characters",
    "values":{"max":50}` (no header and `en`) and `"검색어은(는) 50자까지입니다", "values":{"max":50}` (`ko`).
  - The samples' generated files, before and after, byte for byte (8 v3 samples): only the `ApiErrors` files (exactly
    the template change) and the build-copied guides differ, and `apiSupport.ts` in
    elasticore-template-kt.
  - `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra:
    2.x has no `ApiErrors`. elasticore-base's template tests; elasticore-template-kt `compileKotlin` and
    `elcore3tsVerify`; elasticore-template-ddd `compileJava`; the pet store's `ShopFlowTest`.
- Files: `ErrorMessages.java`, `BeanValidation.java`, `RequestShapeAdvice.java`, `v3/apiErrors.tmpl`,
  `kt/apiErrors.tmpl`, `ts/apiSupport.tmpl`, `FieldErrorValuesTest.java`, `RequestShapeErrorsTest.java`,
  `crm-messages.properties`, `crm-messages_ko.properties` (test), `ProjectRuleSetSupportTest.java`,
  `ShopModelTest.java`, `SignInAndReferencesTest.java`, the rule guide (en, ko).
