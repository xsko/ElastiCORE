### Bug Fixes (contract tests - Kotlin on Spring Boot 4)

#### The contract tests of a Kotlin project on Spring Boot 4 compile where rows are made without their owner
- What happened: `testCode: "contract"`, an `@owner` entity and nobody the tests can sign in as (issue 295): `<Domain>ContractSupport.kt` hands a request's path to
  `rowsWithoutOwner(path: String)`, and Spring 7 says that a request may have none: `argument type mismatch: actual type is 'String?', but 'String' was expected`. Not on Spring Boot 3, and not in Java.
- Now it takes `String?`, and no path is no such row.
- When upgrading: that method of `<Domain>ContractSupport.kt` changes, in a project whose support class has it.
- Checked: `ContractTestsTest`; the contract tests of a model with every key and field type compiled on Spring Boot 3 and 4, Java and Kotlin.
- Files: `ContractTestSource.java`.
