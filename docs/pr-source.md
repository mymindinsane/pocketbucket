# Pull request review and source browsing

Implemented for the Bitbucket Data Center 8.19 REST contract. Open a repository to list open PRs or select **Source**. Open a PR for its description, author, branches, reviewers and **View diff**. Use the top-right menu to disconnect. Light and dark colors follow your device setting.

## Reading changes

Tap a filename in **Files changed** to fold or expand that file. The top row counts additions and removals in the returned diff. Old and new line numbers appear in separate columns. Plus and minus markers distinguish additions and deletions even without color.

Long lines wrap by default. Use the wrap icon in the toolbar to switch to horizontal scrolling. Swipe across the code to move the lines together while the line numbers stay fixed. Source files use the same controls. Long-press a line to select text without copying its line number or diff marker.

Highlighting runs locally, line by line, for Kotlin, Java, JavaScript, TypeScript, Swift, Python and JSON. It can miss multiline constructs. Other files and lines longer than 4,096 UTF-16 units use plain text.

The diff includes renames and binary-file notices. It uses Bitbucket’s effective PR diff and checks both branch heads before and after reading it. An incomplete-diff notice tells you when the server has truncated the result. Bitbucket’s hard limit prevents fetching additional pages.

## Review and merge

- Tap **Review**, choose **Approve**, **Request changes** or **Clear review**, then tap **Submit review**. The three choices send `APPROVED`, `NEEDS_WORK` and `UNAPPROVED`. The authenticated identity comes from `/plugins/servlet/applinks/whoami`; an exact username match in `/rest/api/1.0/users?filter=...` supplies its actual slug. No guessed account is used. Servers that disable the identity endpoint cannot use review actions until identity lookup succeeds. Authors cannot review their own PR. `lastReviewedCommit` pins the displayed source commit and lets the server reject a changed head.
- **Merge** rechecks the PR version and both heads, then requests mergeability. Conflicts, vetoes and unknown outcomes block confirmation. The dialog names the source/target branches and target repository. **Confirm merge** checks the revision again and posts the confirmed version with `autoMerge=false`. Bitbucket chooses the repository's default strategy and enforces its permissions, merge checks and branch restrictions. The returned `MERGED` PR updates the screen.
- Writes are single-flight. Navigation and disconnect are disabled while a write is pending. No writes are automatically retried. After an uncertain response, the app explains that the operation may have completed and requires a successful details refresh before another mutation. A successful write followed by a failed readback retains its success notice and the returned review status.

## Browsing source

**Source** opens the default branch’s root. Selecting a branch pins its latest commit and keeps the current path. If the path is missing on that branch, switch back or open the parent directory. Closing the selector without choosing a branch returns to the previous folder or file. Directory navigation and subsequent file pages keep the resolved revision. Text is selectable and numbered; directories, empty files, binary files and submodules have distinct states. Submodule traversal and binary previews are not implemented. File/directory pages explicitly use the server cursor; refresh replaces accumulated pages. Back opens the parent directory.

Review changes require a personal authenticated account with repository read permission. Merge additionally needs repository write access and an appropriate PAT scope. JSON responses are limited to 4 MB; larger resources show an error instead of being silently cut off. System TLS validation, credential storage, redirect refusal and the no-retry policy remain in effect. Closing the API also closes its independently created engine.

## Verification

The common suites cover HTTP method/path/body contracts, exact identity matching, review SHA guards, merge version/default strategy, HTTP conflicts, merge vetoes, diff mapping/truncation, path encoding, binary files, opaque cursors, repeated taps, uncertain writes, source revision pinning and navigation. All test identities and repository contents are fictional.

`ReviewSourceFlowTest` runs the real shared Compose UI, production ViewModel and REST adapter inside Android. Only the HTTP engine and credential store are replaced with offline fixtures. It enters fictional credentials, opens a pull request, switches diff display modes, submits and clears reviews, cancels and confirms a merge, selects a branch, reads a source file and disconnects. Screenshots come directly from Android's `UiAutomation.takeScreenshot()`; no image generation or compositing is used. They are saved to the target app's private files `screenshots/` directory.

```sh
./gradlew :core:jvmTest :composeApp:testDebugUnitTest :composeApp:lintDebug :composeApp:assembleDebug
./gradlew :composeApp:connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
mkdir -p screenshots
adb exec-out run-as dev.pocketbucket.app cat files/screenshots/02-diff.png > screenshots/02-diff.png
```

The Android workflow uses fictional data. Live enterprise compatibility, physical-device secure storage, VPN and certificate checks require separate verification. See the [validation record](validation.md) for iOS and Android results.

Original verified frames and their CI provenance are available in the [Android screenshot gallery](screenshots/android/README.md).
