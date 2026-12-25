### Bug Fixes (Kotlin, layered MyBatis - `states:`)

#### A lifecycle compiles in a layered Kotlin domain over MyBatis
- What happened: each command of the CoreService read its row back with `helper.job.findById(entity.jobId)`: `inferred type is Long? but Long was
  expected`. Every layered entity with `states:`, `mode: mybatis`, Kotlin. Java, JPA, MongoDB, `ddd` and `hexagonal` compiled.
- Now it reads the row back by the key the command was given: `helper.job.findById(jobId)`.
- When upgrading: nothing. A project with such a model did not compile.
- Checked: `LayeredLifecycleTest` takes the combination in, which it left out; `elasticore-behavior` `KindsTest` runs a lifecycle in it.
- Files: `ServiceStateRules.java`.
