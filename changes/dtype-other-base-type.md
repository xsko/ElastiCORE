### Bug Fixes (v3 DTO and mapper - a `@dtype` that names another base type)

#### A `@dtype` of another base type converts both ways when nothing is lost, and is not used otherwise
- Why: a field whose `@dtype` names another base type than its own - `qty: int @dtype(Long)`,
  `code: string(20) @dtype(Integer)`, `amount: long @dtype(String)` - did not compile in any mode. The DTO declared the
  `@dtype` (`private Long qty;`) while the mapper copied the value as it was
  (`setVal(from.getQty(), to::setQty, isSkipNull)`: `no suitable method found for setVal(Integer,to::setQty,boolean)`),
  in Java and Kotlin, over JPA, MyBatis and MongoDB; 2.x writes the same lines. The MyBatis and MongoDB search called
  `trim()` on `code`'s `Integer` (`cannot find symbol: method trim()`), and a range's two ends had two types
  (`Long qtyFrom`, `Integer qtyTo`).
- After (the 3.0 code, Java and Kotlin alike, and a TypeScript client of it): a `@dtype` the field's type converts to and
  back without loss, for every value the field's type holds, is the DTO's type, and the mapper converts both ways:

  | Field type | `@dtype` used | To the DTO (Java / Kotlin) | Back to the entity (Java / Kotlin) |
  |---|---|---|---|
  | `int` | `Long` | `e.longValue()` / `e.toLong()` | `Math.toIntExact(e)` |
  | `int` | `Double` | `e.doubleValue()` / `e.toDouble()` | `java.math.BigDecimal.valueOf(e).intValueExact()` |
  | `int`, `long` | `BigDecimal`, `BigInteger` | `java.math.BigDecimal.valueOf(e.longValue())` / `...valueOf(e.toLong())` | `e.intValueExact()`, `e.longValueExact()` |
  | `float` | `Double` | `e.doubleValue()` / `e.toDouble()` | `e.floatValue()` / `e.toFloat()` |
  | `BigInteger` | `BigDecimal` | `new java.math.BigDecimal(e)` / `java.math.BigDecimal(e)` | `e.toBigIntegerExact()` |
  | `int`, `long`, `float`, `double`, `BigInteger`, `decimal` | `String` | `e.toString()` | `Integer.valueOf(e)` ... `new java.math.BigDecimal(e)` / `e.toInt()` ... `java.math.BigDecimal(e)` |

  Not used: `long` -> `Double` (53 bits do not hold 64), `int` -> `Float`, `double`/`float` -> `BigDecimal` (NaN and the
  infinities are none), and every narrowing or text-to-number pair (`string` -> `Integer`, `long` -> `Integer`), dates and
  `boolean`. The way back is exact or fails - a `Long` beyond an `int`, a fraction for an `int`, text that is no number
  throws instead of saving another value. Any other pair is not used: the DTO keeps the field's type, the mapper copies it,
  and the build says once per field `[shop] Item.code @dtype(Integer) is not used: a String does not convert to Integer and
  back without loss - the DTO keeps String`. A search DTO searches by the field's type either way (`Integer qtyFrom`,
  `Integer qtyTo`, `String code`), over JPA, MyBatis and MongoDB, Java and Kotlin; over JPA a bare `@search` keeps a
  `String` `@dtype`, which `toSpec` hands to `setSpec(sp, name, String)`. The way back reads the DTO's `@dtype`, so a DTO
  that gives the entity's `stock: int` its own `@dtype(Long)` converts too. Unchanged: a `@dtype` of the field's own type
  or no base type; a DTO field the entity does not have (never copied - it keeps its `@dtype`); the 2.x-compatible output
  and the 2.x generator, which still do not compile such a field.
- Checked: `BaseTypeDtypeTest` (new; fails before: the DTO declared `Integer code`, the mapper wrote no conversion, the
  search DTO `Long qtyFrom`), among them `everyHonouredPairComesBackTheSame`, which compiles the mapper's two
  conversions of every honoured pair and runs them over the ends of each type, zero, a fraction, NaN, the infinities
  and a scale, and the refusals; `SearchDtoTest`, `MapperSpecTest`, `MapperRefMappingTest`, `KotlinDtoFileTest`. A
  throwaway project with the fields above over JPA, MyBatis and MongoDB: Java layered stopped at javac's 100 errors
  (`setVal`, `trim()`) and compiles, as do Java `ddd` and `hexagonal` (JPA, MyBatis) and Kotlin layered (JPA, MongoDB)
  and `hexagonal` (JPA); a round trip through the generated mappers (Java: JPA, MyBatis, MongoDB; Kotlin: JPA, MongoDB)
  brings every value back and refuses a `Long` beyond an `int` and `"12a"`. `elcoreRulesCheck -Pstrict` 158 MATCH / 0
  DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 / 0 / 0.
- Files: `BaseTypeDtype.java` (new), `DtoBaseRules.java`, `MapperBaseRules.java`, `SearchDtoBaseRules.java`,
  `BaseTypeDtypeTest.java` (new), `elasticore-annotation-guide.md` (en, ko).
