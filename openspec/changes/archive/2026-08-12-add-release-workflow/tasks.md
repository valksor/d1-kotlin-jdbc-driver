# add-release-workflow - Tasks

## 1. Workflow implementation

- [x] 1.1 Change the action references in ci.yml to commit SHA pins (the job structure is unchanged. Verify: every line of `grep -E 'uses:' .github/workflows/ci.yml` has the form `@<40-digit hex> # v<tag>`)
- [x] 1.2 Create release.yml: main push trigger, 1 job, early exit on the tag existence check → `./gradlew test` → `./gradlew shadowJar` → JAR count verification (exactly 1) → delete an existing draft → `gh release create --draft --generate-notes --target <SHA>` (design D1-D6. Verify: syntactically valid YAML + every `uses:` line is SHA pinned + permissions is only job-level `contents: write` + `persist-credentials: false` is present)
- [x] 1.3 Try the shell fragments for version reading, tag check, and JAR count verification as far as they can be reproduced locally (verify: `./gradlew properties -q | grep '^version:'` returns a value, `git tag -l v0.0.3` is empty, `ls build/libs/*-all.jar | wc -l` is 1)
- [x] 1.4 Change `version` in `build.gradle.kts` from `0.0.3-SNAPSHOT` → `0.0.3` (verify: after `./gradlew shadowJar`, `build/libs/d1-kotlin-jdbc-driver-0.0.3-all.jar` exists and there is no JAR containing `-SNAPSHOT`)
- [x] 1.5 Add to the README the procedure for getting the JAR from a Release (download `-all.jar` of the latest Release and replace the DataGrip Custom JAR) and the version operation (push a version change to main → draft → manual publish) (verify: visual review)

## 2. Repository settings (manual operation by the user, GitHub UI)

- [x] 2.1 Enable immutable releases in the repository settings (Settings → Releases. Done before merging - design D8 / Migration Plan 2) - confirmed 2026-08-12: the published release is `immutable: true` in the API

## 3. Verification in practice (completion gate. After merging into main)

- [x] 3.1 Merge the feature branch into main (the user pushes) and confirm that release.yml starts and draft release `v0.0.3` is created (verify: 1 `d1-kotlin-jdbc-driver-0.0.3-all.jar` attached to the draft, target SHA is the head of main after the merge, the tag does not exist yet) - confirmed 2026-08-12: run 31578889541 success, draft created, no tag
- [x] 3.2 The user publishes draft `v0.0.3`; confirm that tag `v0.0.3` is created and that it is frozen as immutable (replacing assets etc. is rejected) - confirmed 2026-08-12: tag = head of main `7f01b0c8`, `immutable: true`, 1 asset. The draft recreation path by push (run 31596104387) was also verified in this process
- [x] 3.3 Confirm that an ordinary push to main after publishing (version unchanged) makes the workflow exit successfully without release processing (verification in practice of the spec scenario "Push without a version change". A push that can be checked before the version change commit of 3.4 may be used instead) - confirmed 2026-08-12: run 31596741470 success. It executed up to the tag existence check, and all of the test, build, and draft creation steps were skipped. No new draft was created
- [x] 3.4 Settle the version of the first release - the original plan was to raise it to 0.1.0, but the 0.0.3 trial succeeded without problems, so **0.0.3 is the first release without raising to 0.1.0** (user decision, 2026-08-12. design D7 has been revised)

> Names and external references were updated after this change was archived.
