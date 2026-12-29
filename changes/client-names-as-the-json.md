### Bug Fixes (TypeScript client - a field the JSON has under another name)

#### The client names a field as the server's JSON does
- Why: `userName: string! @json("user_name")` was `userName` in the client. An answer has `user_name`, so a page read `undefined`; `validateBuyer` said a value sent under the right name was missing, and what was sent under
  the client's name the server did not take. On Spring Boot 3 a field like `xCode`, which is `xcode` in the JSON, was the same.
- Now `BuyerDTO`, `BuyerFields`, `validateBuyer`, `canXxx` and the interface of a value object have the name of the JSON, in quotes where it is no name of TypeScript's: `"nick-name"?: string;`, `value["nick-name"]`.
- `validateBuyerCodes` names a field as the server's `fieldErrors` do, by the field of the model (`userName`), as before.
- A search DTO takes no name from `@json`, on the server either: `BuyerSrchDTO` has `userName`.
- **When upgrading**: a page that reads or sends such a field by its name in the model does not compile until it says the one of the JSON. A client without such a field is written as before.
- Checked: `ClientNamesTest`, on Spring Boot 3 and 4. No page was run against a server.
- Files: `TypeScriptDtoFileRules`, `TypeScriptApiRules`, `FieldAccess`, `SourceCode`; the annotation guide (en, ko).
