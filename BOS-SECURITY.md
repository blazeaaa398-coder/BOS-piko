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
