### Bug Fixes (Ossie export - an enumeration over MyBatis)

#### The semantic model says the name MyBatis stores
- Why: an enumeration without `@db` is kept by its name over MyBatis, `kind VARCHAR(50)` holding `X`. `semantic_model.yml` said `datatype: Integer` and `Codes: 0 = X, 1 = Y`,
  which is what JPA stores. A query written from it (`kind = 0`) found nothing, and so did a metric's filter on a constant.
- Now a MyBatis domain's says `datatype: String` and `Codes: X, Y`, with the label where there is one (`X = ex`), and a metric compares with `'X'`. A JPA domain's
  file does not change, nor does one whose enumerations have a code.
- Checked: `SubclassTableTest.theSemanticModelSaysWhatIsStored` compares the file with the DDL of the same model over JPA and MyBatis.
- Files: `OssieSemanticModelExporter`.
