# The pinned server contract

`contract.json` is the document jellyscale serves for `v1`: OpenAPI 3.1 with its operations, example answers, refusal reasons and next actions. It is byte-for-byte the server's joined document at the commit in `source.json`, not a hand-written copy.

jellyscale keeps the fragments named in `source.json` under `internal/contract/v1/` and joins them at start.

To pin a new commit, run `mise exec -- node scripts/update-contract.mjs <commit>` (Node 24, pinned in `mise.toml`). It fetches the fragments, joins them as jellyscale does, and rewrites `contract.json` and `source.json`. It also fetches the example files `source.json` lists under `fixtures`, unchanged, to the same path here; `fixtures/subtitles/` holds the image-subtitle answers, cue manifests and pictures an app that sends no `device.subtitles` is never given. Then bring `contract/src/main/kotlin/dev/octave/contract/Models.kt` up to date with it; the contract module's tests decode every example answer.

The sets of reasons, actions, operations and fields are open. Models keep their wire names as strings; treat a value you do not know as the contract says, never as an error.
