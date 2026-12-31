# ElastiCORE Migration Guide: 2.x → 3.0, and 3.0 → 3.1

A project 3.0 generated that moves to 3.1 starts at "3.0 → 3.1" just below. A project on 2.x starts at "Summary: there is
nothing to fix" after it: everything from there on is about 2.x → 3.0.

## 3.0 → 3.1

3.1 is numbered `3.1.0`, `3.1.1`, ... (3.0 kept `3.0.YYMMDD`). Moving a project from 3.0 to 3.1 changes what is generated in
the places below. Each says who it affects, what you see, what to do, and how to keep the 3.0 behaviour where a setting or a
DSL form does. They are in the order of how likely they break the build or a client: the most likely first.

### Checklist

1. **Versions.** Raise the plugin and every ElastiCORE library to the same 3.1 version: `id 'io.elasticore' version '3.1.0'`,
   `io.elasticore:elasticore-base`, and `elasticore-springboot3` or `elasticore-springboot4`. The generated code calls runtime
   classes of its own version, so an older runtime does not compile it.
2. **Check.** `./gradlew elcoreMigrationCheck` runs the next build with nothing written and writes
   `build/elasticore/migration-check.md`. For a project 3.0 generated, its section "Changes 3.1 makes in this project" lists
   what the subsections below find in your project, each with its subsection's title; the sections after it list conflicts,
   files kept as yours and files removed, as for 2.x. The check does not run the DDL step or write `orm.xml`
   (`mapping: xml`): the files they write (`db/schema-<db>.sql`, `META-INF/orm.xml`) are listed under "Not checked", not
   as removed. The items come from the model, so a project already built with 3.1
   sees them again; once done, they need nothing more. The check reads a Java project; for a Kotlin project,
   `./gradlew elcoreValidate` lists the files the build would change.
3. **Build.** `./gradlew build`. Fix what does not compile (the first two subsections), resolve each `CONFLICT`, and take over what
   a `KEPT` line names. The notices under "DSL no longer read since 3.1" do not fail the build.
4. **Test.** Run your tests and call the API from your clients. Commit the sources with `.elasticore/generated-base.zip`.

### html fields: the clean and plain methods

