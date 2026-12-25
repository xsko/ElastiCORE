### Bug Fixes (JPA - a key of several fields from an `@abstract` parent)

#### An exposed entity that takes such a key from an `@abstract` parent starts
- What happened: since such a child has an API ("An exposed child without a key of its own", in no release yet), the application did not start with `Shelf: @extend(Placed) @expose`, where `Placed` is `@abstract` with `room: int @id` and `code: string(5) @id`:
  `This class [class Shelf] does not define an IdClass`. The repository is keyed by `PlacedIdentity`, and no class said so. No release had this: in 3.1.0-rc5 the child had no API, and the application started.
- Now the entity says `@IdClass(PlacedIdentity.class)`, in Java and Kotlin, annotations and `mapping: xml`, every architecture. A child of an entity with rows of its own is as it was: its parent says it.
- When upgrading from a release: the class gains the annotation, and the child the API the entry named above describes. The table stays.
- Checked: `InheritedKeyServiceTest.aChildOfAnAbstractParentsKeyOfSeveralFieldsNamesItsClass`; `elasticore-behavior` `InheritanceTest.aKeyOfSeveralFieldsFromAParent`, which starts the application and makes, reads, changes and deletes such a row over HTTP, Java and Kotlin,
  layered and hexagonal; ddd the same way outside of the build, on Hibernate 6.4, 6.6 and 7.2.
- With `mapping: xml` the application starts too, and no row whose key has several fields can be saved through its API there, inherited or its own: Spring Data looks for `@IdClass` on the class, and `orm.xml` has it instead (`Cannot resolve Id type`). That is so in every release.
- Files: `JpaEntityAnnotationRules.java`.
