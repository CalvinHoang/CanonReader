#!/usr/bin/env bash
# Clone the Standard Ebooks source repos the pipeline reads and the
# Project Gutenberg texts, from their GITenberg mirrors.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p se
while read -r repo; do
  [ -z "$repo" ] && continue
  if [ -d "se/$repo" ]; then
    git -C "se/$repo" pull -q --ff-only
  else
    git clone -q --depth 1 "https://github.com/standardebooks/$repo.git" "se/$repo"
  fi
  echo "ok  $repo"
done < sources.txt

mkdir -p pg
grep -v '^#' gutenberg.txt | while read -r repo; do
  [ -z "$repo" ] && continue
  if [ -d "pg/$repo" ]; then
    git -C "pg/$repo" pull -q --ff-only
  else
    git clone -q --depth 1 "https://github.com/GITenberg/$repo.git" "pg/$repo"
  fi
  echo "ok  $repo"
done
