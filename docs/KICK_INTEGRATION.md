# Kick integration — XtraPlus

Branch: `feat/kick-platform`. Twitch behaviour is untouched: every change in
a pre-existing file is either a new Kick entry or a branch guarded by
`KickPlaybackKey.isKick(...)` / a Kick key, and the default path is the same
code as before. Shared integration points (`git diff` against the user's
main):

- `ui/main/MainActivity.kt` — two `menu.add(...)` lines in
  `populateNavBarMenu` (TV side menu + mobile bottom bar).
- `ui/player/PlayerFragment.kt` — the chat panel creates the Kick chat
  fragment when the playback key is a Kick one; every Twitch chat branch is
  unchanged.
- `ui/player/ExoPlayerService.kt` — `createLoadControl`,
  `createLiveConfiguration` and `buildVodHlsMediaSource` read Kick settings
  only when `KickPlaybackKey.isKick(channelId)`; otherwise identical.
- `ui/settings/SettingsActivity.kt` + `res/xml/root_preferences.xml` +
  `res/navigation/settings_nav_graph.xml` — a "Kick" entry and the
  `KickSettingsFragment` screen (phone + TV column).
- `res/values/strings.xml`, `values-pt-rBR/strings.xml`, `values/arrays.xml`
  — new `kick_*` resources appended.
- `res/navigation/nav_graph.xml` — Kick destinations appended.
- `.github/workflows/build.yml` — SDK 37 setup only.

Everything Kick lives in new files under `.../xtra/kick/` plus new
`res/layout/*kick*`, `res/xml/kick_preferences.xml`, `res/drawable/kick_*`
resources. No new dependency, no package/signing change.

## How playback reuses the existing player

`MainActivity.startVideo(video, offset, qualities)` already has a generic
path used today for DVR direct-quality playback: a `Video` with `id == null`
plus a qualities JSON is played by `ExoPlayerService` directly from the
given HLS URLs. `kick/player/KickPlayer` resolves a fresh Kick playback URL,
parses the master playlist into the existing `VideoQuality` model
(`kick/player/KickHls`, names from the playlist's own `VIDEO` attribute:
`chunked`, `720p60`, …) and calls that path. Result: the same
`ExoPlayerFragment`, controls, quality dialog, fullscreen, PiP,
background-service playback and Android TV behaviour as Twitch — with
`channelId = "kick:<id>:<chatroomId>:<slug>"` (`KickPlaybackKey`, survives
saved-state restore) and no Twitch login/token involved. The player's chat panel
opens the Kick live chat for that key instead of the Twitch chat fragment.

## Kick endpoints used (all probed live, 2026-12-17)

| Feature | Endpoint | Auth |
|---|---|---|
| Live home | `GET api.kick.com/private/v1/livestreams[?cursor=]` (20/page, `data.next_cursor`) | none |
| Categories | `GET api.kick.com/private/v1/categories[?cursor=]`; fallback `GET kick.com/api/v1/categories/top` | none |
| Channel + playback + chatroom id | `GET kick.com/api/v2/channels/{slug}` (followers may be a string) | none |
| Channel live state fallback | `GET kick.com/api/v2/channels/{slug}/livestream` | none |
| Playback | signed IVS master `playback_url` from the channel payload (plays without an Origin header; never logged/persisted) | signed URL |
| Chat history | `GET kick.com/api/v2/channels/{numericId}/messages` (`data.messages`, newest first) | none |
| Chat live | Centrifugo guest feed: `POST web.kick.com/api/v1/realtime/channels/{id}/chat/connection` → `wss://realtime.<region>.platform.kick.com/connection/websocket`; `POST …/realtime/auth/connection` → guest JWT; subscribe `chatrooms.<chatroomId>.v2`; `Origin: https://kick.com` required; `{}` ping/pong; reconnect with backoff + token refresh | guest token |
| Send message | `POST kick.com/api/v2/messages/send/{chatroomId}` `{"content","type":"message","message_ref":…}` with `Authorization: Bearer <own session_token>` + `x-app-platform: web` | user's own Kick web session (device prefs only, `kick_session` file) |

Emotes: `[emote:<id>:<name>]` inline → `https://files.kick.com/emotes/<id>/fullsize`.

## Known limitations (by design or by Kick's API)

