### Bug Fixes (`testCode: contract` - who may call a layered lifecycle command)

#### A layered entity's lifecycle moves get `@access` contract tests, as the DDD commands do (#409)
- Why: since #320 a layered entity with `states:` gets a command per move (`POST /{id}/ship`), which the CoreService
  checks with `accessWrite(entity, "ship")`. The contract tests drove each move through its states (2xx, 409) but
  wrote no access case for it: `ContractTestSource` added commands to the `@access` cases only for a root split by the
  domain-model rule sets (`ddd-command`), so a change that dropped the check passed the tests.
- Now: where the layered CoreService writes the lifecycle (`ServiceStateRules`), each move the controller serves is
  an operation of the `@access` cases, through the same path as a DDD command - the caller each term lets in (2xx), a
  role no term lets in (403), a visitor (401), and where `owner` is the level the owner on their row (2xx) and
  another caller on it (404). A move given from a state a new row is not in is reached first by the moves that lead
  there, as the administrator, so the case reaches the access check and not the 409.
- Unchanged: generated application code; the contract tests of a project without a layered lifecycle or without
  `@access`; the DDD and hexagonal cases.
- Checked: `ContractTestsTest.aLayeredLifecycleMoveIsTestedForWhoMayCallIt` (layered Java: `ship=MANAGER`,
  `close=REP|MANAGER` from a shipped row, `cancel=owner`) failed before the fix (no case written) and passes after;
  `aLayeredKotlinLifecycleMoveIsTestedForWhoMayCallIt` the same in Kotlin; `aLayeredLifecycleMoveTestChangesNothingElse`
  (only the tests are added). The samples' generated contract tests before and after - the pet stores (JPA, MyBatis
  with `testCode: contract`), `elasticore-template-ddd`, `-ddd-mybatis`, `-kt`, `-kt-mongo`, `-mongo` - are
  byte-identical but for the MyBatis pet store's `PurchaseOrderContractTest`, which gains six cases (ship: the
  administrator, a USER 403, a visitor 401; cancel: the owner, another USER 404, a visitor 401). Run over HTTP there
  (with an order line's item made required for the run, so a generated order can be saved): five pass; the
  administrator's ship passes the access check and is refused by the sample's own ship rule (409 `not-shipped`, no
  delivery country), so it is skipped, as the existing ship move tests are. `elasticore-template-ddd` catalog
  (`LoanContractTest`, layered, no `@access`) passes unchanged. `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF /
  2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `ContractTestSource`, `ContractTestsTest`.
