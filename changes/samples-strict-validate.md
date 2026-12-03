### Samples (`elcoreValidate -Pstrict`)

#### Sample DSL that warned for a reason of its own is corrected
- Why: 5 of the 9 sample modules failed `elcoreValidate -Pstrict` on warnings main already had. They are what the
  agent kit and new users copy.
- `text` fields in the samples whose DDL lists Oracle no longer write `columnDefinition = "TEXT"`, which Oracle does
  not have (`ddl-auto=validate` refuses the CLOB its schema makes):
  - `elasticore-template-kt` (layered): bodies, logs, a product's description, metadata, manual and notes are `clob`;
    a category's and a department's description are `string(1000)`.
  - `elasticore-template-ddd` (hexagonal): `string(n)` - `string(1000)` for a category's description, `string(2000)`
    for an order's notes and the type showcase's note, `string(4000)` for a product's description, metadata and
    manual. A `clob` there puts `@JdbcTypeCode` on the domain class, which `ShopArchitectureTest` refuses.
- The role `USER` of `MemberRole` (`elasticore-template-ddd` forum) and of `UserRole`
  (`elasticore-sample-petstore-mybatis`) is now `MEMBER`: `user` is a level of `@access`, so a role of that name
  cannot be named there. Its stored code stays `U`, so stored rows and the JSON answers are unchanged.
- Kept as they are, with their warnings: the pet store's `UserRole.USER` (a deliberate demo, `enum.yml`); the
  `html` field and its `@plain` text field in `board` and `content` (`text` is the only type both take, and a
  case-insensitive search of a `clob` fails); a row of a `read=owner` entity left out of another entity's DTO
  (`Ticket.agent`, `Topic.member`, `Verification.member`, `Discussion.member` - the protection the annotation
  guide describes).
- Checked: the test suites of `elasticore-template-ddd` (354), `elasticore-template-kt` (241) and
  `elasticore-sample-petstore-mybatis` (18); `elcoreValidate -Pstrict` on all 9 samples.
- Files: the sample DSL above, `DemoAccounts.java` (pet store MyBatis), and what the generator writes from it
  (`schema.yml`, `semantic_model.yml`, `orm.xml`, `db/schema-*.sql`).
