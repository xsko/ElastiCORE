### Build and release (3.1 version numbers)

#### 3.1 is numbered `3.1.0`, `3.1.1`, ...; the Release workflow takes it, and main's history holds the 3.0 releases (issue 405)
- Why: the Release workflow accepted only `{major}.{minor}.{YYMMDD}`, so `v3.1.0` was refused. Main's history stopped at
  3.0.261119 while `release/3.0` went on to 3.0.261128, and main's `changes/` still held the fragments of the changes
  made on both lines, which those 3.0 releases had already moved into their sections: `assembleHistory` would have
  listed all of them again under `## 3.1.0`.
- Now: 3.0 keeps `3.0.YYMMDD`; 3.1 follows semantic versioning from `3.1.0` (`3.1.1`, `3.1.2`, ...), either with an
  optional `-alpha{n}`, `-beta{n}` or `-rc{n}`. `release.yml` accepts both forms - a `v3.0.` tag the date, any other
  tag the patch number, so `v3.0.1` and `v3.1.261203` are refused; every other check of the step is as it was - and `RELEASING.md` and `BRANCHING.md` say how each line is numbered. Maven (`ComparableVersion`) and Gradle
  (`DefaultVersionComparator`) both order `3.0.261127` < `3.0.261203` < `3.1.0-alpha1` < `3.1.0-rc1` <
  `3.1.0-SNAPSHOT` < `3.1.0` < `3.1.1`. Main's history has `release/3.0`'s sections 3.0.261120 to 3.0.261128 as they
  are there, `docs/releases/` their English notes, and the 74 fragments those sections already hold are gone from
  `changes/`. `elasticoreVersion` is `3.1.0-SNAPSHOT` (`Version.MAJOR` stays `3.1`, so the `_V3.1` stamp and what
  `elcoreTreeCheck` recognizes do not change); `elasticoreReleasedVersion` and the install snippets of the READMEs
  and the guides name 3.0.261127, the latest 3.0 on Maven Central.
- Checked: the step of `release.yml`, run locally with Git Bash on `v3.1.0` and on a copy of the tree as the release
  commit will have it (accepted), on the tree as it is (refused: `elasticoreVersion` is a `-SNAPSHOT`), and on a list
  of tags (`v3.1.0`, `v3.1.1`, `v3.1.0-rc1`, `v3.2.0`, `v3.0.261127`, `v3.0.261015-alpha1` accepted; `v3.1`,
  `v3.1.01`, `v3.1.0-SNAPSHOT`, `v3.1.0-RC1`, `v3.0.2611`, `v3.0.1`, `v3.1.261203` refused). `ReadmeTest`, the guide tests, `VersionTest`,
  `TreeCheckRunnerTest`, `elcoreRulesCheck -Pstrict` (158 MATCH / 0 DIFF / 2 ACCEPTED), `elcoreTreeCheck` (0 differ).
- Files: `.github/workflows/release.yml`, `RELEASING.md`, `BRANCHING.md`, `gradle.properties`, `README.md`,
  `README.ko.md`, the install snippets of the ddd-customize, migration, rule-dev and rule guides (en, ko),
  `elasticore-history.md`, `docs/releases/3.0.261120.md` to `3.0.261128.md`, `changes/` (74 fragments removed).
