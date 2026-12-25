### Bug Fixes (`@snapshot` - a part of a value object)

#### `@snapshot(fair.home.fee)` takes a part of a value object
- What happened: `fee: decimal(12.5) @snapshot(fair.home.fee)`, where `home` is a value object of `Fair`, was written `this.fee = source.getHome.fee();` in Java and `source.home.fee` in Kotlin, and compiled in neither.
  ddd and hexagonal, JPA, MyBatis and MongoDB. The whole value (`@snapshot(fair.home)`) worked.
- Now it is `source.getHome() == null ? null : source.getHome().getFee()` and `source.home?.fee`, also for a value inside a value and for an inherited part. Where the row has no such value the field stays null.
- A path that is no field of the row, or goes through what is no value object, did not compile either. It is a DSL warning now, and the field is left as it is:
  `[shop] Visit.fee: @snapshot(fair.home.fees): fees is no field of Site; it is left as it is.`
- When upgrading: nothing. `@snapshot` of a field of the row itself is written as it was.
- Checked: `FieldKindsTest.aSnapshotOfAValuesPart`, `aSnapshotOfNothing`; `elasticore-behavior` `KindsTest.aSnapshotOfAValuesPart`.
- Files: `DddDeriveRules.java`, `ContractTestSource.java`; annotation guide, "@snapshot / @compute" (en and ko).
