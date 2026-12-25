### Bug Fixes (search - a text of white space or control characters)

#### A search's text that says nothing is no condition, in every store and language
- What happened: over JPA `updateBySpecification(dto, searchDTO)` with `keyword = "\u0001"` still changed every row, which an update by a search that asks for nothing no
  longer does. The mapper took the text for a value, and the search trimmed it to nothing: `like '%%'`, or no word at all. Four places decided what such a text is, each its own way:
  the Java mapper (`isBlank()`), the Kotlin one (`isNotBlank()`, which knows more blanks), MyBatis's XML and MongoDB's Criteria (`trim()`), and the words of a search box.
- Now they ask one method of the runtime, `Words.hasText(text)`: a text says something when it holds a character that is neither white space - a no-break, an ideographic or an em space
  included - nor a control character. Otherwise the search leaves the condition out and an update by it is refused, as with a blank text (`"  "`), which every store read so already.
- What a create or an update stores is not touched: `"  "` sent for a field is kept by the rules it was. A related row's string key of such characters alone names no row, as a blank one did.
- **On regeneration** one line changes in every mapper, `hasValue(String)`; over MyBatis `<if test="s.title != null and s.title.trim() != ''">` is
  `<if test="@io.elasticore.springboot3.mapper.Words@hasText(s.title)">`, and the repository's `hasCondition` with it; over MongoDB the same in the repository's `criteria` and `hasCondition`. It needs the runtime of
  this version. The code 2.x generates does not change.
- When upgrading: a search by a text of control characters (JPA), of a no-break space (Java) or of an ideographic space (MyBatis, MongoDB) finds what the search finds without it, where it found nothing or rows that hold one.
- Checked: `WordsTest.saysNothing`; `elasticore-behavior` `OverriddenServiceTest.aTextThatSaysNothingIsNoCondition`: six such texts, the search and the update,
  on H2 in JPA and MyBatis, Java and Kotlin, layered and hexagonal, and in CI on MongoDB. `MyBatisGenerationTest`, `MongoGenerationTest`.
- Files: `Words.java`, the mapper templates (`v3/`, `kt/`), `MyBatisMapperRules.java`, `MyBatisSearchRules.java`, `MongoRepositoryRules.java`, `MongoKotlinRepository.java`; migration guide (en and ko).
