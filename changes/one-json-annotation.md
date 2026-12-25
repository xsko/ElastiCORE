### Bug Fixes (3.0 code - an annotation of Jackson's beside a mark)

#### A mark and a native `JsonProperty` or `JsonIgnore` on one field give one annotation
- Why: `points: int @readonly @dto:com.fasterxml.jackson.annotation.JsonProperty("points_now")` put two `@JsonProperty` on the field, and the DTO did not compile: `JsonProperty is not a repeatable
  annotation interface`. The same with one that env.yml names, and of `@jsonignore` beside a native `JsonIgnore`.
- Now the class says once what all of them do: whether an answer shows the field and whether a request sets it. Here `@JsonProperty(value="points_now", access=JsonProperty.Access.READ_ONLY)`; hidden by one
  and closed to requests by the other it is `@JsonIgnore`. What else the native one has stays (`index`, `required`); a name by `@json` comes first.
- On a value object that a DTO holds as itself (ddd, hexagonal, MyBatis, MongoDB) such a `@dto:` line was not written at all; it is now, as on a DTO.
- A lifecycle's state and a field the root guards keep their `@json` name and say `READ_ONLY` beside it; they had the name alone.
- The generated contract tests (`BuyerContractTest`) send the field by a native name too.
- **When upgrading:** a native annotation that stood alone is written in this form as well (`@JsonIgnore` with its import), so those DTOs change once. The 2.x-compatible output is as it was.
- Checked: `OneJsonAnnotationTest`; `elasticore-behavior` `EveryMarkTest` with 35 fields, each on the row, in a value and in one that takes the parts over from an `@abstract` class: created, read, searched,
  exported, updated and sent back.
- Files: `FieldAccess`, `DtoBaseRules`, `ValueObjectBoundaryRules`, `JpaEntityBaseRules`, `ReferenceInValue`, `ServiceStateRules`, `DddBehaviorRules`, `ContractTestSource`; env guide "annotations" (en, ko).
