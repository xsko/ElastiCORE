### Bug Fixes (ddd and hexagonal - a search DTO field that is the key of a relation under a name of its own)

#### It is in the search DTO, and compared
- What happened: `keeperNo: long @search(eq) @ref(keeper.keeperId)` in a declared search DTO was left out in ddd and hexagonal, which have the key as `keeperId` already, and nothing said so. A request that sent
  `keeperNo` was answered every row; so was an update or a delete by condition. JPA, MyBatis and MongoDB; so in 3.1.0-rc5. In layered it was compared.
- Now the search DTO has it beside `keeperId`, and each is compared where it is sent. One the generator added itself is left out for `keeperId`, as before.
- Checked: `SearchedByAPathTest` (three stores, three architectures); over HTTP on H2: JPA and MyBatis, ddd and hexagonal.
- Files: `SearchDtoBaseRules.java`, `FieldSpec.java`, `SpecFactory.java`, `MapperSpecRules.java`, `MyBatisSearchRules.java`.
