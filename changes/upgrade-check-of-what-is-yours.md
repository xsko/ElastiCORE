### Bug Fixes (upgrade check)

#### The report of a move to 3.1 finds more of what a project wrote itself
- A search DTO the DSL declares is compared under any name, not under `...SrchDTO` alone.
- Of a layered lifecycle it lists the methods and paths of your own that have the name of a command, and the lines that set a
  state on a DTO, which an update no longer stores.
- The first 3.x build of a 2.x project is told which column of a one-to-one relation goes.
- Checked: `UpgradeSectionTest`, red before.
- Files: `UpgradeSection`, `RulesGenRunner`.
