### Bug Fixes (value objects - the rules of an inherited part)

#### A value object says the rules of the parts it takes over from an `@abstract` class
- Why: a required part (`memo: string(30)!`) of the class above was not required in a request, and a length or a `@max` of one was not checked, where the DTO holds the value itself
  (ddd, hexagonal, MyBatis, MongoDB). An `@abstract` class says none of these rules, since the entities that extend it have a DTO that does; a value has only itself.
- Now each part has the annotations it would have as the value's own, on the property the value overrides (Java: the getter; Kotlin: `override var`). A value object inside a value object is
  checked with it (`@Valid`). The `@abstract` class says nothing new, so nothing changes for the entities that extend it; in Kotlin its properties are `open`.
- **When upgrading:** a request that leaves out a required part of such a class, or sends one that is too long or too large, is answered 400.
- Checked: `ValueObjectRulesTest` compares the annotations of an inherited part with those of the same part declared in the value itself, for each word a field can have. Over HTTP on H2 the same requests
  got the same answers and left the same rows, own and inherited, one class above, two, and behind another value object; an entity of the same class as before.
- Files: `ValueObjectBoundaryRules`, `SourceCode`, `EntitySpec`, `SpecFactory`
