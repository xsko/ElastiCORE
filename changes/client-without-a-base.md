### Bug Fixes (TypeScript client - a repository without the merge base)

#### The client is built again from a repository that does not have `.elasticore/generated-base.zip`
- Why: with the client's files on disk and no merge base, the build ended with exit value 1 and `src/main/ts/ClubKeyDTO.ts:
  java.lang.StringIndexOutOfBoundsException` for each DTO that imports nothing. Such a file starts with an empty line, and the generator looked in
  it for the version of a stamp. No base was written either, so every later build ended the same way until the files were deleted.
- Now a first line without a stamp is not asked for a version. The file is compared with what is generated, as any other file without a base.
- The generator of the 2.x code has the same check. For a generated file whose stamp somebody had replaced by an empty line it printed the exception and
  wrote the file again. It leaves the file now if nothing else in it differs, as it does with one whose stamp is gone, and writes it as before if something does.
- Checked: `GeneratedMergeTest` builds a client, deletes the base and builds again: no file changes, and the next change of the DSL reaches the client.
- Files: `HashUtils`, `RulesGenRunner`; `GeneratedMergeTest`.