1. **In-player chat during playback**: the player's chat panel now embeds
   the Kick live chat (history + live guest feed + sending with a saved
   session) for Kick playbacks; the Twitch chat fragment is unchanged for
   Twitch playbacks. The standalone Kick chat screen still exists too.
   PiP/background playback continue outside it as the existing player
   dictates.
2. **Multistream**: the Twitch multistream resolves tiles through the
   Twitch player repository, which was not modified. Kick tiles are not
   mixed into it yet; `KickPlayer`/`KickHls` are the adapter a future
   additive tile would use.
3. **Channel search**: Kick has no public channel-search JSON endpoint
   (many candidates probed; all 404/400). Search = exact slug lookup
   (works offline too) + match over live catalogue pages.
4. **Category streams**: the livestreams listing has no category filter
   (probed: params ignored), so category pages walk viewer-ordered pages
   and filter by slug, bounded to 15 pages.
5. **Category search**: no server filter either — the field filters loaded
   pages and pulls more pages while a query is active.
6. **Sending chat** needs the viewer's own Kick web session token
   (pasted once on-device from the chat screen). The undocumented mobile
   password login (anti-bot token flow) was deliberately not implemented,
   as was the official OAuth2 API (needs a developer `client_secret`,
   which must never ship in an APK). Plain `type:"message"` sends follow
   the website API shape; replies (`type:"reply"`) are not sent by this app.
7. **Proxies**: Kick uses its own plain OkHttp client (no BODY logging —
   responses contain signed playback URLs; a non-browser UA is required
   by Kick). Twitch stream-proxy settings apply to Twitch only and are
   not shared with Kick.
8. **Cast**: the existing Cast resolver is Twitch-specific and unchanged;
   Kick broadcasts are not cast from this build.

## Build (GitHub Actions)

Unchanged workflow: push `feat/kick-platform`, open the
`Android` workflow run for that branch, and download the
`app-release` artifact (`./gradlew assembleRelease` inside the workflow).
No new secrets are required.

## Follows + chat entry points (update)

- **Follow**: the channel page has a Follow/Following toggle backed by
  `kick/follow/KickFollowStore.kt` (private prefs file `kick_follows`,
  separate from Twitch follows, which are untouched). Followed channels
  appear as a strip at the top of the Kick home streams area (live ones
  first, with viewer counts) and on the Kick follows screen
  (`KickFollowedFragment`: live first, Watch button when live, Unfollow).
  The Twitch FollowPager remains Twitch-only by design.
- **Chat access**: besides the channel page, every Kick stream card has a
  chat button that resolves the channel and opens the independent Kick
  chat. The chat client now completes its session lifecycle on
  subscribe-refusal/error/disconnect frames and reconnects fresh; a
  history failure shows a system line instead of a silent empty chat and
  retries history once live connects. Live protocol verified end-to-end
  against kick.com on 2026-12-18 (connect → subscribe → ChatMessageEvent).

## Kick playback settings (buffer / latency)

Settings → Kick → Kick playback settings (`kick_preferences.xml`,
`KickSettingsFragment`). Stored in their OWN prefs file `kick_playback`
(`kick/playback/KickPlaybackPrefs.kt`), never in the Twitch preferences.
Applied only while the playback is a Kick one, when the stream starts.

| Setting | Real Media3 parameter |
|---|---|
| Minimum buffer | `DefaultLoadControl.Builder.setBufferDurationsMs(minBufferMs, …)` |
| Maximum buffer | `setBufferDurationsMs(…, maxBufferMs, …)` |
| Buffer to start | `setBufferDurationsMs(…, bufferForPlaybackMs, …)` |
| Buffer after a stall | `setBufferDurationsMs(…, bufferForPlaybackAfterRebufferMs)` |
| Delay behind live | `MediaItem.LiveConfiguration.setTargetOffsetMs` (HLS live only) |
| Recovery after errors | `DefaultLoadErrorHandlingPolicy(minLoadableRetryCount)` on the HLS source |

Profiles (low latency / balanced / stability) are shortcuts that write those
values; "Custom" unlocks the sliders. The HLS live window of Kick's playlist
is the real limit of the delay: the player never promises a fixed latency,
it stays as close to the requested offset as the playlist segments allow.
"Automatic" leaves the player default. The settings apply to the Media3
(ExoPlayer) player, the app's default; the old Android MediaPlayer has no
buffer API.
