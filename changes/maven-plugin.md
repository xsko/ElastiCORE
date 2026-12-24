### New Features (build - a project built with Maven)

#### `elasticore-maven-plugin`: the Gradle plugin's tasks as goals, its settings as `<configuration>`
- Why (issue 385): ElastiCORE shipped a Gradle plugin only. A team that builds with Maven had to run the generator's main class
  by hand, without the settings, the checks and the wiring the plugin adds, or change its build tool first.
- Now `io.elasticore:elasticore-maven-plugin`, published with the other artifacts at the same version, for Maven 3.9 or later on
  Java 17 or later:

  ```xml
  <plugin>
    <groupId>io.elasticore</groupId>
    <artifactId>elasticore-maven-plugin</artifactId>
    <version>3.1.0-rc6</version>
    <configuration>
      <architecture>hexagonal</architecture>
      <ddl><databases>postgresql</databases><migration>flyway</migration></ddl>
    </configuration>
    <executions><execution><goals><goal>generate</goal></goals></execution></executions>
  </plugin>
  ```

  | Goal | Gradle | Runs |
  |---|---|---|
  | `generate` | `elcore`, `elcore3` | in `generate-sources` |
  | `graphql` | `elcoreGraphQl` | in `process-classes`, where a domain has `graphql:` |
  | `ts`, `ddl`, `validate`, `migration-check` | `elcore3ts`, `elcoreDdl`, `elcoreValidate`, `elcoreMigrationCheck` | typed, or bound by the POM |

- Every setting of `elasticore { }` has its element of the same name, and `-Pdomain=shop` is `-Delasticore.domain=shop`. The Spring
  Boot version is the one the POM manages. In a project of several modules the plugin is in the root POM, and one run generates
  for all of them. The reports are in `target/elasticore/`. Not in Maven: the continuous build (`gradle -t`) and its reload trigger.
- What a setting means to the generator is written once, in `elasticore-base` (`io.elasticore.base.plugin.BuildSettings`), and both
  plugins use it. The Gradle plugin passes the generator what it passed before; its tests are unchanged.
- The questions a new project is asked end with what to write in `pom.xml` where the project has one and no Gradle build.
- What to do: nothing. A Gradle project is not affected, and the generated code is the same.
- Checked: `MavenBuildTest` builds `elasticore-template-mybatis` and `elasticore-template-ddd` with `mvn test` from their blueprints. Every
  file below `src/` is byte for byte the one the Gradle build writes, but for line ends and the copied guides, and the samples'
  tests pass. The same test runs the other goals, a
  project of three modules and one without a domain. By hand: Spring Boot 4, a rules module, `output` v2 and the Kotlin MyBatis sample.
- Files: `elasticore-maven-plugin` (new), `BuildSettings`, `BuildDir`, `ElastiCorePlugin`, `RulesGenRunner`, `RuntimePackages`,
  `MigrationSquash`, `InitializationHelper`; the env guide's section 1-2, `docs/getting-started.md`; tests `MavenBuildTest`,
  `DescriptorTest`, `GeneratorMojoTest`, `BuildSettingsTest`, `ValidateTest`, `InitializationTest`.
