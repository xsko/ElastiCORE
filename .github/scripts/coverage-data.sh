#!/usr/bin/env bash
# Collects what the tests of this job ran as <module>__<task>-<job>.exec: gradle/quality.gradle reads them by the module's
# name (-PcoverageData).
# usage: coverage-data.sh <folder> <name of the job>
set -euo pipefail
shopt -s nullglob
into=$1
job=$2
mkdir -p "$into"
for exec in elasticore-project/*/build/jacoco/*.exec; do
  module=${exec#elasticore-project/}
  module=${module%%/*}
  cp "$exec" "$into/${module}__$(basename "$exec" .exec)-$job.exec"
done
ls "$into"
