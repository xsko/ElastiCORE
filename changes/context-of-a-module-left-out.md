### Bug Fixes (builds of several modules - `config.context.uses`)

#### A context that uses a domain of a module left out of the build is not told that the project has no such domain
- Why: `context: { uses: base }` in `app`, built without `core`, which has the domain `base`, gave the DSL warning `[shop] context uses base, which is no
  domain of this project.` The domain is there, and the build leaves its module alone and says so. With `-Pstrict` the warning failed `elcoreValidate` for
  every such build.
- Now a domain counts wherever its module is, also one that was not generated yet. A name that no module has is still a warning.
- Checked: `LeftOutModulesTest` builds `app` without `core`, before and after a build of both, and one more time with a name no module has.
- Files: `ContextMap`, `LeftOutModules`, `RulesGenRunner`.
