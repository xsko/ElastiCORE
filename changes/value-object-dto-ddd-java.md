### Bug Fixes (value objects - `@embeddable @dto` in ddd and hexagonal Java)

#### A value object with `@dto` compiles in ddd and hexagonal Java
- Why: a value object has no setters there, and the domain mapper wrote its DTO back with them
  (`setVal(from.getCity(), to::setCity, isSkipNull)`): `error: invalid method reference`, over JPA, MyBatis and MongoDB. Kotlin and layered Java
  were right.
- Now `toEntity(AddressDTO)` makes the value with its constructor, inherited values included:

  ```java
  // A value object has no setters: it is made whole.
  Address none = new Address();
  Address to = new Address(
      c==null || c.fd("city").checkEnable() ? from.getCity() : none.getCity(),
      ...);
  ```

  What the DTO does not say is what an empty value has, so a `@default` of the value holds for a field the request leaves out. The
  methods that wrote into a value (`mapping(AddressDTO from, Address to, ...)`) are not written; they never compiled.
- A value object with `@dto` that refers to an entity (`clerk: Clerk @ManyToOne`) stops the build there, and says to put the reference on the
  entity that holds the value, or to leave `@dto` off: the DTOs carry the value itself. It did not compile before.
- **When upgrading:** nothing to do. No project had such a mapper compiled; without `@dto`, in Kotlin and in layered Java nothing changes.
- Checked: `ValueObjectFieldsTest.aValueIsMadeWhole` and `aReferenceInAValueWithADto`; `elasticore-behavior`, whose new value objects have `@dto`:
  hexagonal Java over JPA, MyBatis and MongoDB compiles, and `ValueObjectTest` runs over HTTP.
- Files: `DddValueObjectRules.java`, `MapperBaseRules.java`, `MapperAssembleRules.java`.
