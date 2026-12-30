### Bug Fixes (Gradle plugin, guides, CI)

#### kapt, KSP and the sources jar come after generation
- Why: `kaptGenerateStubsKotlin` and `kspKotlin` read the sources before `compileKotlin`, which alone waited for generation: the
  first build compiled the code of the run before.
- `./gradlew elcore3ts elcore3` writes the server's code first, in whichever order the two are named.
- The 2.x annotation processor starts each compilation without the domains and the errors of the one before it. A compiler
  daemon kept them: after a wrong field name was corrected, the generation was still stopped until the daemon ended.
- The GraphQL schema of a build whose blueprint is in a module is written in the module that has the controllers.
- Checked: `ElastiCorePluginTest`, `ElastiCoreProcessorSimpleTest`, red before.
- Files: `ElastiCorePlugin`, `ElastiCoreProcessor`.

#### Guides
- Corrected against the code, English and Korean: `@unique`, `@objectref`, `@immutable`, `@notblank`, method names of a port,
  settings nothing reads, the JDK range (17 to 24), and others.

#### CI
- The nightly mutation run takes up to 4000 lines. One that was cut off left its lines to the next, which was longer still.
