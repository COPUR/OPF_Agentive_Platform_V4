# Change-evidence exemptions

`scripts/verify_change_evidence.py` still requires test and documentation evidence for production source.

These changes do not count as production source:

- Lockfiles (`package-lock.json`, `yarn.lock`, `pnpm-lock.yaml`, and the other names in the script).
- Compose files (`docker-compose*.yml`, `compose.yaml`, `compose.yml`).

A `package.json` change is still production source unless every commit in the PR range (`base..head`) is authored by `dependabot[bot]` and only dependency manifests, lockfiles, compose files, Dockerfiles, or workflows are modified. A Dependabot-only dependency range passes the gate without bypassing checks on application source code.
