# Kick integration — XtraPlus

Branch: `feat/kick-platform`. The Twitch implementation is untouched:
every pre-existing file keeps its original SHA-256 (see
`KICK_PROTECTED_HASHES.json`), except three generic integration points that
only *add* Kick entries (no Twitch logic changed):

- `app/src/main/java/.../ui/main/MainActivity.kt` — two `menu.add(...)` lines
  in `populateNavBarMenu` (TV side menu + mobile bottom bar).
- `app/src/main/res/navigation/nav_graph.xml` — six new destinations appended.
- `app/src/main/res/values/strings.xml` + `values-pt-rBR/strings.xml` — new
  `kick_*` strings appended.

Everything Kick lives in new files under `.../xtra/kick/` plus new
`res/layout/*kick*`, `res/drawable/kick_*` resources. No new dependency,
no package/signing change, no workflow change.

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

1. **In-player chat during playback**: the existing player's chat panel is
   the Twitch chat and was not modified. Kick chat is a full screen opened
   from the channel page (history + live guest feed + sending with a saved
   session). PiP/background playback continue outside it as the existing
   player dictates.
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
