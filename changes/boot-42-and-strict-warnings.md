### Bug Fixes (Spring Boot 4.2, and warnings with nothing to correct)

#### An application starts on Spring Boot 4.2
- Why: 3.1.0-rc6 did not start there: `NoSuchMethodError: FormHttpMessageConverter.getPartConverters()` (issue 614). Spring Framework 7.1
  moved that method to `MultipartHttpMessageConverter`, and the runtime called it wherever Spring MVC is on the class path, whether or
  not the model has a `@Mask`. Now the runtime asks for the method by its name, on whichever converter has it, so the parts of a
  multipart answer are masked on 7.0 and on 7.1.
- Why no test showed it: the library was tested on the Spring Boot it is compiled against alone, 4.0.10. `newestBootTest`, a part of
  `check`, runs the same test classes on 4.2.1, and `elasticore-behavior:jpa-java-layered-boot4` runs every behaviour test there.
- Checked: `ConverterModulesOnBoot4Test` fails on 4.2.1 without the change and passes with it, on 4.0.10 as well.
- Files: `ConverterModules`, `elasticore-springboot4/build.gradle`, the env guide.

#### On Spring Boot 4.2 a row that names a hidden one is found, and saved again
- Why: with a row filter (`@jpa:SQLRestriction`) on `Card`, Hibernate 7.4 reads the path `loan.card.cardId` from the row of the card, where
  up to 7.3 it read the column of the loan. For a hidden card it finds nothing: a search by the key the answer has shown (`@ref(card.cardId)`)
  had no row, and a loan that names the hidden card by a key field of its own was refused with a 404 when saved again.
- Now the generated condition reads the column of the loan, `r.get("card$cardId")`, or the field `@joinBy` names, also in a value object, and
  the runtime asks with `fk(...)`. The rows found on the other versions of Hibernate are the same. The generated mapper changes in the searches by
  such a key alone: a reference to an entity without a row filter is searched as before.
- Your own JPQL: `fk(l.card) = :id` in place of `l.card.cardId = :id`, to find a hidden card on 4.2 as well.
- Checked: `HiddenKeysTest`, `HiddenRowsTest` of the runtime on Hibernate 6.6, 7.2 and 7.4; `HiddenReferenceTest`, layered, ddd and hexagonal, Java
  and Kotlin; `HiddenRowsTest` of `elasticore-behavior`, over HTTP.
- Files: `HiddenRows`, `HiddenReference`, `MapperSpecRules`, the env guide.

#### A key DTO no longer warns of a row that is left out of it
- Why: since 3.1.0-rc6 a DTO with `@template(Post)` made the build say `Post.author is left out: ...`, for the key DTO written beside it,
  and `elcoreValidate -Pstrict` failed on it (issue 615). A key DTO holds the key alone. A DTO that would carry the row still says so. The
  generated files are the same.
- Checked: layered, ddd and hexagonal, Java and Kotlin, over JPA, MyBatis and MongoDB (`GuardedRowsInADtoTest`).
- Files: `ServiceAccessRules`.

#### `-Pstrict` does not count what the Ossie export leaves out because the model says so
- Why: since 3.1.0-rc6 every line of the export was a DSL warning, also `Member: the unique key [email] is not exported` for
  `email: string(100) @unique @sensitive`, where the model has nothing to correct (issue 616).
- Now a unique key, or a relationship, that is left out for a mark of the model on the column (`@sensitive`, `@password`, `@writeonly`,
  `@nooutput`, `@encrypt`) is a note: printed by the build, under "Notes of the run" in `validate.md`, of kind `note` in `validate.json`. A
  dataset that loses its primary key, a relationship to such a key and the other `[ossie]` lines stay warnings.
- Checked: `ValidateTest`, `OssieLeftOutColumnsTest`.
- Files: `OssieSemanticModelExporter`, `RulesGenRunner`, the annotation and rule guides.
