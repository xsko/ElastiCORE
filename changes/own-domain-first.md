### Bug Fixes (every mode: JPA, MyBatis, MongoDB, Java, Kotlin, TypeScript, layered, ddd, hexagonal)

#### With two domains that each declare a type of one name, each domain's code is written from its own
- Why: every domain is loaded before the first is written, and a type was looked up by its name in the domain that was loaded last, then in the
  others. With a `Customer` in `pet` and another in `xyz`, the code of `pet` was written in part from the model of `xyz`. Which of the two depended on
  the names of the folders. The build said `duplicate type 'Customer' is defined in multiple domains`, and went on.
- Now the domain being written is asked first, then the others: for the types of fields, for `@extend`, `@template`, `@searchable(entity=...)`,
  embedded values and enumerations. So is the domain of a model for what the model itself says, whichever domain is being written: an entity
  another domain relates to has the parent and the relations of its own domain, in the joins of a MyBatis mapper and in the rows a contract test
  makes. A contract test that needs both calls the other domain's by its domain, too: `newClient()` and `newXyzClient()`.
- What reads the whole project takes each domain's own too: the DDL (an enumeration kept as a number beside one of the same name with `@db` got a
  text column), `elasticore { naming }` (a relation's column ends in the key of its own domain's entity), the statements for keys that are
  enumerations, the refusal of a relation between a MongoDB or MyBatis domain and another one, and of a type that extends itself.
- Where only an entity can stand - what an entity extends, the type of an entity's field, `@searchable(entity=...)` - a name the domain has for a DTO
  alone is the entity of the domain that has one. A `@template` may be a DTO, so there it is the domain's own.
- A type the domain does not have is found in another one, as before: a relation to another domain's entity, a DTO field of its type, a shared
  `@abstract` base, value object or enumeration.
- The DSL warning says it: `duplicate type 'Customer' is defined in multiple domains: pet, xyz - each of these domains uses its own, and any other
  domain the one of pet, or the one it names (xyz:Customer); one application of both does not start (two JPA entities called Customer); a type name is unique across domains: rename
  one, and let the other domains use it from where it is declared`. The part on the start is there where it is so: two entities over JPA, as in
  3.1.0-rc5, and two with @expose or @service over any store.
- A domain that has neither takes everything of such a type from the one domain the warning names. It took a part from each: the import of one
  `Grade`, and `@Convert` for the codes of the other, which did not compile.
- That one is the first domain by name. It depended on which domain was loaded last, and on the order of a hash map, so a new domain could turn it.
- To use the other one, write its domain before the type: `grade: xyz:Grade`, `client: xyz:Client`, `@extend(xyz:Kept)`. The domain was accepted
  there and dropped, since a type name is unique across domains; it is still dropped where one domain declares the name. Where more than one does,
  it says which is meant for the whole domain that writes it, and the DTOs of the type follow. The build warns where it cannot be read: the
  domain has no such type or does not exist, the domain that writes it has a type of its own of that name, or two are written in one domain -
  then neither is read. A `@template` that writes the domain (`@template(crm:Order[note])`) copies that domain's model, also where the
  domain has a type of the name, and the list it carries is checked against the model copied. A copied field whose own type both domains declare
  has this domain's type in the DTO; the build warns of it.
  No DSL word is new.
- The example of a field in the API description is made of the type the name has in its domain, not of another domain's enumeration.
- Two domains that also share the package write the same files, `Customer.java` and what is generated with it, and one domain's text of each is left -
  as in 3.0.261221 and 3.1.0-rc5. The warning said nothing of it; now it says that in place of the above, once for each type, with both places and every
  such file: `.../xyz/model/model.yml:2: [xyz] entity Customer here and [pet] entity Customer in .../pet/model/model.yml:2 are written as one file,
  io.acme.shop.domain.model.Customer, and only one of them is left; the same goes for CustomerService, CustomerDTO, ...; rename one -
  elcoreValidate does not pass with both`, which is so in those two versions, too. A TypeScript client has one
  folder for every domain, so its run says it whatever the packages are. Over JPA, domains with entities in one package both write its
  `Q.java`, so there elcoreValidate does not pass after the renaming either.
- **When upgrading:** a project without that warning generates what it did. One with it gets the code of its own model in each domain: read the
  difference of the first build before you commit it. A domain that has no type of the name may take another domain's than it did in 3.1.0-rc5, and
  what its columns hold was written with that one. The build says it for each such type, until the domain is written before it: `[mmm] Visit.grade:
  Grade is the one of pet since 3.1.0-rc6, and 3.1.0-rc5 took the one of xyz here: what is stored there was written with that one. The
  column was 9 long: the migration makes it 9 with xyz:Grade, 5 with pet:Grade. To keep it, write xyz:Grade; ...`. A migration only ever makes a
  column longer by itself; a shorter one waits for review, as a comment.
- **When upgrading, without a warning:** the column of an enumeration may change its length where the type stays the same. 3.1.0-rc5 took the length from
  the last domain loaded that declares the name, also where the values were of another one's. The column now has the length its own type declares:
  the migration makes a shorter column longer, and a longer one waits for review.
- The 2.x generator loads and writes one domain after the other, and is not changed; nor is the 2.x-compatible code (`output = 'v2'`).
- Checked: `OwnDomainFirstTest` holds the code of a domain beside one with the same names against the code it has alone, file by file, in the 18 modes
  and with the other before it and after it by name; whole runs on disk compare the DDL, `schema.yml`, the semantic model and the naming
  dictionary the same way; applications of one of the two domains over JPA, layered, ddd and hexagonal, called over HTTP. `OneFileTest` holds the files the warning names against
  those the run wrote twice, by its own log: in six modes, a TypeScript client, two modules, three domains, and a run of one domain (`-Pdomain`).
- Checked for the domain before a type, Java alone: the code of a domain that writes `xyz:` against the code it has where only `xyz` declares the name, file
  by file, for a parent, an enumeration, a value object and a relation, over JPA, MyBatis and MongoDB, layered, ddd and hexagonal; which type 3.1.0-rc5
  took, by generating with it; and the migration PostgreSQL gets on the way from it. Not run: that migration on a database.
- Files: `WrittenDomains` (new), `TypeInfo`, `BaseECoreModelContext`, `BlueprintLoader`, `AbstractDataModel`, `Entity`, `SpecFactory`, `RulesGenRunner`, `PhysicalNames`, `NamedColumns`,
  `EnumKeys`, `EncryptedMethods`, `ContextMap`, `ContractTestSource`, `MapperBaseRules`, `PortRequests`, `JpaSchemaReader`, `DdlRun`, `SqlQueryInfo`, `ModelExtractor`,
  `ECoreModel`, `OneFile`; the annotation guide, the DSL guide.
