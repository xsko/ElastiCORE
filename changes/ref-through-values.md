### Bug Fixes (DTO - `@ref` to a part of a value object)

#### `@ref(box.pin.tel)` compiles, in a `@searchResult` DTO and in any other
- What happened: the mapper read the second part of any path, `to.setPinTel(from.getBox().getPin())`: `incompatible types: Pin cannot be converted to String`. So a value object inside a value
  object, a value object of a related row (`@ref(buyer.place.city)`) and the guide's own `@ref(board.boardType.name)` did not compile, in Java and Kotlin, in every store and architecture. A path of two
  parts (`@ref(home.fee)`) was right.
- Now it reads each part, where the one before is there: `if(hasValue(from.getBox()) && hasValue(from.getBox().getPin())) to.setPinTel(from.getBox().getPin().getTel());`.
- A layered DTO of the entity writes it back through value objects - of a related row over JPA alone, whose update writes that row too - but not what is `@readonly`. Through a second row
  (`@ref(buyer.firm.name)`) it is read over JPA and MongoDB and never written; under MyBatis, which reads a joined row's own relations by their keys, the build stops and says so. One
  that ends at a `@password` is left out, as one of two parts is.

#### Layered: a part sent for a row without the value is stored
- What happened: `homeFee: money(12.2) @ref(home.fee)` in the DTO of the entity was written only into a value the row had. A create, or an update of a row without one, answered 200 and stored nothing. JPA,
  MyBatis and MongoDB, Java and Kotlin.
- Now the mapper makes the value: `if(to.getHome() == null) to.setHome(new Spot());`. A related row there is none of is not made. In ddd and hexagonal such a field is read-only, as it was: a value object
  is replaced whole, by sending it.
- **When upgrading:** a layered project whose own DTO has such a field stores what requests send in it from now on. The 2.x-compatible output is as it was.
- Checked: `RefThroughValuesTest`; one and two levels, the value with and without `@dto`, in the `@searchResult` DTO and in the entity's own, over HTTP on H2 with the rows read by JDBC (layered, ddd and
  hexagonal JPA, layered and hexagonal MyBatis); `elasticore-behavior` `ValueSearchTest`.
- Files: `MapperBaseRules.java`, `ServiceAccessRules.java`; annotation guide "@ref(fieldPath)", migration guide (en, ko).
