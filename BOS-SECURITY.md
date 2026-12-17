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

## BOS 3.12.2: X Glass navigation bar (RLX audit)

- Ported only `NewX: Glass navigation bar` from RAMiK4/rlx-patches (GPL-3.0;
  the patch itself is Piko upstream code, RLX only flips defaults to ON).
  It enables X's own built-in glass bottom bar behind the
  `android_x_lite_glass_bottom_nav_enabled` feature switch: floating
  translucent blurred pill, compact height, raised bottom offset, lighter
  tint, keep-expanded toggle. Settings in BOS patches menu, Navigation.
- Audit of included code (patch 317 lines + extension 61 lines): no network,
  no trackers/analytics, no device/advertising IDs, no clipboard, no
  Runtime.exec/loadLibrary/DexClassLoader. Extension only reads two boolean
  settings. Nothing else from RLX was taken (no Yandex translate, downloaders,
  branding).
- Patch and toggle default ON. Do not combine with "Disable blur effects".
  Not device tested; hooks target X glass classes (com.x.ui.common.glass),
  mentioned X 12.50 helper variant in code.

## BOS 3.12.6: Bring back twitter fail-open on newer X

- X 12.48.1 no longer ships `res/layout/ocf_twitter_logo.xml`; the legacy
  "Bring back twitter" patch (old-patches target 12.19.1) opened it
  unconditionally and aborted the whole patching run with
  FileNotFoundException. All cosmetic steps (logo/toolbar tint, launcher
  background color, splash background, Japanese string replacements) now
  check `resourceFile(...).exists()` / nullable element lookup and skip
  whatever is absent. No network/trackers/data collection added; local
  resource edits only.

## BOS 3.12.7: X glass pill actually on
- Root cause of flat stock bar on X 12.48.1: privacy-defaults pass had set
  the in-app Glass navigation bar toggle defaultValue=false while the patch
  itself was default-on, so the feature switch stayed off.
- Toggle default restored true and setting key renamed to
  newx.navigation.glass_navigation_bar_v2 so a stored false from earlier
  builds cannot keep the bar flat after re-patching. Local UI only, no
  network/trackers/data collection added.
