# Virtual remote (touchscreen Smart TVs)

Floating touch remote for the Smart TV interface, inspired by the behaviour of
SmartTwitchTV (independent implementation, no code copied; that project is
GPL-3.0).

## Behaviour

- Hidden until the screen is touched; it sits in the bottom right corner.
- Only touchscreen events show it: mouse, keyboard, D-pad and the physical
  remote never do (`InputDevice.SOURCE_TOUCHSCREEN` / finger tool type only).
- Fades in when touched, fades out after 4 s without interaction (moves count
  too, at most one reset per second); it never hides while a button is held.
- The overlay never consumes a touch it does not own: the first tap still
  reaches the interface under the remote, and touches outside the panel keep
  flowing normally. Only the panel itself (buttons and its background) catches
  touches.
- Buttons: up, down, left, right (with hold-to-repeat), OK and Back. They
  dispatch the same `KeyEvent`s to the window a physical remote sends
  (`decorView.dispatchKeyEvent`, with the platform focus-search fallback);
  Back uses the activity's `OnBackPressedDispatcher`. There is no second
  navigation system.

## Where it lives

- `ui/view/VirtualRemoteOverlay.kt` - the overlay plus the `VirtualRemote`
  installer (activity lifecycle callback).
- Installed from `XtraApp.onCreate` only when `TvUi.isTv(this)`: the mobile
  interface never gets it.
- `res/layout/view_virtual_remote.xml`, `res/drawable/virtual_remote_*`,
  `res/drawable/remote_arrow_*`.

## Settings (TV interface settings screen)

| Key | Default | Meaning |
|---|---|---|
| `virtual_remote_enabled` | on | show the remote on touch |
| `virtual_remote_opacity` | 80 % | panel opacity |
| `virtual_remote_timeout` | 4 s | delay before hiding |

Position is fixed to the bottom right corner.
