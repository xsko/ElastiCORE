### Bug Fixes (`@encrypt` - a field of an aggregate's member with `@dto`)

#### `@encrypt` on a member's field builds when nothing searches it
- What happened: `Book: meta: entity @aggregate(Shelf) @dto` with `tel: string(30) @encrypt` stopped the build: `an encrypted field searched by equality keeps
  a blind index written with its row, and Book is saved through Shelf ... or do not search it`. Nobody searched it. The loader marks every
  field of an `@dto` entity as searched, and `@searchBypass` did not help. JPA and MyBatis.
- Now a search the model says counts, as for a value object's field: without one the member's column is encrypted and read as the value with its
  root, there is no blind index, and the member's search DTO leaves the field out. With `@s(eq)` or `@search` the build stops as before.
- When upgrading: nothing. A member without `@dto`, and an entity's own field, generate what they did.
- Checked: `EncryptFieldTest.anAggregateMembersFieldIsEncryptedWithoutASearch` (JPA and MyBatis, Java and Kotlin); `elasticore-behavior`
  `EncryptTest.aMembersColumn` reads the ciphertext in the table and the value in the API.
- Files: `SpecFactory.java`; annotation guide, "@encrypt" (en and ko).
