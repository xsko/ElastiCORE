### Changes (release - the GitHub release's notes)

#### A GitHub release says first where to get the version
- Why: the Maven Central coordinates were written after the notes. On 3.1.0-rc4 that was line 357 of 361, so the page
  looked as if the version were not on Maven Central.
- Now: the notes begin with it - the plugin's line and each library with its Maven Central page, or, for a release on
  GitHub only, that it is there only and how to use the attached repository is at the end. The history is linked without
  "(in Korean)": its later entries are in English.
- Checked: the step's script run in bash for both kinds of release, and the text it writes read.
- Files: `.github/workflows/release.yml`
