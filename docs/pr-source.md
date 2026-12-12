# Pull request review and source browsing

Implemented for the Bitbucket Data Center 8.19 REST contract. Open a repository to list open PRs or select **Source**. Open a PR for its description, author, branches, review participants and **View diff**.

- The diff shows source/destination paths, additions, deletions, renamed files, binary-file notices and line numbers. It uses the effective PR diff rather than an arbitrary target-to-source comparison. PR source/target SHAs are checked before and after reading it. Nested truncation flags produce an explicit incomplete-diff notice; the server's hard cap cannot be paginated away.
- **Approve**, **Request changes** and **Clear review** submit `APPROVED`, `NEEDS_WORK` and `UNAPPROVED`. The authenticated identity comes from `/plugins/servlet/applinks/whoami`; an exact username match in `/rest/api/1.0/users?filter=...` supplies its actual slug. No guessed account is used. Servers that disable the identity endpoint cannot use review actions until identity lookup succeeds. Authors cannot review their own PR. `lastReviewedCommit` pins the displayed source commit and lets the server reject a changed head.
- **Merge…** rechecks the PR version and both heads, then requests mergeability. Conflicts, vetoes and unknown outcomes block confirmation. The dialog names the source/target branches and target repository. **Confirm merge** checks the revision again and posts the confirmed version with `autoMerge=false`. Bitbucket chooses the repository's default strategy and enforces its permissions, merge checks and branch restrictions. The returned `MERGED` PR updates the screen.
- Writes are single-flight. Navigation and disconnect are disabled while a write is pending. No writes are automatically retried. After an uncertain response, the app explains that the operation may have completed and requires a successful details refresh before another mutation. A successful write followed by a failed readback retains its success notice and the returned review status.
- **Source** opens the default branch's root. **Branches** selects another branch by commit. Directory navigation and subsequent file pages keep the resolved revision. Text is selectable and numbered; directories, empty files, binary files and submodules have distinct states. Submodule traversal and binary previews are not implemented. File/directory pages explicitly use the server cursor; refresh replaces accumulated pages. Back opens the parent directory.

Review changes require a personal authenticated account with repository read permission. Merge additionally needs repository write access and an appropriate PAT scope. JSON responses are limited to 4 MB; larger resources show an error instead of being silently cut off. System TLS validation, credential storage, redirect refusal and the no-retry policy remain in effect. Closing the API also closes its independently created engine.

## Verification

The common suites cover HTTP method/path/body contracts, exact identity matching, review SHA guards, merge version/default strategy, HTTP conflicts, merge vetoes, diff mapping/truncation, path encoding, binary files, opaque cursors, repeated taps, uncertain writes, source revision pinning and navigation. All test identities and repository contents are fictional.

`ReviewSourceFlowTest` runs the real shared Compose UI, production ViewModel and REST adapter inside Android. Only the HTTP engine and credential store are replaced with offline fixtures. It enters credentials, navigates projects/repositories/PRs, opens a diff, approves, requests changes, confirms a merge, selects a branch and reads a source file. Screenshots come directly from Android's `UiAutomation.takeScreenshot()`; no image generation or compositing is used. They are saved to the target app's private files `screenshots/` directory.

```sh
./gradlew :core:jvmTest :composeApp:testDebugUnitTest :composeApp:lintDebug :composeApp:assembleDebug
./gradlew :composeApp:connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
mkdir -p screenshots
adb exec-out run-as dev.pocketbucket.app cat files/screenshots/02-diff.png > screenshots/02-diff.png
```

This verifies the application flow against fixtures. It does not establish compatibility with a live enterprise instance, physical-device secure storage, VPN, certificates or iOS. The new shared sources still need the current commit's macOS/Xcode build and native tests; Linux cannot produce an iOS simulator screenshot.

Original verified frames and their CI provenance are available in the [Android screenshot gallery](screenshots/android/README.md).
