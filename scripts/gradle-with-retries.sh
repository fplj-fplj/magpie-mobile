#!/usr/bin/env bash
set -uo pipefail

if (($# == 0)); then
  echo "usage: gradle-with-retries.sh <command> [args...]" >&2
  exit 2
fi

max_attempts=${GRADLE_RETRY_ATTEMPTS:-3}
if ! [[ "$max_attempts" =~ ^[1-9][0-9]*$ ]]; then
  echo "GRADLE_RETRY_ATTEMPTS must be a positive integer" >&2
  exit 2
fi

log_file=$(mktemp)
trap 'rm -f "$log_file"' EXIT

for ((attempt = 1; attempt <= max_attempts; attempt++)); do
  : > "$log_file"
  set +e
  "$@" 2>&1 | tee "$log_file"
  result=${PIPESTATUS[0]}
  set -e

  if ((result == 0)); then
    exit 0
  fi

  if ((attempt == max_attempts)) || ! grep -Eiq \
    'status code[ :]+(429|5[0-9]{2})|HTTP response code[ :]+(429|5[0-9]{2})|HTTP[ /]+(429|5[0-9]{2})|Too Many Requests|Service Unavailable|Gateway Timeout|Could not find [A-Za-z0-9_.-]+:[^ ]+|Temporary failure in name resolution|Connection reset|Read timed out|timed out' \
    "$log_file"; then
    exit "$result"
  fi

  delay=$((attempt * 15))
  echo "Gradle hit a transient repository/network error; retrying in ${delay}s (attempt $((attempt + 1))/${max_attempts})." >&2
  sleep "$delay"
done
