### Bug Fixes (moving to v3 - the generated ApiErrors and the application's own advice)

#### `elcoreMigrationCheck` names the application's advice that a new `<Domain>ApiErrors` answers before; `BadRequestException` is 400 without a handler
- Why: the first v3 build adds a `<Domain>ApiErrors` per domain that exposes an entity, in its controller package,
  at `@Order(Ordered.LOWEST_PRECEDENCE - 1)` and scoped to that package (3.0.261114-rc14). An application's own
  `@RestControllerAdvice` with no `@Order` - an error envelope, a catch-all - comes after it, so for the controllers
  of that package, hand-written ones too, the status codes and the body change (a 400 `{success, code, message}`
  became a 404 problem body). The build, `elcoreValidate` and `elcoreMigrationCheck` said nothing: the order check
  (`adviceOrderClashes`) reports only a tie, and on a first v3 build the `ApiErrors` file is not on disk yet. Its
  message also pointed to "elasticore-env-guide.md, API errors", a section that does not exist (#486).
  Separately, `BadRequestException` (a page or sort out of bounds, `PageableObject` / `SortCheck`) had no
  `@ResponseStatus`: where no handler took it, it was a 500.
- What:
  - `elcoreMigrationCheck`: when the run writes a new `<Domain>ApiErrors`, each advice of the application's in
    `src/main` (Spring Boot leaves a test's out of its scan) that handles an exception (`@ExceptionHandler`, or a
    `ResponseEntityExceptionHandler`), covers its package and comes after it (no `@Order`, or the lowest) is said
    once, under "Also" and on the console, with every new `<Domain>ApiErrors` it meets: "[elcore3]
    src/main/java/com/acme/web/HouseErrors.java: an advice of yours with no @Order (or the lowest) that covers
    com.acme.shop.control. This build adds ShopApiErrors there (...) at @Order(Ordered.LOWEST_PRECEDENCE - 1): for
    the controllers in com.acme.shop.control and below, yours too, it answers first, so the exceptions it handles -
    not found, conflicts, invalid values - get its status and problem body, not yours. To keep yours, give
    HouseErrors @Order(Ordered.LOWEST_PRECEDENCE - 2), or switch the generated file off with suppress:
    [spring-api-errors] (elasticore-migration-guide.md)."
    - The scope is read as Spring reads it: `value`, `basePackages`, `basePackageClasses` (over the package or under
      it), `assignableTypes` (a type in the package) and `annotations` (`RestController`, `Controller`) select; with
      none, or only empty ones, every controller - `name` selects nothing. A selector written as a constant
      (`basePackages = AppPackages.WEB`) cannot be read: the advice "may cover" the package.
    - An advice at `@Order(Ordered.LOWEST_PRECEDENCE - 1)` ties with the generated one, which Spring settles in no
      set order: said as such. One with another order - `@Order`, `@Priority`, `Ordered` implemented - is not said;
      the order check (`adviceOrderClashes`) reads `@Priority` and `Ordered` the same way now.
    - A body envelope (`ResponseBodyAdvice`) or a binder-only advice answers no exception and is not said.
  - The order check's message points to `elasticore-rule-guide.md`, "API error responses".
  - `BadRequestException` is `@ResponseStatus(HttpStatus.BAD_REQUEST)`, as `NotFoundException` is 404. Where no
    handler takes it - `spring-api-errors` suppressed, a controller outside the generated advice's package, and an
    application that keeps the code 2.x generates (`output = 'v2'`), whose page bound and sort refusals were a 500 -
    it is now a 400. A handler that matches it still answers first: Spring tries the `@ExceptionHandler` methods
    before the status, so an application's catch-all `@ExceptionHandler(Exception.class)` answers it as before.
  - Migration guide (en, ko): a row in "2.x code: what to fix" - the order, the two ways out, and that a catch-all
    which answers first needs a handler of its own for `BadRequestException`; step 2 names the new note. The rule
    guide's "API error responses" says `BadRequestException` is `@ResponseStatus(400)`.
- Checked: `AdviceOrderTest` (the message, each scope that covers the package and each that does not, `name`, empty
  and unreadable selectors, an envelope, a `ResponseEntityExceptionHandler`, `Ordered`, `@Priority`, a tie, a test's
  advice, one note for two new `ApiErrors`, an order of the application's own, a generated file already there,
  another domain's `ApiErrors`; the pointer),
  `MigrationCheckTest.anAdviceOfYoursThatTheNewApiErrorsAnswersBeforeIsSaid` (a project 2.x generated with an
  unscoped advice: said in the report and on the console, and no longer once the build wrote the file),
  `BadRequestExceptionTest` (400 without a handler; a catch-all handler still answers 500). Generated output does not
  change.
- Files: `elasticore-base/.../rules/verify/RulesGenRunner.java`,
  `elasticore-springboot3/.../validation/BadRequestException.java` (also compiled into `elasticore-springboot4`),
  `elasticore-migration-guide.md`, `elasticore-rule-guide.md` (en, ko), the tests above.
