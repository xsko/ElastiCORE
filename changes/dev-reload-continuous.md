### New Features (Gradle plugin - a saved DSL reaches the running application, issue 327)

#### `./gradlew -t classes` regenerates on every save of a blueprint file, and DevTools restarts once the build is written
- Why: the edit, `elcore3`, build, restart loop was the slowest part of working on a model. A continuous Gradle build
  already compiled a saved Java file, but `elcore3` declared no inputs: a saved DSL file was noticed only because the
  blueprint sits under the resources `processResources` copies. After a save that did not compile, `processResources`
  never ran, nothing watched the blueprint any more, and the fix of the mistake was never built - the application kept
  the broken state until the build was started again. And Spring Boot DevTools restarted while the compiler was still
  writing classes, so a larger change first started the application on half a build
  (`required a bean of type '...RepositoryPort' that could not be found`), then again.
- After:
  - `elcore3`, `elcore` and `elcore3ts` declare the DSL files of each blueprint (`*.yml`, `*.yaml`) as their inputs.
    The files generation writes into the blueprint (`schema.yml`, `semantic_model.yml`, a remote diagram's
    `_resource/` copy) are left out, so a run does not set off the next. The tasks still declare no outputs, so they
    run on every build as before.
  - `classes` is followed by `elcoreReloadTrigger`, one task in the project that runs generation. It writes
    `build/elasticore/reload/.reloadtrigger` in every module when the classes or resources of any module changed, and
    is up to date otherwise, so an application module restarts on a change generation made in another module. It is
    ordered after the modules' compilation and does not depend on it: building one module's classes compiles no other
    module. A module that applies the plugin itself keeps its own task, and a module on the generator's classpath is
    not followed by it. An application with `spring.devtools.restart.additional-paths: build/elasticore/reload` and
    `spring.devtools.restart.trigger-file: .reloadtrigger` restarts once, on the whole build.
  - The rule guide (en, ko) has "Save the DSL, see it in the running application (`gradle -t`)": the settings (in a dev
    profile started from Gradle), the two terminals, what a DSL mistake does, and the measured times.
- Compatibility: no generated file changes. A build runs one more task, `elcoreReloadTrigger`, which writes only under
  `build/elasticore/reload` and is read by nothing unless the application names it. Nothing is written to the
  application's sources or its jar.
- Checked: on the pet store (Boot 4, hexagonal, 16 entities), with `./gradlew -t classes` and the application running
  with DevTools in a second Gradle run:
  - a DTO field added in the DSL was served about 11.5 s after the save, an entity column 12.1 s after, in the same
    JVM (same PID); the context restart took 3 to 4 s against an 18 to 23 s cold start;
  - with the trigger file, the entity change restarted once and cleanly; without it, the first restart failed on half
    a build;
  - a DSL mistake printed the DSL warning, failed the compile and left the application serving the last good version;
    the fix was served 7.9 s after its save (before this change it was never picked up).
  - `ElastiCorePluginTest`: `theBlueprintIsWatched`, `theReloadTriggerFollowsTheBuild`,
    `theReloadTriggerFollowsEveryModule` (a change in one module touches the application module's trigger; a module
    applying the plugin too is not refused).
- Files: `ElastiCorePlugin.java`, `ElastiCorePluginTest.java`, `elasticore-rule-guide.md` (en, ko)
