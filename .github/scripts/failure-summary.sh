#!/usr/bin/env bash
# Puts the failing tests and Gradle's own explanation of a build log into the run summary as annotations.
# usage: failure-summary.sh build.log
set -euo pipefail
log=$1
[ -f "$log" ] || exit 0
sed 's/%/%25/g' "$log" \
  | awk '/ FAILED$/ {if (n > 0) print buf; buf = $0; n = 4; next}
         n > 0     {buf = buf "%0A" $0; if (--n == 0) print buf}
         END       {if (n > 0) print buf}' \
  | sed -n '1,9p' | while IFS= read -r failure; do echo "::error title=Failed::${failure}"; done
wrong=$(sed -n '/What went wrong:/,/^\* Try:/p' "$log" | sed -n '1,40p' | sed 's/%/%25/g' | awk 'BEGIN {ORS = "%0A"} {print}')
if [ -n "$wrong" ]; then echo "::error title=What went wrong::${wrong}"; fi
