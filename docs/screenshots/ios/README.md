# iOS simulator screenshot

The CI runner installed the ad hoc signed simulator build on a fresh iPhone 16 simulator with iOS 18, launched the app and captured the entire 1179 × 2556 screen with `xcrun simctl io screenshot`. The app was running before and after capture. This checks the connection screen. The [Android workflow](../android/README.md) covers review and source navigation with fictional data.

[CI run 49007163523](https://github.com/mymindinsane/pocketbucket/actions/runs/49007163523) tested commit `6bc8b088e8f4833be8bf64d0801bcecfa3f45fa6`. The original PNG is in `ios-check-reports` (artifact `16631491286`). See the [SHA-256 checksum](SHA256SUMS).

## Connection screen

[Original PNG](ios-login.png)

<img src="ios-login.png" alt="Connection screen" width="360">
