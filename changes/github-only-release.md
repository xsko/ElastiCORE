### Release (GitHub release - the repository zip and a release on GitHub only)

#### Every GitHub release carries the signed artifacts as a Maven repository; `CENTRAL_PUBLISHING_TYPE=NONE` releases on GitHub only
- Why: Maven Central limits the files an organization publishes in a month, and one release is about 250 files.
  In November and December 2026 the limit was reached and finished releases could not be published, with no
  other place to download them from.
- Before: the GitHub release carried the release notes and the SBOMs; the artifacts were on Maven Central only.
- After: the GitHub release also carries `elasticore-{version}-repository.zip`, the signed bundle the workflow
  builds for Central - a Maven repository of the three libraries, the Gradle plugin and its marker. With the
  `release` environment's variable `CENTRAL_PUBLISHING_TYPE` set to `NONE`, the workflow builds, checks and
  signs as always, uploads nothing to Central and publishes the GitHub release at once; its notes say the
  version is not on Maven Central and show the `settings.gradle` and `build.gradle` lines that use the zip.
  `elasticoreReleasedVersion` stays the last version on Central for such a release, so the README never names a
  version Central does not have; the workflow refuses a `NONE` release whose `elasticoreReleasedVersion` is the
  tag's version, and a Central release whose is not.
- Checked: the workflow's YAML parses and every `run` script passes `bash -n`.
- Files: `.github/workflows/release.yml`, `RELEASING.md`
