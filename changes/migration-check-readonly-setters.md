### Bug Fixes (moving to v3 - `@readonly` / `@noinput` values set on a DTO)

#### `elcoreMigrationCheck` lists code of yours that sets a `@readonly` / `@noinput` field on a DTO, which v3 no longer stores
- Why: the 3.0 mapper does not copy an `@readonly` / `@noinput` field from a DTO to the entity (rule
  `v3-mapper-system-managed`, 3.0.261022-rc1): the server sets it. The 2.x mapper copied it, so a 2.x service that
  numbered a value on the DTO before `save(dto)` - `dto.setDeptCd("0001")` - stored it; after the move the column
  stays empty, without an error. The migration guide's "2.x code: what to fix" table had the mirror case
  (`@writeonly` / `@nooutput`) and not this one, and the check said nothing (#487).
- What:
  - `elcoreMigrationCheck`, on the first 3.0 build of a project 2.x generated: the run records, per DTO, the fields
    its mapper section left out for being `@readonly` / `@noinput` (on the entity's field: every DTO of it; on the
    DTO's own: that DTO). The project's sources are read as they are; in a file 2.x generated only the lines the code
    2.x generates for it does not have count. A call on a variable the source declares of that DTO's type is said,
    under "Also" and on the console - Java `dto.setDeptCd(`, Kotlin `dto.deptCd =`: "[elcore3]
    src/main/java/com/acme/shop/OrderDesk.java: sets channelCd (line 11) on a PurchaseOrderDTO - @readonly /
    @noinput, which the 3.0 code does not copy from a DTO to the entity: save and update no longer store what is set
    there. Check each; a value the server decides goes on the entity, in the service's beforeSave(entity, request)
    (elasticore-migration-guide.md)." It matches by the variable's name and type in the file, not by what the code
    does with the DTO, so each is a line to check: a DTO filled for a response is listed too. The entity's own setter
    (`entity.setDeptCd(...)`, what the 3.0 code wants) is not said. A file 2.x stamped that the code 2.x generates
    today does not hold (an entity gone, for one) has no base to tell its lines from and is skipped entirely. Only a
    source that names the DTO is read for it; the fields are recorded by the migration check alone, never by
    `elcoreValidate`, and a mapper section whose fields cannot be read is a note, not a failed artifact.
  - Migration guide (en, ko): a row next to the `@writeonly` one, a `beforeSave(entity, request)` example under the
    table, and step 2 names the note.
- Checked: `ServerSetWritesTest` (the message and its line, Java and Kotlin declarations and assignments, every field
  of a DTO in one pass, a source that does not name the DTO, an entity's setter, a field the DTO keeps, another DTO's
  field, the lines 2.x generated and one added to them),
  `MigrationCheckTest.aReadonlyValueYourCodeSetsOnADtoIsSaid` (a project 2.x generated with an `@readonly` field and a
  class that sets it: said once, with its line, not for the generated mapper or DTO). Generated output does not
  change.
- Files: `elasticore-base/.../rules/verify/RulesGenRunner.java`, `elasticore-migration-guide.md` (en, ko), the tests
  above.
