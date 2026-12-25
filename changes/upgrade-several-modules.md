### Bug Fixes (upgrade from 2.x - a project of several modules)

#### The first 3.0 build of a project of several modules merges the files edited since 2.x generated them
- Why: that build generates the 2.x code once more, in memory, as the base of the files you edited. In a project of several modules
  (`elasticore { modules }`, or the modules the plugin finds) it named them by the folder of the last module instead of the project's, so
  no edited file found its base: every one was left with its 2.x text and stamp (`still stamped (edited, base not confirmed)`) beside
  the 3.0 code around it, and no later build merged them either.
- Now: they are merged as in a project of one module (`MERGED(your edits kept)`). A module the first 3.0 build was not told about is
  read the same way by the first build that has it.
- When upgrading: a project that has done its first 3.0 build has its stamped files left as they are. To have them merged, take the
  sources and `.elasticore/` back to the commit before that build and build again; or move the edits by hand.
- Checked: `LeftOutModulesTest.aModuleLeftOutOfTheFirstThreeZeroRunMergesItsEditsOnceItIsThere` - a project of two modules with 2.2's stamps, an
  edited DTO in each. Published 3.1.0-rc5 leaves both files as they are.
- Files: `RulesGenRunner`.
