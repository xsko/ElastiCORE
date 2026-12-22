### Bug Fixes (contract tests - a refused write is read back, issue 247)

#### The `@access` contract tests read the row back after a refused update, delete or command, and check it is as it was
- Why: a refused write was checked by its status and code alone. A check made after the write - a hand edit of the generated
  service, or a later rule set that moves the check - still answers 403 or 404, and the test passed. The refused update also
  sent the key alone, so even an update let through by mistake would have changed nothing a reader could see.
- Before and after:
  - Each refused write of a row that is there - an update, a delete, a command (a split root's and a layered lifecycle move
    alike), by a visitor (401), a role no term lets in (403), the administrator under `none` (403), a caller on another's row
    (404) or a refusal on a row of the caller's own (`REP&owner`, 403) - reads the row before the request and again after it, and
    the two answers are the same: `String before = readAsTheSystem(reading(DEAL, id)); assertDenied(...);
    assertUnchanged(before, reading(DEAL, id));`. The cases that let the caller in, the refused creates, the reads and the
    searches are as they were.
  - The refused update sends the model's row with the key set (`withValue(newDeal(), "dealId", id)`) where the model makes the
    rows; where the project makes them (`new<Entity>Row()`) it sends the key alone, as before, also where a row of the model's could
    be built: `update()` validates what it is sent before it checks access, so a row the application refuses would answer 400 where
    the test expects 401, 403 or 404. Its number and enum fields are sent the values the row was made with, so an update let
    through by mistake shows only through a text or unique field; the read-back catches a delete and a command all the same.
  - The read-back is made by the application itself (`asSystem`: no session, every check passes), whatever the entry says of who
    may read (`read=none`, `read=owner` of another caller). It reads through the API's read; where the API serves none
    (`@expose(methods)` or `@restExclude` leaves it out), through the search narrowed to the row's key, which must hold the row
    (an empty page is a 200 too); where it serves neither the refusal is tested as before and the summary and the support
    class's comment say it is not read back (`Deal @access: a refused write is not read back - its API serves no read, and no
    search by its key`).
  - Two members join the support class wherever `@access` tests are written, in Java and Kotlin, in every mode and architecture:
    `readAsTheSystem(builder)` (the row's status and body) and `assertUnchanged(before, again)`. Under JPA and MyBatis the
    support class is `@Transactional`, so the refused request and the read-back share one transaction, rolled back at the end:
    the read-back also sees a write that production would roll back with the refusal, and the test claims that the access check
    comes before any write. Under JPA the read-back also shares the request's persistence context, so it sees a change made
    before the refusal, flushed or not - except one made inside the generated `try` of an update or a command and not yet
    flushed: the service's `catch` reads that row again (`RefusedWrite.discard`), the case it exists for, and the test passes. A
    change made outside that `try` (a delete, the mapping moved before it), a flushed JPA update or a MyBatis statement is seen;
    production rolls the transaction back with the refusal either way. Over MongoDB there is no such transaction. The members'
    comment says so.
  - A support class kept without the two members (a project's own, kept by a merge) no longer loses its tests of `@access`: they
    are written without the read-back (the refused update still sends its new body), and the summary names the member to add
    (`the read-backs of the refused writes of @access are not written`). It is the first thing the fallbacks leave out.
- Checked: `ContractTestsTest` (the refused update, delete and command read the row back, in Java and Kotlin, over JPA, MyBatis
  and MongoDB; the refused update sends a value, and the key alone where the project makes the rows; the members are written
  where no administrator signs in; the search stands in where the API serves no read - left out by `@expose(methods)` or by
  `@restExclude` - and the case with neither is said; a kept support class keeps its tests). The samples with `testCode:
  "contract"` pass; their contract tests are the same in number.
- Files: `ContractTestSource.java`, `ContractTestsTest.java`, `elasticore-env-guide.md` (en, ko, 6.2.1); the templates' own support
  classes `ForumContractSupport.java` and `ShopContractSupport.kt` gain the two members.
