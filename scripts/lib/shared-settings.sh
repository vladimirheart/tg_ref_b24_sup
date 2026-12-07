#!/bin/sh
initialize_iguana_shared_settings() {
  if [ ! -f "$REPO_ROOT/config/shared/settings.json" ]; then
    if [ ! -f "$REPO_ROOT/config/shared/settings.example.json" ]; then
      echo '[ERROR] Shared settings.example.json is missing.' >&2
      return 1
    fi
    cp -n "$REPO_ROOT/config/shared/settings.example.json" "$REPO_ROOT/config/shared/settings.json"
  fi
}
