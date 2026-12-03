### Samples (`elcoreValidate -Pstrict`)

#### Sample DSL that warned for a reason of its own is corrected
- Why: 5 of the 9 sample modules failed `elcoreValidate -Pstrict` on warnings main already had. They are what the
  agent kit and new users copy.
- `text` fields in the samples whose DDL lists Oracle - all but the `html` / `@plain` pair below - no longer write
  `columnDefinition = "TEXT"`, which Oracle does not have (`ddl-auto=validate` refuses the CLOB its schema makes):
  - `elasticore-template-kt` (layered): article bodies, API logs, the blog post's content, a product's description,
    metadata and manual, and an order's notes are `clob`; a category's and a department's description are
    `string(1000)`. A `clob` is `VARCHAR(MAX)` on SQL Server, where the `text` was `NVARCHAR(MAX)`: it keeps
    non-ASCII text only under a UTF-8 collation (SQL Server 2019+), as every `clob` the generator writes.
  - `elasticore-template-ddd` (hexagonal): `string(n)` - `string(1000)` for a category's description, `string(2000)`
    for an order's notes and the type showcase's note, `string(4000)` for a product's description, metadata and
    manual. A `clob` there puts `@JdbcTypeCode` on the domain class, which `ShopArchitectureTest` refuses. On Oracle
    with `MAX_STRING_SIZE=STANDARD`, `VARCHAR2(4000 CHAR)` still holds 4000 bytes at most.
- The role `USER` of `MemberRole` (`elasticore-template-ddd` forum) and of `UserRole`
  (`elasticore-sample-petstore-mybatis`) is now `MEMBER`: `user` is a level of `@access`, so a role of that name
  cannot be named there. Its stored code stays `U`, so stored rows and the JSON answers are unchanged.
- Kept as they are, with their warnings:
  - the pet store's `UserRole.USER`, a deliberate demo (`enum.yml`);
  - the `html` field and its `@plain` text field in `board` and `content`: `@plain` takes only `text` or `clob`, and
    a case-insensitive search of a `clob` fails (`lower()` on a LONG32VARCHAR), so no portable type is left;
  - a row of a `read=owner` entity left out of another entity's DTO (`Ticket.agent`, `Topic.member`,
    `Verification.member`, `Discussion.member`) - the protection the annotation guide describes.
- Result of `elcoreValidate -Pstrict`: passes in `elasticore-template`, `elasticore-template-mybatis`,
  `elasticore-template-ddd-mybatis` (both through issue 408), `elasticore-template-mongo`,
  `elasticore-template-kt-mongo` and `elasticore-sample-petstore-mybatis`. It still fails, on the warnings kept
  above only, in `elasticore-sample-petstore` (1), `elasticore-template-kt` (3) and `elasticore-template-ddd` (5).
- The DSL guide (en, ko) no longer says `reading.yml` round-trips every type: `text` is `board`'s `contentText`.
- Checked: the test suites of `elasticore-template-ddd` (354), `elasticore-template-kt` (241) and
  `elasticore-sample-petstore-mybatis` (18); `elcoreValidate -Pstrict` on all 9 samples.
- Files: the sample DSL above, `DemoAccounts.java` (pet store MyBatis), `TypeRoundTripTest.java`, the DSL guide (en,
  ko), and what the generator writes from the DSL (`schema.yml`, `semantic_model.yml`, `orm.xml`, `db/schema-*.sql`).
