# BOS security changes (2026-12-17)

Applied from the Piko audit in the BOS fork. Host apps X/Instagram still track on their own.

- Import/Export login token: patch off by default, token export removed
  (no clipboard/plaintext-file export), export screen behind FLAG_SECURE.
  Import remains.
- GTranslateV2 (third-party proxy) deleted; legacy selection falls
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

## BOS 3.13.1: upstream crimera/piko v3.13.0

- Merged upstream v3.13.0 (Instagram 458.0.0.58.163, NewX
  12.48.1/12.49.0/12.50.0/12.53.0-prod.01, legacy Twitter 12.19.1)
  with all new patches included: Copy media comment, Disable feed
  auto-refresh, Hide follow button, More options, Open Reels on
  Following, NewX Hide profile Grok button, NewX Native text
  selection menu.
- Tracker audit of upstream diff: new hosts only first-party Meta
  (cdninstagram.com, fbcdn.net, instagram.com, i.instagram.com),
  docs and test example.invalid; no tracker/ads/unknown runtime
  host, no new permissions, no new native libraries.
- Copy media comment is default OFF (only new network code:
  user-invoked fetch of comment media URL without host allowlist).
  Recommended flags stays default OFF in its new upstream location.
  All previous BOS privacy defaults preserved (External downloader,
  Unlock developer options, translator/crash-logs/debug/external
  downloader/token/log patches off; Liquid Glass IG off, NewX glass
  on; GTranslateV2 third-party proxy stays deleted).
- Legacy Native translator (patch default OFF, in-app toggle off):
  Google only via https://translate.googleapis.com/translate_a/single
  (client=gtx, sl=auto, tl=<target>, dt=t, q=<text>), request only
  on user tap, no account/cookies/ad IDs, no fallback to third
  parties; FxTwitter provider removed from this translator. NewX
  Translator patch also default OFF with Google as default provider;
  other providers only if user explicitly selects/adds them.
- Honest limit: piko has no X tracker/analytics-removal patch;
  NewX Remove ads and Remove share tracking parameters are on by
  default, first-party X/Instagram collection remains.
- Not device tested.

## BOS 3.13.2: X glass fix (locked on), Disable trackers, translator defaults to Google

- Glass navigation bar: height search widened for X 12.53 variants
  (float/int literals, static fields with encoded initial value or
  stored in `<clinit>` from float/int/double/long constants, fields in
  holder classes outside the glass package that glass code reads, and
  the 62/56dp pair with int lerp in the tab-indicator lambda as a
  standalone sign). Every sub-step (feature switch, quality switches,
  height, bottom padding, Keep expanded, tint) is fail-soft: on
  failure it logs a warning and is skipped instead of failing the
  whole patch. Worst case the bar keeps its stock height.
- New patch `NewX: Disable trackers` (default ON, fail-soft):
  removes AD_ID / AdServices / install-referrer permissions, sets
  manifest meta-data turning Firebase Analytics/Crashlytics/
  Performance collection and Google ad/analytics storage off,
  removes ad-network app-id meta-data, disables known tracker SDK
  components (analytics/ads/measurement) and neutralises known SDK
  entry points by class name when present. FCM push,
  FirebaseInitProvider and Firebase Installations are deliberately
  kept so notifications keep working. This does not stop X's own
  servers from seeing the account, IP address and requests, and X's
  own first-party telemetry (scribe) is not removed.
- NewX translator defaults to Google: when the user invokes
  translation, post text + target language + IP go to
  translate.googleapis.com; no account or device ID is added.
  FxTwitter, DeepL, LibreTranslate and OpenAI-compatible providers
  are kept unchanged by owner instruction ("nothing is to be
  deleted"); they only run if the user explicitly selects/adds
  them. Patch, menu and inline toggles default ON; translation
  still only runs when the user invokes it.
- Glass navigation bar is locked on in code by owner instruction:
  in-app toggles removed, extension always reports enabled/expanded,
  build-time guard fails if defaults are changed, and the BOS
  bundle merge must ignore the patch and pass it through unchanged
  (present exactly once, default=true).
- Tracker audit of this change: no analytics/tracker SDK added, no
  ANDROID_ID/IMEI/advertising-ID/location/contacts access in patch or
  extension code. Remaining third-party hosts in the bundle are the
  pre-existing opt-in ones: api.fxtwitter.com (legacy TweetInfoAPI
  source label and optional translator provider), twitter-thread.com
  (legacy reader mode, default-off), raw.githubusercontent.com
  (legacy changelogs, default-off), plus user-configured translator
  provider endpoints only when explicitly selected.
  Instagram code and defaults unchanged.
- Not device tested yet: test patching X 12.53.0-prod.01 before
  installing.
