# BOS security changes (2026-12-17)

Applied from the Piko audit in the BOS fork. Host apps X/Instagram still track on their own.

- Import/Export login token: patch off by default, token export removed
  (no clipboard/plaintext-file export), export screen behind FLAG_SECURE.
  Import remains.
- GTranslateV2 (ftapi.pythonanywhere.com) deleted; legacy selection falls
  back to direct Google. FxTwitter remains explicit opt-in only.
- Native reader mode off by default (sends tweet ID to twitter-thread.com).
  WebView: no JS-to-Java bridge, file/content access off, navigation
  blocked except https x.com/twitter.com.
- Custom NewX translator: https required except localhost/127.0.0.1/[::1],
  enforced in config and HTTP layer. Residual: API keys are still stored
  in plain app settings (excluded from settings export, not Keystore-
  encrypted) - do not add a valuable key until that is implemented/tested.
- Show changelogs patch off by default (no raw.githubusercontent.com fetch).
- Export all activities: already off by default, description warns never
  to enable. Spoof client version / anonymous viewing not changed
  (account-ban risk, not a data leak).
- TweetInfoAPI (FxTwitter source label, off by default): numeric IDs only.

Not build/device tested yet: build the .mpp and test patching X/Instagram
before installing.

## BOS 3.12.1: Instagram Liquid Glass (southstar21 port)

- Ported only `Liquid Glass navigation bar` from southstar21dev/southstar21-patches
  (GPL-3.0; Kyant0/AndroidLiquidGlass parts Apache-2.0, license in LICENSES/).
- Included extension code: liquidglass + its settings UI + compat clash check.
  NOT included: community (network), mascot, conscious gate, ads, nav buttons,
  profile picture, reels patches from that repo.
- Audit of included code: no network calls, no trackers/analytics, no device or
  advertising IDs, no Runtime.exec/loadLibrary/DexClassLoader. Clipboard is used
  only in GlassGarage copy/paste of a "build code" on explicit user action.
  Reflection: ActivityThread.currentApplication, View scroll offset, fragment
  getArguments, HushGram clash detection (Class.forName on HushGram classes only).
- Patch is default OFF in Morphe; enable "Liquid Glass navigation bar" manually.
  Verified upstream on Instagram 457.0.0.55.73; Piko compatibility target here
  is 456.0.0.53.78. Hooks use unobfuscated lifecycle names, but device testing
  is still required. Live blur costs battery/smoothness.
