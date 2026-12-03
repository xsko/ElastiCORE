### Bug Fixes (v3 JPA - the inverse side of a one-to-one)

#### `@OneToOne(mappedBy="...")` is the inverse side in the v3 JPA code: no column of its own
- Why (issue 407): `customer: Customer @OneToOne(mappedBy="vipProfile")` was written `@OneToOne private Customer customer;`
  with a column of its own. The DDL had `shop_vip_profile.customer_customer_id` beside
  `shop_customer.vip_profile_profile_id`, so JPA mapped two separate relations: a profile saved through
  `Customer.vipProfile` read back with `getCustomer() == null`. MyBatis, MongoDB and `schema.yml` already read the line as
  the inverse side, so the modes disagreed.
- Now, in the v3 JPA bundles (Java and Kotlin; layered, DDD and hexagonal): that side is written
  `@OneToOne(mappedBy = "vipProfile")`, with its `@cascade` kept and no `@JoinColumn` (the hexagon's `orm.xml`:
  `<one-to-one name="customer" mapped-by="vipProfile"/>`). `vipProfile.getCustomer()` is read through
  `shop_customer.vip_profile_profile_id`. The project DDL (`db/schema-*.sql`) no longer has the inverse table's column,
  its foreign key or its unique index.
- The mapper no longer writes the DTO's key of that side (`VipProfileDTO.customerCustomerId`, DTO -> entity) in any v3
  bundle - JPA would drop it on save, MyBatis only reads that side through a join and MongoDB does not store it. The
  DTO still carries the key for reading.
- Said as a DSL warning, with the output left as it was: a `mappedBy` that names no to-one field of the other entity
  pointing back here and holding the key (no `mappedBy` or `@joinBy` of its own),
  `[Shop] VipProfile.customer: @OneToOne(mappedBy="vipProfil") names no field of Customer; the field keeps a column of its own. ...`.
  Said too, with the field still written as the inverse side: a required (`!`) inverse side, which has no column to be
  `NOT NULL`.
- Unchanged: the 2.x-compatible output (`jpa-springboot`, `output = 'v2'`), which still gives both sides a column;
  MyBatis and MongoDB entities, `schema.yml`, Ossie and the id references, which already treated the line as the
  inverse side.
- **Upgrade note.** In a v3 JPA project with a `@OneToOne(mappedBy=...)`, the inverse table's `<field>_<key>` column
  (`shop_vip_profile.customer_customer_id`) is no longer mapped. A generated Flyway migration does not drop it by itself:
  it lists `-- ALTER TABLE shop_vip_profile DROP COLUMN customer_customer_id;` among the commented changes to review.
  Before you drop it:
  - the owning side's column is the relation now. Where only the inverse column was filled (a pair linked through
    `VipProfile.customer` or its DTO key), copy it over first. H2, PostgreSQL, Oracle:
    `UPDATE shop_customer c SET vip_profile_profile_id = (SELECT v.profile_id FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id) WHERE c.vip_profile_profile_id IS NULL AND EXISTS (SELECT 1 FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id);`
    SQL Server:
    `UPDATE c SET vip_profile_profile_id = v.profile_id FROM shop_customer c JOIN shop_vip_profile v ON v.customer_customer_id = c.customer_id WHERE c.vip_profile_profile_id IS NULL;`
  - then drop the column's foreign key and unique index, and the column;
  - a column made `NOT NULL` (the field was required, `!`) refuses every new row until it is dropped or made nullable.
- Checked: `OneToOneMappedByTest` (base) - Java layered, Kotlin and hexagonal entities, the H2 DDL, the mapper (v3
  and 2.x), the warnings (a wrong name, a value field, a back field that is itself the inverse side, a required inverse
  side), the 2.x output unchanged, and the Flyway migration from the old model. `elasticore-template-ddd`
  `OneToOneMappedByTest` - a profile saved through its customer knows that customer after a reload; it failed before
  the change (`expected: 1L but was: null`). The suites of `elasticore-template-ddd`, `elasticore-template-kt` and
  `elasticore-template-ddd-mybatis`, the `elasticore-base` suite, `elcoreRulesCheck -Pstrict` (158 MATCH / 0 DIFF /
  2 ACCEPTED) and `elcoreTreeCheck` (0 differ / 0 missing / 0 extra).
- Files: `JpaEntityAnnotationRules`, `MapperBaseRules`, `OneToOneMappedByTest` (base, `elasticore-template-ddd`),
  annotation guide (en, ko), the DDL of `elasticore-template-ddd` and `elasticore-template-kt`, the hexagon's `orm.xml`.
