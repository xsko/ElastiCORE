### Bug Fixes (merge - a module whose folder is renamed)

#### The base of a module's generated files goes with its folder
- Why: `.elasticore/generated-base.zip` names a file by its path in the project. After the folder of a module was renamed, its edited
  files were no longer known: the build left them as they were (`source(s) without a stamp that .elasticore/generated-base.zip does not
  hold`), and no later change of the DSL was merged into them.
- Now: when the base knows files under a folder that has neither them nor a blueprint any more, and a module it does not know has them at
  the same paths, the base takes the new folder: `[elcore3] renamed   : app/ is store/ now - the base of its 16 generated file(s) goes with it`.
- When upgrading: nothing. For a module renamed before, take the base of the commit before the renaming and build again.
- Checked: `LeftOutModulesTest.aModuleWhoseFolderIsRenamedTakesItsBaseAlong` - an edited service, the folder renamed, a change of the DSL
  merged into it, no migration written; also with the module left out of the build in between.
- Files: `GeneratedCache`, `LeftOutModules`, `RulesGenRunner`; the env guide's section 12.6.
