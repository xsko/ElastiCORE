### Bug Fixes (3.0 code - `@search(words:...)` over an `@encrypt` field)

#### A word search over the entity's own encrypted field stops the build
- Why: `keyword: string(50) @search(words:memo, phone)` with `phone` encrypted built, and never found a row by its phone: a word is a part of the text, and the
  column holds a ciphertext. The guide says the build stops. It did for a field reached through a relation or in a value object (`customer.phone`), and not for the entity's own.
- Now it stops for the entity's own field, one of an `@abstract` parent and the blind index: `[shop] MemberSrchDTO.keyword: @search(words:...) looks in phone,
  which is encrypted - a word is a part of the text, and an encrypted column is found by equality only; leave it out of the words, and search it by its
  own @search(eq)`. JPA and MyBatis, Java and Kotlin, and where the words are said on the entity's field.
- **When upgrading**: take the encrypted field out of the words. The answers stay the same - it matched nothing.
- Checked: `EncryptFieldTest.wordsOverTheEntitysOwnEncryptedFieldAreRefused`.
- Files: `SpecFactory`; migration guide.
