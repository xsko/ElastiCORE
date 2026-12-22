### Changes (Gradle plugin - the commands it lists)

#### `elcoreGraphQl` and `elcoreReloadTrigger` are steps of the build, no longer listed as commands
- Why: the build runs `elcoreGraphQl` by itself, after compiling and before `processResources`, wherever a domain
  turns GraphQL on; a developer never types it. It was in the `elasticore` group, so `gradle tasks` listed it beside
  `elcore3`, `elcoreDdl` and `elcoreValidate`, as one more command to learn.
  `elcoreReloadTrigger`, which follows `classes`, is the same (3.1 only).
- Now: they have no group, so `gradle tasks` (and `--group=elasticore`) leaves them out. Each is still registered under
  the same name, with its description, and wired as before: `gradle tasks --all` shows it, and a build that names it
  (`tasks.named('elcoreGraphQl')`) still finds it. CONTRIBUTING.md has a new section, "Adding a Gradle task": a new
  task only for a new time to run, an option of an existing task for a new output of what it already has, and no
  group for a step the build runs by itself.
- Checked: `ElastiCorePluginTest.theTasksAppear` - the `elasticore` group lists the commands and neither step;
  `ElastiCorePluginTest` passes, including the test that reads `elcoreGraphQl`'s main class.
- Files: `ElastiCorePlugin`, `ElastiCorePluginTest`, `CONTRIBUTING.md`
