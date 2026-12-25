### Bug Fixes (value objects - what an update keeps)

#### A row read and sent back as it was read is stored as before, at any depth
- Why: an update keeps a masked field that comes back as shown (issue 270). For a value object that held one step in only. In layered JPA a masked part of a value inside a value was overwritten with its own mask
  (`010-****-4444`), and an encrypted one with the mask, encrypted. Where the update writes the value whole (ddd, hexagonal, MyBatis, MongoDB) it emptied what no answer had shown or no request can set: `@writeonly`, `@nooutput`,
  `@jsonignore`, `@readonly`, `@noinput`; only a part without the read view was kept. A list of value objects kept nothing.
- Now one rule holds at any depth, for a value held as itself and as its DTO: a masked part sent back as shown, and a part the client could not see or set, is the stored one. An entry of a list, which has no key, is the
  stored entry whose answer it is, wherever it stands; one that was changed is the entry at its place in a list as long as before, or the one whose masked texts it has. Any other part an update leaves out of a value
  written whole is gone, as before. A list in a value (`notes: List<String> @readonly`) is one part.

#### An update by a search keeps each row's own
- Why: `updateBySpecification(dto, search)` wrote a masked text into every row it found.
- Now each row compares the text with its own value, on a copy of the DTO: `010-****-4444` keeps the number of each row that shows it so.
- **When upgrading:** an update that leaves out a `@writeonly` or a `@readonly` part of a value object no longer empties it. To empty one, set it in your service. A project with its own copy of the runtime
  (`runtimePackages`) copies `MaskedParts` and `Masks` again.
- Checked: `MaskedValueObjectTest`, `MaskedPartsTest`; over HTTP on H2, every column compared before and after `PUT` and `PUT /batch`, with a masked, an encrypted, a write-only and a server-set part, own and
  inherited, in a value, one and two values further in, in a member's value and in a list: JPA and MyBatis, Java and Kotlin, layered, ddd and hexagonal; MongoDB generated and compiled. `elasticore-behavior`
  `ValueObjectPartsTest` does the same in every combination (MongoDB on CI), and `EveryMarkTest` with every mark, alone and in pairs, in every place.
- Files: `MaskedFields`, `MapperBaseRules`, `JpaServiceFileRules`, `MyBatisServiceFileRules`, `MongoServiceFileRules`, the service templates, `MaskedParts`, `Masks`
