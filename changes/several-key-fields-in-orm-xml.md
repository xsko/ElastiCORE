### Bug Fixes (`mapping: xml` - a key of several fields)

#### A row whose key has several fields is saved
- What happened: with `mapping: xml`, `Line: @expose` keyed by `room: int @id` and `seq: int @id` answered every create and update with a 500, `Cannot resolve Id type from Line`, Java and Kotlin, every architecture. Spring Data reads the class of such a key off the entity's `@IdClass`, and
  has no setting for it; the annotation had gone to `orm.xml` with the others.
- Now `@IdClass(LineIdentity.class)` stays on the entity, beside the `<id-class>` of the file. It is the one JPA annotation the domain keeps for it, and the generated architecture test (`archTest`) lets it name that one.
- When upgrading: the class gains the annotation. Rows made another way are found as before.
- Checked: `CompositeReferenceTest.theKeyClassStaysNamedWithOrmXml`; rows made, read, referred to, changed and deleted over HTTP with `mapping: xml`; the generated architecture test run.
- Files: `OrmMapping.java`, `ArchitectureTestSource.java`; env guide 6.1.2 (en and ko).
