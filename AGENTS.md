# Working on GAIA Code for Android

This repository builds the standalone Android client. Read the
[contribution guide](CONTRIBUTING.md) and [architecture](docs/architecture.md)
before changing a workflow. Start ordinary work from `develop` and target it
with the pull request. Keep changes focused and preserve unrelated edits.

## Where changes belong

- Wire Android lifecycle, trusted handoffs and dependencies in `app`. Keep
  Compose screens in the feature that owns the interaction. Collect state
  with the lifecycle and pass actions back to the ViewModel.
- Put workspace values in `core:model`, interfaces in `core:domain`, and
  networking, storage and device audio in `core:data`. Reuse controls and
  accessibility conventions from `core:designsystem`.
- Coordinate operations through `feature:session`. Put new actions and tests
  beside the related conversation, project, editor, review or speech code.
  Keep the ViewModel focused on wiring. The [module map](docs/architecture.md#modules)
  describes the UI features and their dependencies.
- Shared wire contracts live in `sdk/code` in
  [GAIA Android](https://github.com/gaia-framework/gaia-android).
  Develop against a local source override, then pin the reviewed, publicly
  fetchable 40-character commit in [code-sdk-revision.txt](gradle/code-sdk-revision.txt).
  Verify the app with that exact revision and its version catalog.

## Trust and recovery

- Treat a handoff as a navigation request. Verify the caller, server binding,
  pairing and fresh task membership before opening private data. Preserve
  HTTPS enforcement and the debug-only loopback exception.
- Keep one-time codes, credentials, input, media, transcripts and project
  contents out of logs, saved UI state and test reports. Use the existing
  Keystore-backed vault for supported opt-in recovery. Preserve its server,
  grant and task bindings and clear protected data on revocation.
- Check late responses against the current pairing, task and revision.
  Keep unsaved edits bound to their original file digest. Reconcile lost
  responses with reads. Reuse a request ID only for the same supported
  retry. Never replay an approval, terminal action or browser input.
- Use disposable fixtures and explicitly selected test devices. Follow
  [Security](SECURITY.md) for private reports.

## Before handing off

Add a regression test at the owning layer and run the
[local checks](CONTRIBUTING.md#verify-the-change). Check compact and expanded
layouts, large text and lifecycle transitions for UI changes. Report the
commands, device/API coverage and live checks separately, including skips.
Update the relevant [guide](README.md#guides) when behavior changes.

Keep `gaiaVersionName` unchanged on feature branches. Follow the
[release guide](docs/release.md) for authorized release work only.
Keep fork and pull request CI read-only and independent of signing material.
