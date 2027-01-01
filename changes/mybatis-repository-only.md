### New (MyBatis - `@repository`)

#### `@repository` writes a mapper over MyBatis, for a table only your own code reads and writes
- Where: `mode: mybatis`, Java and Kotlin, layered, ddd and hexagonal (issue 359).
- Was: a warning and no mapper. The way around, `@service` with `@access(*=none)`, wrote a service nobody called, search and
  key DTOs and their TypeScript types.
- Now: the mapper, its XML, the table and the domain helper's getter, as over JPA and MongoDB. No service, no search DTO, no
  controller, no TypeScript:

```yaml
Credential:
  meta: entity @repository
  fields:
    userId: string(20) @id
    secret: string(255)!
```
```java
helper.getCredential().insert(credential);
helper.getCredential().findById("kim");
```

- A mapper writes the row as it is. What the generated service sets over MyBatis - a `@genid` key, `@CreatedDate` and the like, the
  search index of an `@encrypt` field - is for the code that writes the row; the comment of the mapper names the fields.
- Under ddd and hexagonal a member of an aggregate still has none: its root writes it, and the build says so.
- For existing projects: a project without the word generates what it did. One that has it, and had the warning, gets the mapper: a
  mapper of your own by the same name is the one to remove. A child with `@repository` whose key is its parent's is now named by
  the same warning as with `@service`. A relation that is the whole key stops the build, as in the other stores.
- Checked: `MyBatisRepositoryOnlyTest`; `Credential` in the four MyBatis samples (layered and hexagonal, Java and Kotlin), on H2
  here and on Oracle, PostgreSQL and SQL Server in CI.
- Files: `RulesGenRunner`, `RepositoryHelperBaseRules`, `MyBatisMapperRules`, `MyBatisSql`, the templates `mybatis_repository_member`
