<p align="right"><b>English</b> · <a href="getting-started.ko.md">한국어</a></p>

# Getting started

The [README](../README.md#into-your-project-in-five-steps) has the five steps; this page has what they leave out.

## What you need

**Java 17 or later** for your project, and with Spring Boot 4 **Gradle 8.14 or later** (what Boot 4's Gradle plugin
requires). ElastiCORE is on Maven Central, the Gradle plugin included. The README's `build.gradle` names Maven Central
for dependencies; name it for plugins too, in your project's `settings.gradle`:

```gradle
// settings.gradle
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
```

## Starting from Spring Initializr

Choose Spring Web, Spring Data JPA, Validation, Lombok and H2 (its default Boot 4.1.1 works too). Keep its
`build.gradle`, whose test lines its generated test needs, and add what it lacks: the `io.elasticore` plugin line, the
`elasticore` block, the two ElastiCORE dependencies and springdoc.

## On Spring Boot 3

Checked with 3.5.16. In the README's `build.gradle`:

| Spring Boot 4 | Spring Boot 3 |
|---|---|
| Boot plugin `4.0.10` | `3.5.16` |
| `io.elasticore.springboot4:elasticore-springboot4` | `io.elasticore.springboot3:elasticore-springboot3` |
| `spring-boot-starter-webmvc` | `spring-boot-starter-web` |
| springdoc `3.0.3` | `2.8.17` |

The generated code follows the Boot plugin's version by itself.

## With Maven

The steps are the README's; only the build file differs. The plugin is `elasticore-maven-plugin`, from 3.1.0-rc6 on, and
needs Maven 3.9 or later. In the `pom.xml` Spring Initializr gives you, or a new one (between `<project>` and `</project>`):

```xml
<parent>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-parent</artifactId>
  <version>4.0.10</version>              <!-- 3.x works too: the version is read and followed -->
  <relativePath/>
</parent>

<groupId>com.acme</groupId>
<artifactId>shop</artifactId>
<version>0.0.1-SNAPSHOT</version>

<properties>
  <java.version>17</java.version>
  <elasticore.version>3.1.0-rc6</elasticore.version>
</properties>

<dependencies>
  <dependency>
    <groupId>io.elasticore</groupId>
    <artifactId>elasticore-base</artifactId>
    <version>${elasticore.version}</version>
  </dependency>
  <dependency>
    <groupId>io.elasticore.springboot4</groupId>
    <artifactId>elasticore-springboot4</artifactId>
    <version>${elasticore.version}</version>
  </dependency>
  <dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-webmvc</artifactId>
  </dependency>
  <dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-jpa</artifactId>
  </dependency>
  <dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-validation</artifactId>
  </dependency>
  <dependency>
    <groupId>org.springdoc</groupId>
    <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
    <version>3.0.3</version>
  </dependency>
  <dependency>
    <groupId>org.projectlombok</groupId>
    <artifactId>lombok</artifactId>
    <optional>true</optional>
  </dependency>
  <dependency>
    <groupId>com.h2database</groupId>
    <artifactId>h2</artifactId>
    <scope>runtime</scope>
  </dependency>
</dependencies>

<build>
  <plugins>
    <plugin>
      <groupId>io.elasticore</groupId>
      <artifactId>elasticore-maven-plugin</artifactId>
      <version>${elasticore.version}</version>
      <configuration>
        <architecture>hexagonal</architecture>   <!-- layered | ddd | hexagonal -->
        <language>java</language>                <!-- java | kotlin -->
      </configuration>
      <executions>
        <execution>
          <goals>
            <goal>generate</goal>
          </goals>
        </execution>
      </executions>
    </plugin>
    <plugin>
      <groupId>org.apache.maven.plugins</groupId>
      <artifactId>maven-compiler-plugin</artifactId>
      <configuration>
        <annotationProcessorPaths>
          <path>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
          </path>
        </annotationProcessorPaths>
      </configuration>
    </plugin>
    <plugin>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-maven-plugin</artifactId>
    </plugin>
  </plugins>
</build>
```

`mvn compile` generates the code and compiles it, `mvn spring-boot:run` runs it, and `mvn elasticore:generate` only
generates. In CI, put `mvn elasticore:validate -Delasticore.strict` before the build; its report is
`target/elasticore/validate.md`. A project with several modules has the plugin in its root POM. Every setting of
`elasticore { }` as `<configuration>`, and every task as a goal, side by side:
[env guide, section 1-2](../elasticore-project/elasticore-base/src/main/resources/elasticore-guide/elasticore-env-guide.md).

## Your part, at length

- **An application class**: `@SpringBootApplication` in `com.acme.shop` or a package above it, so that Spring finds the
  generated classes. Spring Initializr writes one in the package of its group and artifact (`com.acme` and `shop` give
  `com.acme.shop`).
- **Your business logic**, in `ProductService.java`. Like the controller it is generated once: it follows the model
  until you edit it, and from then on generating again leaves it alone (`SKIP(user-owned)` in the log).
- **Signing in.** Changing a product needs the `ADMIN` role (`@access(read=public)`: anyone reads, everything else is
  for the administrator). Your sign-in calls `SessionCurrentUser.signIn(request, userId, "ADMIN")` (package
  `io.elasticore.springboot3.security`, on Boot 4 too); with Spring Security, register a `CurrentUser` bean instead.
  Or let the model do it: `@signin` on the line of an entity with a `@login` and a `@password` field generates
  sign-in, sign-out and "who am I" — the pet store sample does it that way. What `@signin` asks of the entity (it is
  exposed, one per application, its password and login changed only by their owner or an administrator) is in the
  [annotation guide](../elasticore-project/elasticore-base/src/main/resources/elasticore-guide/elasticore-annotation-guide.md).

## Running it

`./gradlew bootRun`. `POST /api/shop/product/search` and `GET /api/shop/product/{id}` answer anyone; creating a product
without signing in answers 401 "Sign in to create Product", and a price of 0 answers 400 "price must be positive".
From here on a change starts in the model: `./gradlew build` and `bootRun` run `elcore3` before compiling, so the code
never lags behind the model.

In CI, put `./gradlew elcoreValidate -Pstrict` before `build`: it fails when the DSL does not pass or a generated file
you commit is not what the DSL generates now, and writes nothing but `build/elasticore/validate.md`. Commit
`.elasticore/generated-base.zip` with the generated files; a project that generates them in each build is checked for its DSL and
for what it commits, such as the DDL ("Check in CI" in the rule guide).

## Building ElastiCORE from source

Run `./gradlew publishToMavenLocal` in a clone of this repository — on a JDK 17 to 22; the build downloads the JDK 8
and 17 toolchains it compiles with if the machine lacks them — and put `mavenLocal()` first in both repository lists
of your project.
