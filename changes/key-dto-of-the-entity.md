### Bug Fixes (an entity without @dto - the key in the DTO declared for it)

#### The project compiles where the DTO declares the key again
- What happened: with `SaleDTO: dto @template(Sale)` and a line of its own for the key, `saleId: long` or `saleId: long @ref(saleId)`, no `SaleKeyDTO` was written, and the service and the controller, which take
  it, did not compile. Only `saleId: long @id` was read as the key; so in 3.1.0-rc5.
- Now the key DTO is written where the entity has a key, whatever its DTO says of it.
- A DTO without the key - `saleId: --`, or the key under another name alone (`no: long @ref(saleId)`) - did not compile either: a create and an update read the key from it. The build stops, with the file and the
  line, and says what to declare. An entity whose service writes nothing (`@readonly`) needs no key in its DTO.
- Checked: `KeyDtoImportsTest`; create, update, read and delete over HTTP on H2.
- Files: `RulesGenRunner.java`.
