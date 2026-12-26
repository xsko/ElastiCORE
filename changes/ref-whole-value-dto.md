### Bug Fixes (layered - a DTO field that ends in a whole value object with @dto)

#### `keeperSpot: Spot @ref(keeper.spot)` compiles
- What happened: where the value object has `@dto`, the mapper of a layered project handed the value itself to a field that holds its DTO: `incompatible types: Spot cannot be converted to SpotDTO`. Through a
  relation, a value object, or several of them; so in 3.1.0-rc5. In ddd and hexagonal, whose DTOs carry the value itself, it compiled.
- Now the value goes through its own DTO, as the entity's own value does, and the answer shows it. Such a field is read-only, as every one of ddd and hexagonal is: send the parts by a `@ref` each.
- Checked: `RefThroughValuesTest`; over HTTP on H2: JPA and MyBatis, three architectures each.
- Files: `MapperBaseRules.java`, `WriteGuardRules.java`; annotation guide "@ref(fieldPath)" (en, ko).