**Who:** an entity with an `html` field (#217). **What you see:** its CoreService gets a pair per field that does what
`@safe` and `@plain` say - `protected String cleanContent(Post row, String html)` and, where `@plain` names a copy,
`plainContent` (Kotlin: `protected open fun cleanContent(row: Post, html: String?): String?`). The service cleans the field
after the request (or the command) changed the row, and only where the field changed: an unchanged field is no longer
cleaned again. The entity keeps `cleanHtml()` for code of yours that calls it.
**What to do:** your `XxxService` (it extends `XxxCoreService`) may already have a method of that name:
- the same parameters (`Post`, `String`), but another return type, weaker access (package-private, `private`), `static`
  or a checked `throws`: it does not compile - rename it (in Kotlin, `html: String` clashes as `String?` does);
- the same parameters, `protected` or `public`, returning `String`: it becomes the override and now does the cleaning - keep
  it only if that is what it is for; in Kotlin it needs `override`, or it does not compile;
- other parameters: an overload, which compiles; rename it if it reads like the cleaning.
A value stored before the field became `html` is not cleaned again until it changes. Override the pair to keep markup your
way (the annotation guide, "html / @safe / @plain"). **The 3.0 behaviour:** no setting; the pair does what 3.0 did, and
that an unchanged field is not cleaned again has no setting either.

### CoreService: searchCondition and shown

**Who:** every entity with a service (#394, #178). **What you see:** its CoreService gains `searchCondition`, `shown` and
`shownInList`, for your `XxxService` to override (`elasticore-dev-guide.md`, "A condition of your own on every search" and "What
each row shows"). They do nothing until they are overridden: the same rows are found and the same answers sent. Over MyBatis the
mapper and its XML change with it, and under ddd and hexagonal over MyBatis or MongoDB the query port and its adapter.
**What to do:** your `XxxService` may already have a method of one of these names:
- the same parameters: the CoreService calls it from now on. Keep it if it does what the dev guide says of that name, otherwise
  rename it. In Java it does not compile when it is `private`, `static` or returns another type; in Kotlin it needs `override`;
- other parameters: an overload, which compiles.
Code of yours that calls the mapper's `findBySearch` / `countBySearch`, or the query port's `findAll` / `count` with a search DTO,
compiles as it did, but for Java code that calls a Kotlin mapper: it passes the condition as well (`null` for none). A class of
yours that implements such a port has the new methods to write, and a Mockito stub of the old ones is no longer what the service
calls. **The 3.0 behaviour:** override none of them.

### gRPC client: the DTO classes again

**Who:** a proto port with `@client` (Java or Kotlin) with an rpc whose `params:` or `return:` is a plain `dto:` type, or
that has no `params:` (#485). **What you see:** the generated `<Service>Client` takes and returns what 2.x's did. A plain
`dto:` type is the DTO class, converted to and from the protobuf message with `Mapper`:
`public com.acme.dto.PlaceOrderResp placeOrder(com.acme.dto.PlaceOrderReq input)`, where 3.0 wrote
`public PlaceOrderResp placeOrder(PlaceOrderReq request)` with the messages. An rpc without `params:` takes no parameter
(3.0: `_Empty request`). A DTO marked `@proto` (or `@grpc`) is the message, as in 3.0. The Java client is 2.x's again,
line for line, with the deadline of "Smaller changes" added; the server stub (`...Provider`) and the `.proto` do not change.
**What to do:** code of yours that calls the client with the messages does not compile: pass the DTO and read the DTO it
returns, and drop the argument of an rpc without `params:`. `Mapper` converts an enumeration by its constant's name and a
nested DTO or a list of them; it leaves unset, with only a warning on standard error, `bytes` and a date or a decimal
read back: mark such a DTO `@proto` to pass the protobuf message instead (the port guide, "4. gRPC Port"). A 2.x client
you kept as your own on 3.0 (the generate-once marker) stays as it is; remove the marker and the build manages it again,
in the same form. **The 3.0 behaviour:** for a type whose message your code should keep using, mark its DTO `@proto`
(`meta: dto @proto`); the client then takes or returns that message.

### @OneToOne(mappedBy) under JPA: the inverse column

**Who:** the JPA code (Java or Kotlin, any architecture) with a line such as
`customer: Customer @OneToOne(mappedBy="vipProfile")` (#407). **What you see:** that side is the inverse side -
`@OneToOne(mappedBy = "vipProfile")` with no column of its own. The project DDL (`db/schema-*.sql`) no longer has the inverse
table's column (`shop_vip_profile.customer_customer_id`), its foreign key or its unique index, and the mapper no longer
writes the DTO's key of that side (`VipProfileDTO.customerCustomerId` is read, not written). The relation is the owning
side's column (`shop_customer.vip_profile_profile_id`). 3.0 had two columns, which JPA mapped as two separate relations.
**What to do:** where only the inverse column was filled (a pair linked through `VipProfile.customer` or its DTO key), copy
it to the owning side before you drop it. A generated Flyway migration does not drop it by itself: it lists the
`DROP COLUMN` among the commented changes to review.

```sql
-- H2, PostgreSQL, Oracle
UPDATE shop_customer c SET vip_profile_profile_id = (SELECT v.profile_id FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id) WHERE c.vip_profile_profile_id IS NULL AND EXISTS (SELECT 1 FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id);
-- SQL Server
UPDATE c SET vip_profile_profile_id = v.profile_id FROM shop_customer c JOIN shop_vip_profile v ON v.customer_customer_id = c.customer_id WHERE c.vip_profile_profile_id IS NULL;
```

Then drop the column's foreign key, its unique index and the column. A column made `NOT NULL` (the field was required, `!`)
refuses every new row until it is dropped or made nullable. A client that linked the pair through the inverse DTO key sets
the owning side's key instead. **The 3.0 behaviour:** none in the 3.0 code (the 2.x-compatible output, `output = 'v2'`,
keeps both columns). A `mappedBy` that names no to-one field back is a DSL warning, and that field keeps its column.

### Value objects: inherited fields and prefixed columns

**Who:** a value object (`@embeddable`) that extends another one or an `@abstract` class, one inside another under `@embedded(prefix)`, and
JPA with `@embedded(prefix)` where Hibernate makes the tables (`ddl-auto`). **What you see:**
- *Inherited fields are stored.* 3.0 stored none under MyBatis, and under JPA none that come from a value object: no column, `null` in
  every answer. Now each embedding has their columns (`hall_fee`). The next migration adds them, empty; what was sent before is lost.
- *An extended value object is `@MappedSuperclass`.* An entity that embeds the parent once (`spot: Spot @Embedded`) under Hibernate 6.6 or later
  (Spring Boot 3.4) had the child's columns and `spot_dtype NOT NULL`, which nothing fills any more: drop them before you deploy, or
  every insert fails. Only where Hibernate made the table; the project DDL never had them.
- *Names under a prefix.* Fields from an `@abstract` class and those of a value object inside were stored without the outer prefix. They get
  it: `memo` is `home_memo`, `lat` is `home_lat`. `ddl-auto: update` makes the new column and leaves the old one with its values.
- *The override says the whole column.* `@AttributeOverride(name = "fee", column = @Column(name = "hall_fee", precision = 10, scale = 3))`: 3.0
  named it only, so Hibernate made a `decimal(12.5)` `numeric(38,2)`, which rounds, a `string(500)` 255 characters and a `text` a short one.
  The project DDL and a schema of your own had them right, and nothing but the text of the class changes there.
- *A value object inside a value object* in layered JPA is shown, and stored by a create: 3.0 stored it by an update alone. And a part
  marked `@updatable(false)` keeps its first value under MyBatis and behind a prefix too.
- *A value object with `@dto` in ddd and hexagonal Java* compiles: the mapper makes it with its constructor. One that also refers to an
  entity stops the build: put the reference on the entity that holds the value, or leave `@dto` off the value (not under MyBatis).
- *A reference, a collection, another value or a `java.time.Period` that a value object takes from an `@abstract` class* (`createdBy: User @ManyToOne`)
  has no column under MyBatis, as before: the build goes on and says so with a DSL warning. One the value declares itself stops the build. Put it on the entity that holds the value.
- *A relation in a value object under a prefix* (JPA) is read by the column with the prefix, `home_clerk`, which the project DDL always had: 3.0
  read `clerk_clerk_id`, so on that DDL the application did not start. Where Hibernate made the table, the column gets the new name.
- *`!` fields of an `@abstract` class* above an optional value are nullable in that table: 3.0 refused a row without the value.
- *`@unique` on a field of a value object* has a unique index in each place it is embedded or listed, over JPA and MyBatis (`uk_store_home_no`); 3.0 made one
  in no project DDL. MongoDB has one of the document, made at start where `auto-index-creation` is on - with those of a `@unique` field of an
  `@abstract` class and of every `@index` after the first, which 3.0 left out. A second row with a taken value is answered 409.
- *A `datetime` of a value object* is `2026-12-25 10:11:12` in the JSON of ddd, hexagonal, MyBatis and MongoDB, as a row's own is; 3.0 sent and took
  `2026-12-25T10:11:12` there, which is refused now (400). A `date` follows its `@format`. A client that reads or sends one changes with it.
- *The checks of the fields from an `@abstract` class*, and those of a value object inside a value object, are made in the same modes: a request
  without a required one (`memo: string(30)!`), or with one too long, is 400.
- *A sort by a value object inside another* names its parts, `box.pin.tel+`: `box.pin+`, the whole of it, is answered 400.
- *A part the layered DTO holds under a name of its own* (`homeFee @ref(home.fee)`) is stored for a row without the value too: 3.0 answered 200
  and stored nothing.
- *A required part left out of an update* is a 400 where the value is a new one or replaces the row's (`home.spotNo: must not be null`): 3.0
  stored the value without it. A client that sends a part of a value, in ddd, hexagonal, MyBatis or MongoDB, sends all it requires.
**What to do:** where Hibernate made the tables, `ddl-auto: update` widens no column and renames none. Do it yourself before the new version
starts (PostgreSQL shown). Values already rounded to two decimals are lost.

```sql
ALTER TABLE fair ALTER COLUMN hall_fee TYPE numeric(10,3);     -- decimal and money of more than two decimals
ALTER TABLE fair ALTER COLUMN hall_note TYPE varchar(500);     -- string longer than 255, and text
ALTER TABLE store RENAME COLUMN memo TO home_memo;             -- a name that gets its prefix
ALTER TABLE store RENAME COLUMN clerk_clerk_id TO home_clerk;  -- the key of a relation in it
ALTER TABLE store ALTER COLUMN code DROP NOT NULL;             -- a required field of an @abstract class above an optional value
ALTER TABLE stop DROP COLUMN spot_dtype;                       -- and the columns of the child it had
```

The migration that adds a unique index fails where two rows have the same value. Look first, for each `uk_` index it makes:
`SELECT home_no FROM store GROUP BY home_no HAVING COUNT(home_no) > 1`.

**The 3.0 behaviour:** no setting; without `@unique`, or with `@unique(false)`, there is no index. `output = 'v2'` writes what 2.x writes.

### @transient fields

**Who:** a field marked `@transient` over JPA or MongoDB. No guide named the word, and 2.x does not read it. **What you see:** the field is in no
column and no document any more; MyBatis already kept none. A new row's value is gone after the request, and a row read back has none. The column
stays in the table with its values: the next migration lists it for you to drop. A `!` field's column is NOT NULL and refuses every new row
until it is dropped or made nullable. **What to do:** take `@transient` off a field whose values you keep, before you build - the code is then what 3.0
wrote. Otherwise drop the column. A search or a `@unique` on such a field stops the build and says so.
**The 3.0 behaviour:** the field without the word.

### @column on an enumeration field

**Who:** a field whose type is an enumeration with `@column`, `@col` or `@db`: `role: UserRole @column(ROLE_CD)`. Under JPA
(Java or Kotlin, any architecture) with any of the three; under MyBatis with `@db`, as it read `@column` and `@col` already. The
same for a list of values (`List<String>`) and a field of a type the DSL does not have, of an `@abstract` parent, and of an
`@embeddable`. **What you see:** the column is the one you named, `role_cd`; 3.0, like 2.x, left the name out without a word and
kept the field in `role`. The entity or `orm.xml`, the mapper XML, the DDL and `schema.yml` say the new name, and an `@Index` that
named the old column names the new one. Under `@embedded(prefix)` nothing changes: `prefix_role`.
**What to do:** rename the column before the new code runs. `elcoreMigrationCheck` lists each one, and where no
migration renames them the build that changes them says so, once: `This build calls these columns otherwise`.

```sql
-- PostgreSQL, Oracle
ALTER TABLE member RENAME COLUMN role TO role_cd;
-- H2
ALTER TABLE member ALTER COLUMN role RENAME TO role_cd;
-- SQL Server
EXEC sp_rename 'member.role', 'role_cd', 'COLUMN';
```

Where a name goes from one enumeration to another the order counts, or a field reads the other's values: `role @column(rank)` beside
`rank @column(rank_cd)` renames `rank` first, and two that change places go over a third name. The lists say which goes first.
Children of one table (`@rollup`) may share the column: where one keeps `kind` and another has `kind @column(kind_cd)` now, add
`kind_cd` and copy the values of that one's rows: `UPDATE payment SET kind_cd = kind WHERE dtype IN ('CARD')`.

With `ddl { migration = 'flyway' }` the next build writes all of that as a migration, once, and the values stay. After it the name is the DSL's:
two fields that change names with each other later leave the same columns, so nothing is written and each reads the other's values, as for any field. With
`ddl-auto: update` Hibernate would add `role_cd` empty beside `role`, and every row read as if it had no role: rename first. With
`validate` the application does not start until the column is there. SQL you wrote yourself - a native query, a `@formula`, a
port's SQL, a view - has to say `role_cd` too. **The 3.0 behaviour:** take the word off the field, or name the column it has:
`@column(role)`.

### A key that is an enumeration

**Who:** over JPA (Java or Kotlin, any architecture), an entity whose key is one enumeration with a code, `subject: Kind @id` with
`Kind: enum @db(code)`, and rows in its table. 3.0, like 2.x, generated such a one that ran for a member of an aggregate (ddd and
hexagonal) and for an entity with neither `@expose` nor `@service`; the others did not compile. A key of several fields with such an
enumeration too, in Kotlin and with `mapping: xml`; in Java with annotations it had the code. **Not concerned:** an enumeration without `@db`; MyBatis and MongoDB.
**What you see:** the key has the code (`WOD`), as every other column of the enumeration, and as the DDL always said. Hibernate had kept
the constant's number: a `0`, in a number column (tables it made itself, and the DDL with `mapping: xml`), or as text in a `VARCHAR`. The columns
that hold such a key had it too: a reference, a list of values, a subclass's table, an `@audited` table. The new code finds none of
these rows: 404 or an empty list, and 500 (`Unknown Kind code: 0`) where another row points at one.
**What to do:** give the rows their codes before the new code runs. `elcoreMigrationCheck` (Java; a Kotlin project has it from the build) lists the columns with the statements for
your databases, and the build that changes the code says the same, once: `A key that is an enumeration is kept by its code from this
build on`. `SELECT DISTINCT kind FROM topic` tells whether there is anything to do: a number is a row to change, a code is not. Two forms are
written, by what the column is. The one for a number fits both; the one for a text is shorter:

```sql
-- The column is a text with the number in it. Drop its foreign keys, and add them again after.
UPDATE topic SET kind = CASE kind WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN' END WHERE kind IN ('0', '1');
UPDATE remark SET topic_kind = CASE topic_kind WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN' END WHERE topic_kind IN ('0', '1');
-- The column is a number (PostgreSQL). A new one takes its place, then the key and the foreign keys.
ALTER TABLE topic ADD COLUMN kind_new VARCHAR(3);
UPDATE topic SET kind_new = CASE CAST(kind AS VARCHAR(10)) WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN' END;
ALTER TABLE topic DROP COLUMN kind CASCADE;
ALTER TABLE topic RENAME COLUMN kind_new TO kind;
ALTER TABLE topic ALTER COLUMN kind SET NOT NULL;
ALTER TABLE topic ADD PRIMARY KEY (kind);
```

The numbers are the constants' places in the enumeration as it was when the rows were made: where you reordered it since, correct them.
The statements may run twice, unless a code is itself the number of another constant - they say so then, and PostgreSQL gets the
form for a number alone, since it would refuse the shorter one. With
`ddl { migration = 'flyway' }` the next migration has it among the changes to review, commented out, once: the schema has not changed, so
no later one shows it. `ddl-auto: update` does not do it: Hibernate 6.6 makes the column a text at the start and leaves the number in it,
which the form for a number takes too. **The 3.0 behaviour:** there is no setting for it.

### The text after -- is a description

**Who:** a model with an annotation of the DSL in the text after `--`, on a line of an entity, a DTO, an enumeration, a port, a method or a parameter: `note: string(60) -- not @readonly`,
`meta: entity -- was @expose once`. A text with an `@` was read for annotations as the rest of the line, in 2.x and up to 3.1.0-rc5, whatever the guide said. **Not concerned:** an address
(`admin@acme.com`), any other `@` that is no word of the DSL; the code 2.x generates (`output = 'v2'`).
**What you see:** a DSL warning for each such line, with what is no longer so: `[shop] Item meta: the text after -- is a description: @expose in it is not read (it was until 3.1.0-rc5), so Item
has no REST API by it. If it is meant, write it before the --, else without the @`. What the word did is gone from the code: an API, a guard, a column. `elcoreMigrationCheck` lists the lines
before the new code is written, and `elcoreValidate -Pstrict` fails on them.
**What to do:** look at each line. Write the annotation before the `--` where it is meant - first of all one that guards or hides: `@access`, `@owner`, `@password`, `@encrypt`, `@readonly`,
`@writeonly`. Else write the word without the `@`, and the warning is gone. A text with an `@` is the label now, as any other: it was none before.
**The 3.0 behaviour:** there is no setting for it.

### Layered states: commands and read-only fields

**Who:** a layered entity (JPA, MyBatis or MongoDB; Java or Kotlin) with `states:` and a service (`@expose` or `@service`)
(#320). 3.0 wrote nothing for it but a warning. **What you see:** for each move, the CoreService gets `ship(id)` - the row read
(404), `@access` checked, the state checked (409 `state.<Entity>.<field>.ship`), the move, the `@stamp` times, an empty
`onShip(entity)` your service may override, the save - and the API gets `POST /{id}/ship` (a GraphQL mutation where GraphQL
is on, `canShip`/`ship` in the TypeScript client). `delete:` is checked before a delete (409 `state.<Entity>.<field>.delete`).
The state field and the `@stamp` fields are read-only in requests: an update that sends them changes nothing.
Not written (a warning says so): a move whose command takes parameters, an entity without a service, a `@readonly` one, a
composite key.
**What to do:** a client that changed the state with an update calls the command instead; a delete in a state `delete:`
does not list is refused. **The 3.0 behaviour:** no setting - declaring `states:` is the opt-in; without `states:` the entity
gets no initial state either.
**A lifecycle you wrote by hand for 3.0** (`elcoreMigrationCheck` lists what it finds of the first, the third and the last):
- a method `ship(String)` of your `XxxService`: the CoreService now has one of that name. With another return type or weaker access it
  does not compile. With the same one it becomes the override, and the generated checks do not run. Remove it, or rename it;
- a controller of your own that serves `POST .../{id}/ship`: Spring stops at the start with "Ambiguous mapping". Remove one of the two;
- code that sets the state on a DTO and saves it (`dto.setStatus(SHIPPED); update(dto)`): the call returns and stores nothing. Call `ship(id)`;
- `@stamp` that was only a warning and cannot be written (on a `string`, of the initial state, of a state that does not exist) stops the build;
- rows stored without a state: every move and a delete of them is a 409, and no request can set the state. Repair them in the database:
  `UPDATE orders SET status = 'PLACED' WHERE status IS NULL;`

### Nested rows for the holder's readers

**Who:** the 3.0 code (every mode, language and architecture) with a DTO that carries a whole row of another entity
(`product: Product @ManyToOne @dtype(ProductDTO)`) not everyone may read, where every reader of the holder may read it
(#321) - a `Coverage` and its `Product` both read at `read=MANAGER`. **What you see:** read one, search and export answer
the row (3.0 left it out); the TypeScript type and the sortable paths gain it. Create, update, a command, `me()` and sign-in
answer it as `null`, and a row sent in a create or update never writes the referenced entity. The identifier stays.
**What to do:** check that your clients accept the field. **The 3.0 behaviour:** `config: nestedRows: public` in the
domain's `env.yml` (domain-wide). A domain that said `nestedRows: readers` in 3.0 sees no change and may drop the line.

### Embedded values in layered JPA DTOs

**Who:** layered JPA (Java or Kotlin) with an embedded value whose type is `@embeddable @dto` and whose field has no `@dtype`
(`fromAddr: Address @Embedded`) (#484). **What you see:** the entity's DTOs gain the field as the embeddable's DTO,
`private AddressDTO fromAddr;`, as `@dtype(AddressDTO)` would declare it: checked with it (`@Valid`; a required one, `Address!`,
is required on create), and copied both ways by the mapper - responses carry it, and a create or an update that sends it
stores it. The TypeScript type gains it. 3.0 left it out of the DTO and the mapper without a word (so did `output = 'v2'`,
which now writes it as 2.x does, toward the DTO only; its TypeScript client gains the field too). A DTO of no entity
(`addr: Address`) and an embeddable's own DTO (`AddressDTO.geo`) hold such a value the same way. An `@embeddable` without
`@dto` stays out, and a DSL warning says so: `[shop] Shipment.point is left out of ShipmentDTO: GeoPoint has no @dto`.
Search DTOs do not change. The check lists the fields.
An update writes the parts it sends into the stored value, with an explicit `@dtype(AddressDTO)` too, where 3.0 replaced the
value with one made from the DTO: what the update leaves out is kept - a part a skip-null update does not send, a `@writeonly`
part the response did not show, a `@Mask` part sent back as shown. An embeddable of another domain is written back as well, and
DDD and hexagonal now copy one both ways (3.0 copied it neither way).
**What to do:** where you added such a field to a DTO or to the mapper by hand, remove your copy; check that your clients
accept the field. The DTOs carry `@AllArgsConstructor`: a hand-written `new ShipmentDTO(...)` with every argument gains one
per new field. To hold an embeddable without `@dto`, give it `@dto`. **The 3.0 behaviour:** no setting; DDD, hexagonal,
MyBatis and MongoDB keep the value class, as in 3.0.

### Search DTO properties

**Who:** a project whose search DTOs depended on the order of the entities or the files (#376): an `@expose` entity and a
`@service` entity on the same `@extend` parent, or a `@searchable(entity=X)` DTO written in the DSL for an `@expose` X.
**What you see:** a search DTO that came before its `@expose` sibling gains the parent's fields (the mapper's `toSpec`, the
TypeScript type); a search DTO written in the DSL and built after X's loses X's own fields that have no `@search` of their
own. A request that still sends a lost property is not refused: the property is ignored, so the search finds more rows.
**What to do / the 3.0 behaviour:** to keep an own field, give it a `@search` on the entity (`price: int @search(eq)`); to
keep a parent's field out, mark it `@searchBypass` on the parent (it then leaves every search DTO of the entities that
extend that parent, `@expose` ones too). The check lists each search DTO whose properties differ from
`.elasticore/generated-base.zip`.

**Who:** a project with an `@expose` entity whose DTOs leave out a date (`--`, `@jsonignore`, or not in the DTO at all), or a field a search sorts by.
**What you see:** the search DTO has `birth` where it had `birthFrom` and `birthTo`, and a sort by a field taken out with `--` answers 400 `no-such-property`.
The build that changes a search DTO names the properties that are gone. **What to do:** where a screen searches by the range, write `birth: date @search(between)` on
the entity; where it sorts by the field, show it in the DTO.

### Kotlin search DTOs declare what the Java ones declare

**Who:** Kotlin over JPA (layered, DDD, hexagonal) with a field of an entity's own declared with a `@dtype` that its search
compares: an enumeration - `status: OrderStatus @dtype(String)` with `@search(eq)`, `@search(in)`, the equality `@expose`
derives, or an enumeration of another domain. **What you see:** the search DTO holds the model's type, as the Java one does:
`var status: OrderStatus? = null` (3.0: `String?`). Unchanged: a bare `@search` (`String`), `@search(isnull)` (`Boolean`), a
list searched with `in` (`List<String>`), a field a search DTO written in the DSL declares itself, MyBatis, MongoDB and the
TypeScript client; an embedded value of the entity's own is in no search DTO, in either language. A base type with another
`@dtype` (`int @dtype(Long)`) changes the same way; its DTO mapper did not compile in 3.0. **REST:** a request sends the
enumeration's JSON form - for one with a code column its code, the stored value, as before (`"O"`); a value that is no
constant of it, which found no row in 3.0, is refused when the request is read. **GraphQL** (where it is on): the search
input's property is the enumeration's GraphQL enum, its constant names (`OPEN`), where 3.0 took a `String`. **What to do:**
Kotlin code that sets such a property sets the model's type (`searchDTO.status = OrderStatus.OPEN`); a GraphQL client sends
the constant's name. **The 3.0 behaviour:** no setting.

### Words search under MyBatis and MongoDB

**Who:** `mode: mybatis` or `mode: mongo` with `@search(words:...)` on a search DTO field
(`keyword: string(50) @search(words:name, description, category.name)`, no space after `words:`) (#410). **What you see:** 3.0 left the condition
out with a warning, so the search box matched every row; 3.1 searches it as the JPA code does - every word in one of the
paths, ignoring case (`LIKE` under MyBatis, a regex under MongoDB). A search that sends the property now narrows.
A path the mode cannot reach (MyBatis: a relation of a joined row or of a collection's row; MongoDB: a path through a
reference) is a DSL warning and is left out; with none left, a DSL warning says the box narrows nothing. Under JPA, a path
through a relation carried with `@dtype` is now searched too. **What to do:** check the screens that use the search box.
**The 3.0 behaviour:** no setting.

### Misspelled annotations and @relation

**Who:** a model with a word after `@` that ElastiCORE does not read (#399), or `@relation(mappedBy=...)` copied from older
guides (#403). **What you see:** a DSL warning - `Category.description: @requird is not an annotation ElastiCORE reads - did
you mean @required?`, and for `@relation` `did you mean @OneToMany(mappedBy=...)?` (or `@OneToOne`). Nothing generated
changes and the build goes on, but `elcoreValidate -Pstrict` fails on it.
**What to do:** fix the spelling - the annotation then applies, so the generated code changes (`@required` is a `NOT NULL`
column and `@NotNull`). `@relation` was never read: write what it meant, which changes the mapping (see the `@OneToOne`
subsection above), or delete it to keep the field as it is generated. **The 3.0 behaviour:** a word of your own (read by a
rule set of yours) is not warned once the domain's `env.yml` declares it under `annotations:`.

### Removed DSL: domainService, processManager, @specification

**Who:** ddd and hexagonal projects with `domainService:`, `processManager:`, `@specification` or
`namespace.processManager` (#370). **What you see:** none of them is generated. The build passes and prints one notice for
each under `[elcore3] DSL no longer read since 3.1 - remove it (a notice: -Pstrict does not count it):`, naming the code to
write. A class 3.0 generated for them that your code still uses or extends is kept (`... still uses it - kept`); one you
edited is yours (`... it is yours now; delete it, or move what you wrote.`, said once); an unused, unedited one is removed.
`src/main/ts/XxxSpecifications.ts` is handed over to you.
**What to do:** write the replacements, then delete the declarations and `namespace.processManager` (keep
`namespace.domainService`); the kept classes go on a later build once nothing uses them. A domain service is a `@Service`
in the `domain.service` package that takes the repository ports in its constructor; a specification is a static
`Predicate<Order> highValue()` in a class of your own. A process manager is a listener - copy what its base did:

```java
@Component
public class LoyaltyListener {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)   // where the handler writes
    public void on(OrderPlaced event) { ... }
}
```

Without `fallbackExecution` an event published outside a transaction is dropped; without `REQUIRES_NEW` a write after the
commit joins the finished transaction and is not committed. A plain `@EventListener` runs in the caller's transaction.

### The root blueprint/env.yml

**Who:** a project with `src/main/resources/blueprint/env.yml` (#248), which 3.0 did not read. **What you see:** its keys
apply to every domain of that folder, below each domain's own `env.yml`; the build prints
`[ElastiCORE] blueprint/env.yml: N settings inherited by M domains`, and `-PlistRules` marks those settings with `*`.
`domainName` and `enable` there are warned about and ignored. **What to do:** if the file is a leftover, delete it or move
it. **The 3.0 behaviour:** without the file, every domain is read as before (`elasticore-env-guide.md` 1-1).

### fieldErrors: values and labels

**Who:** every 3.0 application that answers a 400 with `fieldErrors` (#398). **What you see:** each entry gains `values`, what
the constraint declares (`"values": {"max": 50}`); a message of yours written with `{0}` (`Size.keyword={0}: up to {1}
characters`) says the field's label in the response's language instead of the property name; a parameter constraint's
built-in message is said in the request's language. The TypeScript `ApiError` gains `fieldValues`.
`<Domain>ApiErrors` is generate-once: one you never edited is rewritten with the change; an edited one keeps answering
without `values` until you take over the one-line change per handler (`elasticore-rule-guide.md`, 400 field validation).
**The 3.0 behaviour:** a client that reads `field`, `code` and `message` is unaffected. To keep the property name in `{0}`,
name the field in your messages Spring's way (`keyword=keyword`), or set `spring.messages.use-code-as-default-message=true`.

### TypeScript client: XxxColumns

**Who:** the TypeScript client of an enumeration with columns besides its codes and labels (#397). **What you see:** the
enumeration's `.ts` gains `XxxColumns`, those columns by value (`NotificationKindColumns[NotificationKind.COMMENT].mutable`);
nothing already there changes. A value not of its column's type is `null` with a DSL warning. **What to do:** nothing; a
list you keep by hand on a screen can read it instead (`elasticore-dsl-guide.md`, "5. Enumeration definition").

### Fields an entity takes over from an @abstract class

**Who:** an entity with `@extend(Base)` where `Base` is `@abstract`, in the 3.0 code of every mode, language and architecture.
**What you see:** a field of `Base` does what it does when the entity declares it itself. Before, some rules looked at the
entity's own fields only, mostly without a word:

- A relation of `Base` (`buyer: Buyer @ManyToOne`, `@OneToOne`, a list of members) is in the DTO, in the search DTO and in the client,
  and what a request sends for it is stored. It was in none of them: a create answered 200 and the column stayed `NULL`.
  So it is with a value object (`@embeddable @dto`) that extends `Base`: its key is stored in each place the value is held. In layered it
  is so of a relation of an entity above, too (`Diesel` with `@extend(Engine)` and `Engine.maker`), which `ddd` and `hexagonal` had.
  A client that sent the key (`buyerBuyerId`) is heard now, and one of a required relation (`buyer: Buyer!`) must be sent: a create
  without it answers 400 and names the key. Before, every create of such an entity was a 400 (`A required value is missing.`).
- `states:` may move a field of `Base`; `@stamp`, `@snapshot` and `@compute` of `Base` are filled in. A DSL warning had said that the
  lifecycle is left out. The state is then moved by its commands alone: a client that set it with
  `PUT` sends the command, `POST /sale/1/close`. A root that has no commands (`@editable` on its `meta:` under
  `ddd` and `hexagonal`) goes on taking it in a `PUT`; the build says so.
- `@signin` finds its `@login` and `@password` in `Base`, and the login is unique in the table of the entity that signs in.
- Under `ddd` and `hexagonal`, `@editable` on a field of `Base` opens it to `PUT`: with no `@editable` field of its own the root had no
  `PUT` (405), and has one now that takes such fields and no other.
- A root with an `@editable` field of its own goes on taking the fields of `Base` that say nothing, the relations among them - one it
  declares itself without the word is refused (422). The build names them once for each such entity:
  `[Shop] Sale: PUT sets note, rank of the @abstract class above, which say no @editable - ...`.
- Under `ddd` and `hexagonal`, a relation of `Base` to another root is held by its identity, as one of the entity's own is: `buyerId` in
  the entity and in the DTO. The column stays. A key that names no row answers 404 (`reference.Sale.buyer`).

**What to do:** look at the DTOs of such entities in the diff, and mark a relation the API is not to have (`@readonly`, `@access(admin)`, or
`buyer: --` in a DTO of your own). Where the build names fields a `PUT` sets, write `@editable` on them in `Base` to keep it, or `@readonly` to
close them. A build with `-Pstrict` that passed stops on these warnings until they are answered; so it does, in layered, on an `@abstract` class with
`@snapshot` or `@compute`, which only `ddd` and `hexagonal` work out. Code of yours goes on compiling and working: `getBuyer()`, a JPQL query or a `Specification` over `buyer`, and `setBuyer(buyer)`, which sets `buyerId` too - it is
deprecated and goes after 3.1; call `setBuyerId(buyer.getBuyerId())`. After `setBuyerId` with another key
`getBuyer()` is `null` until the row is read again. A relation several aggregates see differently (`Base` is the parent of a
member of the buyer too) stays an object, as with `@objectref`; so does one whose key a DTO of yours names (`buyerBuyerId: long
@ref(buyer.buyerId)`), and that line goes on working. Take the line out to have `buyerId`.

### Libraries the application does not use

From 3.1.0-rc7 the Gradle plugin no longer puts Guava, JavaParser and java-diff-utils on the application's runtime class path,
and without an HTTP port in the blueprint neither WebFlux, Netty and `jackson-dataformat-xml`
(`elasticore-env-guide.md` 3-2). The generated code is the same.

- **Your code, or a library of yours, uses one of them** and the build does not declare it: declare it. Without it the
  application answers `NoClassDefFoundError` where it is used.
- **A client reads your API as XML**: Spring MVC answered XML because `jackson-dataformat-xml` happened to be there. Declare it
  to keep that; without it `Accept: application/xml` answers 406.
- **A generation task of your own** (`JavaExec`) that runs on the application's `runtimeClasspath`: use the plugin's `elcore3`.

### From a 3.0 before 3.0.261220

This chapter compares 3.1 with the last 3.0. Coming from 3.0.261207 or earlier, these change as well:

- A `void` method of an HTTP port throws `HttpPortException` on every 4xx and 5xx. Where a `DELETE` answered 404 means "already gone", catch it and check `getStatusCode()`.
- A port without an address fails with `shop.NoUrlPort.url is not set`; it called port 80 of its own host.
- A form post sends the names, enumeration codes and numbers of the JSON, and a list as one field per element. To send another form, take a `MultiValueMap` in place of the DTO.
- A domain with neither `namespace.control` nor `namespace.base` gets no REST controller. Set `namespace.control` to serve the API.
- `BadRequestException` is a 400 where no handler takes it. It was a 500.
- `Mapper.of` and `JoinSpec.findAll(em, dto)` give an enumeration of another class the constant of the same name, or null, and pass a list on item by item.
- `elcoreValidate -Pstrict` fails on new warnings: a type read otherwise than it looks (`decimal(10, 2)`) and an `@invariant` that cannot be read.
- `@search(isnull)` is deprecated. The build names the `@searchFlag` to write instead.
- Before 3.0.261207: a `pageSize` above 1000 is a 400 (`@expose(maxPageSize=N)`, `config: maxPageSize`). Before 3.0.261124: so is a sort by a property the answer does not show.

### Smaller changes

- **The dates of a form post**: a `datetime` a port sends as a form goes as the JSON writes it, `paidAt=2026-12-12 10:15:30`; 3.0 sent `2026-12-12T10:15:30.123`. A `date` with a `@format`
  goes in that form, a `time` with its seconds. It changes with the runtime library alone. Where the receiver needs the old form, give the field a `@format`, or send a `MultiValueMap`.
- A sort by an `@encrypt` field is a 400 (#545): the column holds no order a reader would know.
- The search DTO of `dto @searchable(X)` and of a plain `entity @dto` is a view of X (#492): a sort outside X's sort list is a 400, X's `@sort` is the default order, and a search of an
  encrypted field of X, or through one, stops the build.
- The 2.x-compatible rule set (`publisher.rules: [jpa-springboot]`) writes no `to<X>DTOList` and `to<X>List` for an `@embeddable`. Code of yours that calls them maps the list itself.
- Ossie export: an expression only one database reads (a sub-query in `@formula`) stands under `nonportable_dialects`, no longer under `dialects`.
- A list of entities without `mappedBy`, whose entity points back (`articles: List<Article>`, with `board: Board` in Article), is read by that field, as 2.x read it, and the build says so.
  3.0 and the 3.1.0 candidates before rc6 kept the pairs in a table of their own. If that table holds rows the column does not, copy them first, or keep it with `@jpa:JoinTable`.
- **Rows with a rounded decimal code** (over JPA: an enumeration whose `@db` field is a `decimal`, and a code with more than two digits behind the point, `new java.math.BigDecimal("2.2525")`): the column was
  `DECIMAL(38,2)`, also for `code: decimal(9,4)`. A row was stored with `2.25`, and every read of it answered 500. The generated column has room for every code now; where the field says less, a warning names the type to
  write. Change the column in the database, or new rows are rounded too, and then the rows. On H2 and PostgreSQL: `ALTER TABLE item ALTER COLUMN rate SET DATA TYPE DECIMAL(9,4);` and
  `UPDATE item SET rate = 2.2525 WHERE rate = 2.25;`. A migration of `ddl { migration = 'flyway' }` has the first of the two commented out, for you to review. Where two codes were rounded to one number, the rows do not say
  which it was. MyBatis could not write such a row, and MongoDB keeps every digit.
- **Rows a database port wrote with an enumeration** (`port:` with `meta: dbms`, 3.0 and 3.1 until now): an `UPDATE` or `INSERT` whose parameter is an enumeration kept by `@db(...)` stored the place
  of the constant (0, 1, over JPA) or its name (over MyBatis), not its code, and a read of such a row answers 500. The new code writes the code; it does not repair the rows. For `OPEN: OPN`, `SHUT: SHT`:
  `SELECT * FROM item WHERE status NOT IN ('OPN', 'SHT')` finds them; `UPDATE item SET status = 'OPN' WHERE status IN ('0', 'OPEN')` and `... 'SHT' WHERE status IN ('1', 'SHUT')` repair them. A `boolean` code,
  and numbers that are places too (1, 2), do not show it: over JPA the second constant was stored as `true`, whatever its code.
- `@cascade` on a `@ManyToOne` field is a DSL warning. Nothing was cascaded in 3.0 either: a request whose reference has no key was a 500, or a 200 that
  lost the row, and is a 400 (`reference-incomplete`). In layered JPA so is any reference sent as an object without its key. Send the key, or model it `@OneToOne`.
- A field with `@default` (also in the 3.0 releases after 3.0.261221): the DTO of an entity starts empty, and the default is
  given where a row is made. An update that leaves the field out keeps what is stored, where it wrote the default over it - look
  at the rows partial updates went over. `new ItemDTO().getStock()` is `null`, and in Kotlin a required one is declared `Int?`:
  code of yours that reads the default from a new DTO reads it from the entity ("@default" in `elasticore-annotation-guide.md`).
- A `date` searched with both ends, over JPA (the same releases): the rows of the day after `To` are no longer in the answer. A
  caller that sent an earlier `To` to make up for them stops doing that.
- `./gradlew elcore` (the same releases) generates the code the build does, where it was the 2.x generator in every project. An
  `elcore` task written by hand stops at a project's 3.0 code and says so: use the plugin's.
- A field of a related row in a layered DTO over JPA (`buyerTitle @ref(buyer.title)`) is written only where the row's own API
  takes it; "@ref(fieldPath)" in `elasticore-annotation-guide.md` lists the fields that are read alone now. A client that
  changed one of them under the other DTO's name sends it to the row's own API.
- Such a field is written only while the request leaves the relation where it is. A request that changed the relation and the field at once
  (`buyerNo: 2, buyerTitle: "..."`), and a create that set one, no longer change the related row: change it by its own API. Before, a
  sale pointed at buyer 2 and sent back as it was read gave buyer 2 the name of buyer 1. Look at rows changed that way if your
  screens let a user choose another row next to such a field.
- Native queries over JPA (`nativeQuery: true` in `repository:`, or your own `@Query(nativeQuery = true)`) work on every Spring
  Boot version. An application with one did not start on 3.4 and later (`NoSuchFieldError: allowComplexParsing`, on 4.1
  `NoSuchMethodError`), and on 3.3 the query failed when it was called: `elasticore-base` brought JSqlParser 4.0 along, and Spring
  Data reads native queries with the one it finds. It brings none now: an `exclude` you added for that can go. Without a
  JSqlParser, Spring Data cannot derive the count of a page of your own native `@Query` with `WITH`, `UNION`, `SELECT DISTINCT s.*`,
  a subquery in its `FROM` or an `ORDER BY` inside a subquery: the call fails with an SQL error. Give it a `countQuery`, or add
  `com.github.jsqlparser:jsqlparser` in the version your Spring Data is built with (Spring Boot 3.3: 4.9, 3.5: 5.2, 4.0 and 4.1: 5.3).
- A native query of `repository:` over JPA with `pageable: true` takes the `Pageable` as its last parameter, as the DSL guide says.
  3.0 left it out: one that returned a `Page` kept the application from starting, one that returned a `List` answered every row. Your
  code that calls such a method passes one - `PageRequest.of(0, 20)`, or `Pageable.unpaged()` for every row - or the DSL drops
  `pageable: true`. The same goes for a DTO projection, which answers a `List`. New DSL warnings name native queries that fail when they are
  called (DSL guide, "Repository definition"), so `elcoreValidate -Pstrict` fails on such a query until it is changed.
- DSL warnings and model check failures start with the blueprint file and line (#527), and `validate.md` lists the warnings.
  A script that looks for a line starting with `[domain]` looks behind `file.yml:12: ` - or reads `validate.json`.
- `ossie-export`: `elcoreValidate` checks `semantic_model.yml` as the other generated files. It fails on one that is not up to
  date, and `-Pstrict` on a warning of the export (`[ossie] ...`), which a build printed and no check counted: generate and commit
  the file, and for a warning change what it names - a key marked `@writeonly`, say - or run the check without `-Pstrict`.
- `updateBySpecification(dto, searchDTO)` over JPA, with a search that asks for nothing, updated every row. It is refused now, as
  MyBatis and MongoDB refused it: `IllegalArgumentException: Update condition is missing. Full table update is not allowed.` Only
  code of yours calls it. Where every row is what you mean, say so: `updateBySpecification(dto, (r, q, cb) -> cb.conjunction())`,
  in Kotlin `updateBySpecification(dto, Specification { _, _, cb -> cb.conjunction() })`.
- A join table whose columns an annotation of yours names (`@jpa:JoinTable(name = ..., joinColumns = ..., inverseJoinColumns = ...)`),
  with the project DDL: the DDL had Hibernate's default names, so the database it made lacked the columns the application uses. It
  has them now, and with `ddl { migration }` the next migration adds them. Where you added them by hand to make the application
  start, that `ADD COLUMN` fails: take the statements for that table out of the migration, and keep `schema-state.json`.
- A name declared twice in a domain is a DSL warning with both places, so `elcoreValidate -Pstrict` fails on it: an entity in
  two files, a `fields:` or a field written twice in one. One of the two was dropped before too, without a word; the generated
  code does not change. Put the two together, or rename one (`elasticore-dsl-guide.md`, chapter 1). It fails on two names that
  differ in case only as well, where they are one source file on Windows and macOS (`Order`, `order`) or two fields with one getter.
- ddd and hexagonal over JPA, a root that other entities extend: `@jpa:DiscriminatorColumn(name = "kind")` or `@jpa:DiscriminatorValue("P")`
  **with `@jpa:Inheritance` beside it** counts now. Before, it was written where JPA does not read it: the rows have the column `dtype` and the
  name of the entity, and under `JOINED` neither. The build prints the statements for them once (`ALTER TABLE vessel RENAME COLUMN dtype TO kind;
  UPDATE vessel SET kind = 'P' WHERE kind = 'Vessel'`): run them before the application starts, or write them into the next migration in place of its `ADD COLUMN`.
- The same two **without `@jpa:Inheritance`** are read as little as before, and a new DSL warning says so. The rows keep the column `dtype`
  and the name of the entity: run nothing for the upgrade. For the names of the DSL run the statements the warning prints (a rename and an
  update), and write `@jpa:Inheritance(strategy = InheritanceType.SINGLE_TABLE)` beside the two: only together do they go to the class
  JPA reads. `ddl-auto: update` renames nothing.
- JPA: a class line of `@jpa:` (`@jpa:Where`, `@jpa:SQLRestriction`, `@jpa:SQLDelete`, `@jpa:Immutable`, `@jpa:Cache` and the like) stands on the
  entity's class, where Hibernate reads it. Two things change by that. Under ddd and hexagonal it moves from the generated `NoteBase` to
  `Note` (a row filter stands on both); and in every architecture an entity has the row filter of its `@abstract` parents, with their `@Immutable`,
  `@OptimisticLocking`, `@Cache`, `@Cacheable`, `@Check` and `@Synchronize`, as the 2.x code of a parent with a key had. On Spring Boot 3
  such an entity answers fewer rows after the upgrade: those the filter leaves out are in no list, search or count, and are 404 by
  their key. No entity answers more. A filter such as `gone = 0` leaves out the rows whose column is `NULL` as well: count them before you upgrade
  (`SELECT count(*) FROM note WHERE gone IS NULL`). On Spring Boot 4 the filter held already, and the rest changes as said here. A delete runs the
  statement of `@SQLDelete`, and an `@Immutable` row is no longer updated. `Note` is your class: a build merges the line into it, and warns
  with the line to paste while it is missing. Where an entity is to go on answering those rows, take the filter off the parent and write it on
  the entities that need it.
- JPA: a row that refers to one a row filter hides (`Loan.card`, with `@jpa:SQLRestriction` on `Card` or its parent) is answered with the key and
  without the card, and can be changed; one in a value object too (under ddd and hexagonal without the key in the answer: env guide 6-9). A reference changed to a hidden row is a 404 (`reference.Loan.card`). One such row was not found by its key and
  failed a whole page of a search (404, or 500): under ddd and hexagonal on Spring Boot 4 (on 3 too if `Card` is `@editable`), and in layered with a required reference (`Card!`). In layered the reference is fetched as before.
  The class has the column once more beside it, read-only and without a getter: `card$cardId`. The build merges it into your class. A listener of the runtime, `HiddenKeys`, keeps it (env guide 6-9); your own copy of the runtime (`runtimePackages`) takes the class and its service file (rule guide).
  **Your own code** gets a loan it did not get, if the reference is required (`Card!`) and the card hidden: in layered from every `em.find` and query; under ddd and hexagonal from `left join fetch l.card` (it threw `FetchNotFoundException`) and from
  `em.find` or a query with an entity graph of `card` (they left it out), in Kotlin from every one if `Card` has a reference of its own. `loan.getCard()` is `null` then: check it before you use it. Where it is not read with the loan (Java, ddd and
  hexagonal) it is a proxy that throws `EntityNotFoundException` at its first use, as before. The key is `loan.getCardId()` under ddd and hexagonal, and `l.card.cardId` in JPQL everywhere. `join fetch l.card` and a path such as `l.card.name` leave the loan out, as before.
  **Look at your rows** if, in layered, `Loan` says `@dynamicupdate(false)` or a rule of your project takes `@DynamicUpdate` off: each update of
  such a loan stored `NULL` for its card. In a value object (`Place.keeper`) each change of the value did. `SELECT * FROM loan WHERE card_card_id IS NULL` finds the loans without one; a backup says which had one.
- JPA: a delete takes the hidden rows along that point to the row: those of an `@onDelete(cascade)` and the members it holds, as it does the others. In layered the foreign key
  refused such a delete until now (409 `referenced`). `@onDelete(restrict)` counts them and says how many are hidden. To keep them, say `setNull` or `restrict`.
- A search's text of white space or control characters alone asks for nothing, in every store and language: the condition is left
  out, and an update by such a search is refused. Before, JPA took a control character, and MyBatis and MongoDB (Java) a no-break or an
  ideographic space, for a value. Each mapper, MyBatis XML and MongoDB repository with a searched text changes by that line.
- A word, a key, a section or a setting that nothing reads where it stands is a DSL warning, and so is a name that names nothing (`methods:` of an
  entity there is not, a `@searchable` field it does not have). `elcoreValidate -Pstrict` fails on it. Each did nothing before too, and the generated code
  does not change: take it out, or write what the warning names (the annotation guide, at the start; `elasticore-dsl-guide.md`, chapter 1).
- JPA: a create, an update and a command answer the row as stored: the new `version`, the stored value of an `@updatable(false)` field, a
  decimal with its digits (`2.00`). An update answered the old version before, so sending that answer back was a 409. It takes no more
  statements, but one `SELECT` for an entity with a `@formula`; `PUT /batch` reads its rows in one. A service called inside a longer transaction of
  yours (an import that saves many rows) does not flush for its answer, which then has the old version and the digits you gave, as before.
- `PUT` without the row's key is a 400 (`code: key.required`) in every store. It was a 500 over JPA and a 404 over MyBatis and MongoDB. A `null` among the
  rows of `PUT /batch` is a 400 too (`code: row.required`).
- Kotlin over JPA: the entities say `open` - class, properties, functions - where they relied on the all-open plugin, and a reference
  or member list is an open property with a protected setter instead of `final var ... private set`. Hibernate made no proxy of a class
  with a final getter and read each reference to its rows at once: under ddd and hexagonal of every entity that refers to
  another, and in a build without the all-open plugin of every entity. Those references are lazy now, as in Java: a page of 20 rows
  took up to 62 statements and takes 22, or 2 where the answer has no part of the row referred to.
  - A class with code of yours in it, or in a class it extends, stays as it was, with its base, and works as before. A note in each build names these
    classes, and `-Pstrict` does not count it. A reference to one is still read at once; to change that, read "Your own code in an entity class" in the rule guide,
    which lists what answers otherwise behind a proxy, and write `open class Card`, and `open` before the members you wrote in it.
  - Code of yours that reads such a reference after its transaction got the row by accident and meets a `LazyInitializationException` now. To find
    it, start the application once **before** you upgrade: each `HHH000305: Could not create proxy factory for:<class>` in the log names an
    entity whose references become lazy (in a build without the all-open plugin it is every entity, and nothing is logged). Then
    look where your own code reads a property of that type outside a `@Transactional` method:
    after-commit and `@Async` listeners, schedulers, a `NOT_SUPPORTED` method, and with `spring.jpa.open-in-view: false` your controllers.
    Read it inside the transaction, or by a query of your own with a `join fetch`. The generated code reads none there.
  - In your other code a reference to an opened entity is of the class Hibernate makes: look for
    `card::class` and `card.javaClass`, and ask `card is Card`, which holds. An entity with rows that others extend stays the row itself
    (`pay is CardPay`), and a reference to it is read at once as before.
  - A log line that prints a reference (`"$card"`), and an `equals`, `hashCode` or `toString` of yours that reads a property, reads the row: a statement
    more, and after the transaction a `LazyInitializationException`. The key (`card.cardId`) is there without. An entity your own controller
    answers as JSON takes the proxy with it: answer a DTO.
- A search's page refusals (#469): a page number below 0, and a page size below 1 or above the search's maximum, answer
  `code: page.number-min`, `page.size-min` or `page.size-max` instead of `bad-request`; the status (400), the title and the
  English `detail` are unchanged. A client that keyed on `bad-request` there needs the new codes.
- MyBatis: the DDL makes the key column of a `@OneToOne` unique, as JPA's does
  (`CREATE UNIQUE INDEX uk_customer_vip_profile_profile_id ...`); a second row with the same key answers 409. The next migration makes the
  index and fails where two rows share a key - look first: `SELECT vip_profile_profile_id FROM customer GROUP BY
  vip_profile_profile_id HAVING COUNT(vip_profile_profile_id) > 1`. A relation several rows may share is `@ManyToOne`.
- A sign-up with a login that exists, and an update that takes one, answer 409 with the `code` `already-exists` before anything is written (it was `unique`: change a client that asks for that; two at the same moment still get `unique`), in every
  store. The unique index, which is for two at the same moment, is new over MyBatis (`CREATE UNIQUE INDEX uk_customer_login ...`) and
  for a `@login` of an `@abstract` class. A new table has it; for a table that is there the next migration has it to review, commented
  out, since it fails while two rows share a login. Look first: `SELECT login FROM customer GROUP BY login HAVING COUNT(login) > 1`.
  Nobody signs in with a login two rows have: both get 401. Find out which of the rows is the person's - the older one, the one with
  the orders - give the other one another login or remove it, and take the comment marks off. A login you mark `@unique` yourself has
  its index as any other field, not to review. MongoDB: write `@unique` on the login
  once no two documents share one; the build says so, with the query that finds them (env guide, MongoDB).
- `@editable` and `@behavior` on a relation to another root hold for the identity it is held by, under `ddd` and `hexagonal`: with
  `@editable` a `PUT` changes `buyerId`, which it refused; with `@behavior` no request sets it, a create included.
- `@jsonignore` on a relation, and Jackson's own annotations (`@dto:...JsonIgnore`, `JsonProperty(access = ...)`), hold for its key and its
  nested row as `@writeonly` and `@readonly` do. A client that read such a relation or sent its key no longer does; if it should,
  take the word off the relation. In `layered` over JPA a `PUT` no longer moves a relation marked `@updatable(false)` (it answers 200, and the row stays), and the key of a
  `@writeonly` relation is searched only where the relation says `@search`.
- `@search(words:...)` over the entity's own `@encrypt` field stops the build, as the annotation guide says: such a word search found
  nothing. Leave the field out of the words, and search it by its own `@search(eq)`.
- A repository method by name over an `@encrypt` field (`existsByPhone`) is a DSL warning, and stops a build with `-Pstrict`. It never found a
  row: look at what asked it - a check for a duplicate let every one through. Use the search (`@search(eq)`, `findBySearch`).
- JPA: an entity that extends one with a table starts on Spring Boot 3.3 and later: its class says no `@Table`. Its rows were and are in the parent's
  table. A `@table(...)` you gave it was never used and is a DSL warning now: take it out, the rows stay where they are.
- Ossie export: the semantic model of a MyBatis domain says an enumeration without a code by its name, as it is stored, where it said a number.
- `@jpa:Enumerated(STRING)` compiles: the 3.0 code imports `EnumType`.
- JPA: the DDL of a list of an enumeration with a code (`marks: List<Status>`, `@db(code)`) keeps the code, `code VARCHAR(5)` or `INTEGER`, where it
  had a `TINYINT`: the application did not start with `validate`, and a save failed. In Kotlin, and for a list in a value object, there was no
  table at all. With migrations the next one makes the missing tables (take out one you made by hand) and has the change of the
  type as a comment to review: remove the comment marks. If the enumeration had no code before, its rows hold ordinals: change them first.
- A relation to an entity whose key is several columns has one foreign key over all of them in the project DDL; 3.0 wrote one on the first column,
  which no database takes, so the script did not run. The next migration adds the whole key; the old one is in no database, so nothing drops it.
- A project with its own copy of the runtime (`runtimePackages`): copy the classes again from the 3.1 sources. The generated code calls methods an
  older copy has not (`MappingContext.forValue`, `MaskedParts.keepEach`); the build lists the classes, and a method that is missing does not compile.
- A port that sends an object as `multipart/form-data` without `@contentType`: the parts are the fields a form of the object has. A `@jsonignore` field is no part any
  more, nor is a field without a getter, and an entity in a value object is its key and plain fields. The parts have the names they had. A number, a date
  and an enum are text, a list is one part for each element and an object inside is JSON with its `@writeonly` fields, as in a form; 3.0 wrote these as XML
  (`<Long>12</Long>`), and a date not at all. A file as the parameter itself (`file: FileSystemResource`) is sent as the file, where 3.0 sent its path.
- A port whose body is an entity (`body: Store @body`) or a search DTO with a relation: a row the body refers to is sent as its key and plain fields, in
  every content type, where 3.0 sent all its fields. An entity whose members point back at it, or with a row not read yet, could not be sent at all and
  is now. Look at what the other system reads of such rows: a DTO of the port's own sends more. With `httpPort: spring` the build keeps such a
  port on the port runtime and says so: its settings are those of the port guide, 2.3 (`{domain}.{Port}.url` works in both).
- GraphQL: a `@view(read)` field is in no input type any more. What was sent in it was never stored; a mutation that still names it is refused, so take it
  out of the query, and out of a row you read and send back.
- A reference in a value object (`home.clerk`) is answered with its key and plain fields where the DTO holds the value itself (ddd, hexagonal, MongoDB).
  Look at the screens that read other fields of it; the annotation guide (`@embeddable`) says which are plain, and where to put the reference for more.
- A reference in a value object to a row that is not there, in ddd and hexagonal: 404 with the code `reference.Store.home.clerk`. 3.0 looked none up: over JPA the
  answer was a 409 or a 500. An update sends the whole value, so one that points at a row deleted since is refused too, as for a reference of the entity.
- A key written through `@joinBy` (`cardNo` of `card: Card @ManyToOne @joinBy(cardNo)`) is checked as a reference is: a row that is not there answers 404 with the
  code `reference.Loan.card` (it was stored, or 409). A client that waits for the 409 has to know the 404. The key a row already has can be sent again.
- A list of references in a value object (`helpers: List<Clerk> @ManyToMany`) over JPA: the next migration creates its join table, which the project DDL did not
  have. Where Hibernate made that table, take the statement out of the migration.
- A list in a value object that an entity has twice (`home`, `work`), over JPA: each place has a table of its own, `store_home_helpers` and `store_work_helpers`, and the
  build says so. The project DDL had no table for it. If Hibernate made one for both, move its rows: for codes and plain values the column says whose a row is,
  `INSERT INTO store_home_roles (store_store_id, home_roles) SELECT map_seq, home_roles FROM place_roles WHERE home_roles IS NOT NULL;`. For references it does
  not (`store_helpers`): copy the rows into both tables and take out what does not belong, or enter the lists again.
- A list of codes in an `@abstract` class that two entities extend, or in a value object that two have: a table for each entity, `store_roles` and `desk_roles`. The one table
  they had (`frame_roles`) refused rows by its two foreign keys. The next migration has the statements that copy its rows, as a comment to review.
- That table is called otherwise as soon as a second entity extends the class, or the value has a second place: the migration of that build renames it, with its columns
  and keys, and the rows stay the first one's. Without migrations the build says once which table to rename; do it before the new code runs.
- Two lists that you put in one table (`@jpa:JoinTable` with the same name on `tags` and `sorted`): it builds as before, with a new DSL warning that says what to write.
  - With the same columns (`joinColumns`, `inverseJoinColumns`) a change of the one deletes the rows of the other or writes them again. Give one a condition,
    `@jpa:org.hibernate.annotations.SQLJoinTableRestriction("tag_id > 100")` (`SQLRestriction` for a list of values; the package has to be there), or a table of its own.
  - With a column each (`tags_tag_id`, `sorted_tag_id`, as JPA names them), or as lists of two entities, no row can be stored in either, for the generated DDL has both columns
    `NOT NULL`; it was so before. Give one a table of its own. In a table you made yourself, whose columns take `NULL`, they work as they did.
- Two lists whose tables get one name by themselves (`homeItems` in `Store` and `items` in `StoreHome`, both `store_home_items`): the build stops. No row could be
  stored in such a table. Name it on the list the message says, `@jpa:JoinTable(name="home_items")`. The next migration makes that table, and has two `DROP COLUMN`
  of the old one as comments to review: take the comment signs off, for its columns are `NOT NULL` and the other list takes no row before they are gone.
  For two lists of codes (`homeRoles` and `roles`) it is `@jpa:CollectionTable(name="home_roles")`. In a table Hibernate had made, each of the two wrote over the other's
  rows: check what the old table has, and enter the codes of the list you named again, for its table starts empty.
- Kotlin: the columns you gave a list's table with the package, `joinColumns=[jakarta.persistence.JoinColumn(name="store_id")]`, are in the project DDL, which had JPA's (`store_store_id`).
  The next migration adds them, and has the `DROP COLUMN` of the old two as comments to review: take the comment signs off, for they are `NOT NULL` and refuse every row before they are gone.
  Where you had corrected the table yourself, take those statements out.
- An entity others extend under `TABLE_PER_CLASS`: the next migration drops the foreign keys of its lists and of the relations to it. They pointed at its own table
  alone, and refused a list or a reference of an entity below it.
- An update keeps a `@writeonly`, `@nooutput`, `@jsonignore`, `@readonly` or `@noinput` part of a value object the DTO holds itself (ddd, hexagonal,
  MyBatis, MongoDB): 3.0 emptied it when a row was sent back as read. To empty one, set it in your service.
- `schema.yml` says the prefix of an embedded value, `home: Site @Embedded(prefix = "home")`.
- A list of values in an entity or a value object (`tags: List<String>`, over JPA) is copied by the mapper: 3.0 kept the field and stored nothing a request
  sent of it. `List<string>` compiles as well. A list of value objects (`spots: List<Pin> @dtype(List<PinDTO>)`) is written by a request too, as 2.x does; the next
  migration adds its table.
- An entity's field called as one of the search request's own names (`pageSize`, `sortCode` and the like) is not searched by it, with a warning; 3.0 wrote
  a search DTO that did not compile.
- MyBatis and MongoDB: a search condition `@expose` derived that the mode cannot apply is left out without a warning; the
  generated files are the same (#408).
- MongoDB: a model with an inverse one-to-one (`card: Card @OneToOne(mappedBy="holder")`) that stopped the build now builds;
  a search that sends the inverse side's id (`cardCardId`) is refused with 400 (#422).
- Contract tests (`testCode: contract`): a layered lifecycle move gets `@access` cases (#409); a member sent with a new row
  carries a created row of each entity it refers to, and a row made for another entity passes that entity's `@invariant`s
  (#422). Where your application refuses a row made that way, your support class's `new<Entity>Row()` decides how it is made.
- `@Mask` options (`DIGITS(head, tail)`, `PARTS`, `ALL`, `using`, `scope = MaskScope.LIST`, #355 and #392) are new and
  opt-in: a project that writes only `@Mask(MaskType.X)` generates the same files and answers the same JSON. A contract
  support class you keep as your own lacks `assertExportedMasked` for a `LIST` field until you add it from
  `build/elasticore/contract/`; until then the run leaves that entity's export tests out and says so.
- gRPC client (#508): every `<Service>Client` of the 3.0 code, Java and Kotlin, gains `deadlineMs`, read from
  `grpc.<service>.deadline-ms`, and a private `stub()` that each call goes through. The default, `0`, sets no deadline, so the
  client behaves as before; set the property, and a call the server does not answer in time throws `StatusRuntimeException`
  with `DEADLINE_EXCEEDED` (the port guide, "4. gRPC Port"). The 2.x-compatible client does not change.
- HTTP port without `@url` (#516): on the port runtime its interface, Java and Kotlin, gains
  `@ExternalService(protocol="http", id="shop.NoUrlPort" ,url="")`, with the model's `@auth` and `@timeout` values; 3.0 wrote no
  annotation, so the port had no bean. The runtime now registers one, which calls `{domain}.{Port}.url`; a call without an address
  fails with `shop.NoUrlPort.url is not set` (the port guide, 2.3). A bean of your own for such a port stays the one injected:
  the registered one is dropped beside it, or kept under the port's name when yours is `@Primary`. A bean declared
  `@ConditionalOnMissingBean` is skipped where the port runtime's registration is loaded first, as for any port with `@url`.
  A port generated as a Spring client (`httpPort: spring`) and the 2.x-compatible output do not change.

---

## Summary: there is nothing to fix

Raise the library version and nothing else. Leave `env.yml`, `build.gradle` and the model files
as they are.

```gradle
- implementation      'io.elasticore:elasticore-base:2.2.260703'
+ implementation      'io.elasticore:elasticore-base:3.0.261207'
```

**The generated source code does not change** - only a few places where a 2.x defect was fixed differ, and the list is in
`elasticore-history.md`. Since 3.1 two more differ: a search DTO no longer depends on the order of the entities (a `@searchable(entity=X)` DTO loses the fields of X it does not name; 2.2.261026 has this too),
and an embedded value with `@dtype` is no longer read-only in the OpenAPI document. A project that generates with a hand-written `elcore` task or with `@ElastiCore`, as in 2.x, still calls the 2.x generator,
so the new 3.0 features (DDD, hexagonal, Kotlin,
TypeScript) are on only when you declare them.

This holds when you come from 2.2 (2.2.260703 or later). From 2.0.x or 2.1.x, the first build with any later generator -
3.0 with `output = 'v2'`, a hand-written task, or the last 2.2 - rewrites the files listed in "Coming from 2.0 or 2.1" below
once: those are 2.2 changes, recorded in the 2.2 history, not in `elasticore-history.md`. 3.0 adds nothing to that list,
so the diff of that first build is the list and nothing else.

### If you move to the Gradle plugin (`id 'io.elasticore'`): `output = 'v2'`

From 3.0.261028-rc3, if you declare nothing, the plugin **generates 3.0 code** (the v3 bundle of layered Java).
To keep the 2.x code as it is, write one line:

```gradle
elasticore {
    output = 'v2'      // the same code the 2.x generator wrote. The build calls the 2.x generator (elcore)
}
```

If you build without it, the generator looks for sources that 2.x generated (first line `//ecd:..._V2.x`) or for the record of the last run that ran in 2.x-compatible mode
(`build/elasticore/server.mode`), and **stops without writing any source** - this is so that a version bump alone does not rewrite hundreds of sources and change the behavior of search, refusal responses and access checks, which
is what would happen otherwise. As the message says, one of `output = 'v2'` (keep) or `output = 'v3'` (move to 3.0 code) is
all you need to write. For a single run, `-Pv2` / `-Pv3` also work. If the domain's `env.yml` has
`publisher.rules: [jpa-springboot]` (the value that the init wizard before 3.0.261028-rc3 wrote for layered
Java projects), that project also keeps the 2.x code.

The behavior that changes when you move to 3.0 code is in "If you want to use 3.0 features" below and in `elasticore-history.md`, and the code you need to touch is in
"2.x code: what to fix when you move from it" inside it.

The first build that moves with `output = 'v3'` also merges the files that 2.x generated and you **edited by hand** into the 3.0 code: it rebuilds the 2.x original of those files
in memory (`[elcore3] upgrade : ...`) and keeps your edits relative to the one whose hash matches the first line `//ecd:`.
Files you did not edit are rewritten as 3.0 code, and files whose base cannot be verified are skipped and reported, as before. This first build does all
domains at once (with `-Pdomain` it writes nothing and stops) - commit the
`.elasticore/generated-base.zip` that this build creates together with the generated files (`elasticore-env-guide.md` 9-2). Generate-once files (extension services and
controllers) belong to the developer, so if a 3.0 change overlaps your edited lines, the generator leaves the file as it is, with no conflict marker, and warns you to move the change by hand.
Generated files that 3.0 no longer produces are deleted, but a file that the remaining sources still use is kept, and the generator reports which file uses it
(`... is no longer generated, but ... still uses it - kept`) - see "Services and repositories" in the table below.
A project that generated with `@ElastiCore` on the application class removes it when it moves (and elasticore-base in `annotationProcessor` too) - it runs the 2.x generator on every compile.
Over the 3.0 code that is refused and the compile fails, saying so (up to 3.0.261221 it wrote 2.x code again,
which the merge took as a developer edit). An `elcore` task written by hand is refused the same way: use the plugin's.
The v3 bundle of layered Java (`jpa-springboot-v3`) uses more rules than the 2.x bundle - `@access`/`@owner` access checks
(`jpa-service-access`), refusal responses with an error code (`spring-api-errors`), and write protection for fields the server decides
(`jpa-write-guard`). In search, `like` ignores case, and keywords such as `gt` and `gte` become the same as the symbols. `@fetchjoin` associations are fetched with the root in a page
search, as in 2.x (from 3.0.261029-rc4 - the v3 service before that did not fetch them).

### Evidence

We compared the generated sources of the sample projects over the whole 3.0 development period:

```
2.2.260703 → 3.0.260829   generated domain source changes: 0 files
```

A few files show as modified, but all of them carry the `_V2.2` stamp and come from adding
entities to the sample model before 3.0. Also, regenerating with the current code
shows no difference from the committed tree.

### Coming from 2.0 or 2.1

The 2.2 line changed the output below. 3.0 with `output = 'v2'` writes what the last 2.2 writes, so a project generated
by 2.0.x or 2.1.x sees these changes on its first 3.0 build, once. Only a file whose content changed is rewritten; every
other file stays byte for byte as it is.

| What | 2.0 / 2.1 output | 2.2 and 3.0 (`output = 'v2'`) | Since | What to do |
|---|---|---|---|---|
| Repository with no custom method | `import <dto>.*;` and `import <enums>.*;` | Not imported | 2.2.260415 | Code in the repository's preserved block that names a DTO or an enum: import it in the block |
| `XxxRepositoryHelper` | `import <dto>.*;` | Not imported | 2.2.260415 | The same |
| Entity whose `@extend` parent is in another domain | `extends com.x.common.entity.Parent` | `import com.x.common.entity.Parent;` and `extends Parent` | 2.2.260415 | Nothing |
| The nested relation field added to a DTO automatically (`CustomerDTO customer` next to `customerCustomerId`) | `@Schema(description = "...")` | Also `accessMode = Schema.AccessMode.READ_ONLY` | 2.2.260703 | Nothing: it changes the OpenAPI document only, not the JSON |
| DSL checks: an enum value longer than its field, `!` after an annotation (`@onetomany!`), a relation annotation on a base type, a type or `@fk` target that does not exist | Not checked | `DSL_WARN`, and `elcore` - so the plugin build - **fails** | 2.2.260415 | Fix the model line the message names |
| First line `//ecd:..._V1.0` | `_V1.0` (every generator built before 2026-03-01) | `_V<major.minor>`, written only into a file whose content changed | - | Nothing: a file that keeps `_V1.0` did not change |

---

## What still changes (all bug fixes)

### 1. Location and encoding of `schema.yml`

| | 2.x | 3.0 |
|---|---|---|
| Location | repository root (the module's file was not updated) | next to its own blueprint |
| Encoding | platform default (Korean Windows = MS949) | UTF-8 |

**What to do**: the old `schema.yml` at the repository root is no longer updated, so
delete it. If Korean labels were garbled, they are now correct.

### 2. Generated code goes into the module that holds the model

The problem where, in some setups, generated code leaked into the repository root is fixed.

**What to do**: if the repository root holds a bundle of generated files you cannot identify, that is
this problem. Delete it. It is generated again in the right place.

### 3. `DTOUtils.getMetaInfo(Class)` → `getMetaInfo(Class<T>)`

This was a problem where the IDE showed a raw type warning at the call site in the generated controller.

**What to do**: nothing. The signature descriptor
(`(Ljava/lang/Class;)Ljava/util/Map;`) is the same, so existing
binaries keep working without recompiling.

### 4. The DSL validation 3.0 adds does not react to 2.2 models

The `DSL_WARN` that **3.0 adds**
applies only to the syntax of the DDD bundles (`@root`, `commands:` ...), so a model that passes on 2.2 passes on 3.0, and a `-Pmode=valid` CI does not
suddenly fail. A 2.0/2.1 model meets the checks 2.2.260415 added for the first time, and any one of them fails `elcore` ("Coming from 2.0 or 2.1" above). Moving to the 3.0 code (`elcore3`), an enum value longer than its field stops the build there too from the release after 3.0.261119 (before, a warning).

### 5. `supportAI` is removed

A domain with `supportAI: true` gets its service without Spring AI tools, and the generation prints a warning.
**What to do**: take the line out of `env.yml`, and delete the `@Tool` methods that an `XxxService` written by 2.x still has
(`elasticore-env-guide.md` chapter 3).

---

## 3.0 features, if you want them (optional)

From here on, do it **only when you want to**. With a hand-written 2.x task or with `output = 'v2'`, the behavior stays 2.x.

### What you get

| Bundle | Content |
|---|---|
| `jpa-springboot` | The same code as 2.x (same as `output = 'v2'`) |
| `jpa-springboot-v3` | The 3.0 code of layered Java - the plugin default (from 3.0.261028-rc3) |
| `ddd-springboot` | Aggregate boundaries, invariants, domain events, value objects |
| `hexagonal-springboot` | The above + inbound ports, hexagonal package layout |
| `*-kt` | The Kotlin versions of the three above |
| `ts-model` | DTOs, enums and a typed REST client for the browser |

### How to turn it on

The domain's `env.yml`:

```yaml
elasticore:
  config:
    publisher:
      rules: [ddd-springboot]
```

**Note: the rule engine reads this setting.** The rule engine is a separate entry point from the `@ElastiCore` annotation
processor, and a normal build does not look at this setting. For how to
run it, see "Running the rule engine in your project"
in `elasticore-rule-guide.md`.

**`like` in search ignores case.** In v3 bundles (except layered Java that keeps the 2.x code - the plugin default,
hexagonal and DDD, `-Pv3`, every Kotlin build), `@search(like)` on a string field is a case-insensitive contains search, like `%__%`. To make it
case-sensitive as in 2.x, change it to `@search(%_%)`. The comparison uses `lower(column)`, so if a contains search was
backed by an index such as `pg_trgm`, recreate that index on `lower(column)`.

**`@fetchjoin` and `table.autoJoin` work as in 2.x in v3 bundles too (from 3.0.261029-rc4).** `withJoinFetches()` is generated in the
CoreService, and the page search (`findBySearch`) fetches those associations with the root (LEFT JOIN FETCH, not in the count
query). Code in an extension service that calls `withJoinFetches()` also compiles. In v3 it is generated only for entities that have such an association
(2.x generates it in every CoreService - see the table below), and it does not apply outside the page search (`findAll`, `listBySearch`).
The v3 service up to 3.0.261028-rc3 did not fetch them, so it read the associations row by row (N+1), and only warned at generation time.

### Moving a project 2.x generated to the 3.0 code, step by step

The 2.x code may be 2.x's own or what a 3.x release wrote with `output = 'v2'`. Up to 3.1.0-rc5 the second was not recognized: files you
had edited stayed the 2.x code, still under their `//ecd:` line. For those, delete the file, build, and put your edit back.

1. **Build as it is.** Keep `elasticore { output = 'v2' }` (or the 2.x task) and run `./gradlew build`: the starting point
   compiles and its tests pass. Commit it - the steps below are judged against it.
2. **Check before you move** (from 3.0.261113-rc13): `./gradlew elcoreMigrationCheck` runs the first 3.0 build with nothing
   written - no source, no delete, no `.elasticore/generated-base.zip` - and writes `build/elasticore/migration-check.md`:
   - generated files the build would remove or no longer write that code of yours uses, a repository's
     `helper.getXxx()` included - give those entities `@repository` (or `@service` / `@expose`) first;
   - files you edited that would conflict, be kept as yours, or stay the 2.x code (base not confirmed);
   - imports a merge would take out of a file you wrote more into;
   - under "Also": an `@RestControllerAdvice` of yours that a new `<Domain>ApiErrors` would answer before, the
     lines of yours that set an `@readonly` / `@noinput` field on a DTO, and those that call a `findBySearch` that
     turns from a `List` into a `Page` (all in the table below).
   If the model check refuses the model, or a file cannot be generated, the check stops where the build would: the
   report says why at its top ("The check did not finish"), and the task fails with the first reason.
   Change the DSL and run the check again until nothing in its first section is left.
3. **Move.** `elasticore { output = 'v3' }` and `./gradlew compileJava`. The statuses it prints are the ones the check
   printed. Resolve each `CONFLICT`, take over what a `KEPT` line names, then fix what the table below says.
4. **Test.** Run the tests and call the API: what changes in behaviour is in the table (validation before a save, a
   delete row by row, `like` ignoring case). Commit `.elasticore/generated-base.zip` with the sources - the next build merges against it.

### 2.x code: what to fix when you move from it

If a project that used code generated by 2.x (or `output = 'v2'`) moves to the v3 bundle, the differences below
show up at compile or test time. They are what actually came up when moving a project with 9 domains.

| What | 2.x code | v3 code | What to do |
|---|---|---|---|
| Entities that get a service and repository | `XxxRepository` if it has a key; if it has a `@template` or `@searchable` DTO, also `XxxCoreService`, `XxxService` and the controller (even without `@service` or `@expose`) | Only entities that declare `@expose` (up to the controller), `@service` (without a controller) or `@repository` (the repository and `helper.getXxx()` only, from 3.0.261113-rc13) | Write `@expose` on that entity's line (up to the controller as in 2.x - a controller you did not edit is replaced by the 3.0 one). An entity your code only reads and writes through `helper.getXxx()` takes `@repository` - no service, no API. If you write none of them, that entity's 2.x service and repository are deleted when nothing uses them any more |
| CoreService `findBySearch(searchDTO)` and `POST .../search` of an entity with neither `@expose` nor `@service` | A `List` and a JSON array - every row found (a `Page` only where it has `@pageable`, or its search DTO a `pageSize`). With `@expose` or `@service` 2.x answers a `Page` too | Once the entity has `@expose` or `@service` (the row above): a `Page`, and a page object with the rows in `content` | Where you need every row, call `listBySearch(searchDTO)`, which returns the `List`. A loop or `.stream()` on `findBySearch(...)` still compiles and sees the first page only. For clients that read the array, let the controller's `search` answer the service's `listBySearch(searchDTO)` (in `hexagonal` the controller's use case does not have it: inject the service). `elcoreMigrationCheck` lists the lines that call it and the controllers (3.1.0, once the entity has the mark) |
| `@table(note)` with `table.prefix: el_` in env.yml | The prefix before the `@table` name: `el_note` (and `@table(el_def)` is `el_el_def`) | The same from 3.0.261116-rc16. v3 up to 3.0.261115-rc15 used the `@table` name alone (`note`): `relation "note" does not exist` at run time | Nothing. If you rewrote `@table` with the prefix for those versions (`@table(el_note)`), write it back (`@table(note)`): `elcoreMigrationCheck` lists each `@table` that starts with the prefix and the table it maps to (`el_el_...`, right for a 2.x database); the build says nothing |
| `@column` (`@col`, `@db`) on an enumeration field | Not read: the column is the field's name, `role` | From 3.1.0 the column it names, `role_cd` | Rename the column before the 3.0 code runs, or take the word off ("@column on an enumeration field" above). `elcoreMigrationCheck` lists them under "Also" |
| `clob` / `blob`, or a `@Lob` you added by hand | `clob` was not mapped (use `text`) | From 3.0.261116-rc16, long text / binary in the row (text / bytea on PostgreSQL). Up to 3.0.261115-rc15 a `@Lob`: PostgreSQL keeps the value apart and the column holds its number (oid); `ddl-auto: validate` refuses a `text` column | Remove a `@Lob` you added to a `String` on PostgreSQL, and move the rows it wrote (`lo_get(oid)`) into the text column |
| Entity constructor that takes the key | `new Order(id)` | None (default constructor only) | For a reference to put into an association, use `repository.getReferenceById(id)`; build test data with the default constructor and setters |
| `@abstract` entity with a key | An abstract `@Entity` (only one without a key is a `@MappedSuperclass`); with a service, the mapper's `new X()` does not compile | `@MappedSuperclass`: no table, and a repository for it cannot start ("Not a managed type") | For a root read polymorphically, write `@abstract(entity)`, which keeps `@jpa:Inheritance` and has no create |
| A file you wrote more into (merged), whose code uses a class through a 2.x wildcard import (`import ...dto.*;`) | The wildcard | The generated code imports its classes one by one | Nothing to do from 3.0.261113-rc13: the merge keeps a 2.x wildcard you kept while the generated code still imports from that package. Before, it was dropped and your code did not compile (`cannot find symbol`); add the import by hand there. A class two kept wildcards both have is ambiguous: import it by name |
| Imports used by code inside a preserved block (`// !----` ~ `// ----!`) | Compiled thanks to `*` imports such as `jakarta.persistence.*` and `java.util.*` | Imports only what the generated code uses | Write the imports the block uses in the preserved block under `package` ("Preserved blocks for user code" in `elasticore-dev-guide.md`). From 3.0.261114-rc14, `elcoreMigrationCheck` lists the imports a block may need ("Imports the build would take out of your files") and `elcore3` warns about them |
| `@fetchjoin`, `table.autoJoin` | Fetched with the root in a page search by `withJoinFetches()` | The same - from 3.0.261029-rc4 (v3 up to 3.0.261028-rc3 did not fetch them, see above) | Nothing. A query you wrote with `JoinSpec.fetchJoin()` instead when moving to v3 up to rc3 keeps working |
| `withJoinFetches()` in CoreService | In every CoreService - an empty Specification that adds no condition when there is no association to fetch | Only in entities that have an association to fetch (`@fetchjoin`, `table.autoJoin`) | An extension service of an entity without such an association fails to compile if it calls it. The call did nothing in 2.x either, so remove `.and(withJoinFetches())` |
| `@writeonly`, `@nooutput` values | Copied entity -> DTO (dropped only from the JSON response) | Not copied | If server code needs the value, read it from the entity |
| `@readonly`, `@noinput` values your code sets on a DTO before `save` / `update` | Copied DTO -> entity, and stored | Not copied: the server sets them, and a value put on the DTO is dropped without an error | Set it on the entity in the extension service's `beforeSave(entity, request)` (below). `elcoreMigrationCheck` lists the lines of yours that call such a setter on a DTO |
| `@default` on a field of an entity's DTO | The DTO starts with it: `new OrderDTO().getQty()` is the default, and an update that leaves the field out sets the stored value back to it | The DTO starts empty: a create stores the default, an update keeps what is stored | Where your code reads the default from a new DTO, read it from the entity ("@default" in `elasticore-annotation-guide.md`) |
| A `date` searched with both ends (`@search(between)`, and every `date` under `@expose`) | Answers the rows of the day after `To` as well | Answers the days `From` to `To` | If a caller sends an earlier `To` to make up for it, take that out |
| The inverse side of a 1:1 relation (`customer: Customer @OneToOne` on both sides, or `@OneToOne(mappedBy=...)`) | Both sides have a column, and both are written | With `mappedBy` that side has no column: it is read through the other row | A pair stored through the inverse column alone is not found any more: copy it to the side that holds the key before the 3.0 code runs, and drop a `NOT NULL` on the old column. `elcoreMigrationCheck` lists the relations and the SQL |
| `pageSize` of a search | No upper bound | Above 1000 a 400 | For a screen or an export that reads more: `@expose(maxPageSize=N)`, or `config: maxPageSize` |
| A sort by any property | Sorts | A property the answer does not show is a 400 | Sort by one it shows |
| Search by a `@writeonly`, `@nooutput` or `@password` field under `@expose` | A property of the search DTO | No such property: a request that sends it finds more rows, without an error | Take it out of the client. A condition you need is a field of a search DTO of your own, with `@search` |
| CoreService `save(dto)` | If the key already exists, overwrites that row | Bean Validation first (`ConstraintViolationException`); if the key already exists, `DuplicateKeyException` | Change calls for existing rows to `update(dto)` |
| CoreService `update(dto)` | No validation | Bean Validation first (by default only the values sent) - a validation error comes before a missing-key error | |
| CoreService `delete(searchDTO)` | Deletes by condition in one statement (bulk DELETE) | Deletes the found rows one by one - entity listeners and cascade work | |
| CoreService `updateBySpecification` | One bulk UPDATE | Reads each row, changes it with the mapper and saves - version, audit fields and `beforeSave` apply; a search DTO that asks for nothing is refused (3.1.0) | |
| An `@RestControllerAdvice` / `@ControllerAdvice` of yours with no `@Order` (an error envelope, a catch-all) | It answers for every controller - 2.x writes no advice | Each domain that exposes an entity gets `<Domain>ApiErrors` beside its controllers (`control`, or `service` when there is none) at `@Order(Ordered.LOWEST_PRECEDENCE - 1)`: for the controllers in that package and below, yours too, it answers first - 404 / 409 / 400 as a problem body instead of your status and body | To keep your answers, give your advice `@Order(Ordered.LOWEST_PRECEDENCE - 2)`, or switch the file off with `suppress: [spring-api-errors]` (`elasticore-ddd-customize-guide.md`). A catch-all `@ExceptionHandler(Exception.class)` that answers first then also takes `BadRequestException` (a page or sort out of bounds), which is 400 only where no handler takes it: give it a handler that answers 400. `elcoreMigrationCheck` names each such advice |

A value your code put on an `@readonly` / `@noinput` field of a DTO before `save(dto)` goes on the entity, in the
extension service (`DeptService` here) - the code that sets it on the DTO stays as it is:

```java
@Override
protected void beforeSave(Dept entity, DeptDTO request) {
    if (request.getDeptCd() != null) entity.setDeptCd(request.getDeptCd()); // a request's own value never gets here
    super.beforeSave(entity, request);
}
```

The service tests that 2.x generated (`*ServiceTest`) pin with mocks the repository methods that the 2.x CoreService calls.
The v3 CoreService calls other methods (`deleteById` is `findById` then `delete`, `delete(searchDTO)` is `findAll` then
`delete`), so those tests do not fit - fix them to match the new calls, or delete them (`testCode: "true"` does not generate them for v3 Java code).

### How to roll back

Delete the `publisher.rules` line. For a layered Java project that uses the plugin and wants to go back to 2.x code, write
`elasticore { output = 'v2' }`. There is nothing else to roll back - but with merge on, which is the default, the generated files of 3.0 code have no first line `//ecd:`,
so the 2.x generator overwrites those files (controllers and extension services too) with 2.x code. Move the
edits you made in them back from git. A task of your own that runs the 2.x generator says the choice with `-Delasticore.rules.v2=true`.

---

## Moving up to Spring Boot 4 (3.0 only)

ElastiCORE 3.0 supports Spring Boot 4.0 (2.2 supports up to Spring Boot 3).
If you change the runtime dependency from `elasticore-springboot3` -> `elasticore-springboot4` and raise the Boot plugin to 4.x,
ElastiCORE reads the Boot version and generates enums and the outbox to fit Jackson 3.
For the detailed steps and what you fix yourself, see chapter 3-1 of `elasticore-env-guide.md`.

---

## Frequently asked questions

**Q. Do I have to change everything at once?**
No. `publisher.rules` is a per-domain setting. You can switch only one domain to DDD
and leave the rest as they are.

**Q. Does it work with multiple modules?**
Yes. The `elasticore.modules` system property is supported by both entry points,
and the `module://` cross-module namespace redirect is unchanged.

**Q. I have files where I edited generated code by hand.**
Your edits stay. `output = 'v2'` is the same as 2.x: it detects edits by content hash and does not touch them,
and a file with the `// Initially generated by ElastiCORE; no longer managed` mark is not rewritten after its first generation.
3.0 code (`output = 'v3'`) keeps edited files following the DSL: it merges DSL changes while keeping your edits, files with the mark
(controllers, extension services ...) are generated again until you touch them, and after you edit them they accept only the changes that do not overlap your edited lines
(if they overlap, the file is left as it is and a warning is given). Files edited under 2.x are taken over by the first build - only files whose original generated version can be
verified by the hash in the first line `//ecd:`, and the rest are skipped as before (see the section "`output = 'v2'`" above, `elasticore-env-guide.md` 9-2).

**Q. How do I roll back?**
A project that has kept 2.x code (`output = 'v2'`, hand-written 2.x task) only needs to put the version back. 3.0 leaves no state
behind - but the old files you deleted in 1 and 2 above are generated again in the wrong place if you go back to 2.x.
A project that moved to 3.0 code (`output = 'v3'`, the plugin default) must not just put the version back. With merge on, which is the default, the files 3.0 wrote
have no first line `//ecd:`, so the 2.x generator does not see them as edited and overwrites them with 2.x code - your edits in them
are lost. The same applies to files with the `// Initially generated by ElastiCORE` mark, such as controllers and extension services (2.x looks for
that mark only below the first line `//ecd:`). Files that only 3.0 created are not deleted and stay, and `.elasticore/generated-base.zip` is not read by 2.x.
Put the sources back to the commit before the move, then lower the version. (A project that generated with `elasticore { merge = false }` has
`//ecd:` in its files, so 2.x also skips the edited files.)

**Q. Do the plugin and the runtime library have to be the same version?**
Yes. Raise `id 'io.elasticore'` and `elasticore-springboot3` (or `-springboot4`) together: the plugin's version is the generator's,
and the code it generates calls runtime classes of that version - `SortCheck` from 3.0.261124, `RefusedWrite` from 3.0.261128. An
older runtime does not compile it.

**Q. Is there an SBOM of ElastiCORE's libraries?**
Yes, from 3.0.261127. Each published artifact - `elasticore-base`, the two runtime libraries and the Gradle plugin - has a CycloneDX
SBOM (its runtime dependencies with versions, purls, hashes, licenses and suppliers), signed like the jar: on Maven Central as
`<artifactId>-<version>-cyclonedx.json` (and `.asc`) next to each jar, and attached to each GitHub release. Give that file to a
customer or a security review; GitHub's own SPDX export has no hashes or suppliers. The generated code and the jars are unchanged.
