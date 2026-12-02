# Native Nuvio player integration — experimental

The goal is the original player, not a visual imitation. Keep Nuvio's full
runtime intact, including Hilt, Compose, Media3, mpv, subtitle rendering,
device preferences and the embedded Nuvio Engine. Use the existing packaged
Lampa UI as the catalog surface. This avoids copying hundreds of interdependent
Kotlin files into the older Lampa Gradle build.

## First increment

- Separate experimental preparation script and CI workflow; main Lampa/TorrServer build untouched.
- Pinned Nuvio source revision and existing Lampa web revision.
- Lampa as the Home route, using an origin-scoped WebView message bridge.
- Native playback request validation and original Screen.Player.createRoute.
- Existing Nuvio player screen, controllers and P2P engine are not rewritten.
- Movie handoff by verified v1 info-hash, with trackers from the selected magnet.
- Return to the retained WebView on exit or error; playback settings via native route.
- Direct HTTP(S) playback is accepted by the bridge, but not connected to every legacy Lampa plugin.
- Separate debug package; no replacement of the user's existing APK.

## Not yet implemented / not verified

- Compilation, device smoke test and pixel/remote-control parity.
- Exact series file index/filename mapping from Lampa: reject ambiguous torrent packs
  rather than silently play an incorrect episode. V2-only hashes are also rejected.
- Bidirectional timeline, resume migration, next episode/source selection and
  automatic retry between Lampa candidates. Original Nuvio codec fallback is
  retained but cross-catalog fallback is not wired.
- Original Nuvio autoplay ranking/settings mapped onto Lampa metadata and candidates.
- WebView focus and lifecycle on low-memory devices, HDR/Dolby Vision on supported
  hardware, subtitle/audio track switching, AFR, native buffer settings.
- Full Lampa navigation and browser/plugin compatibility, including ordinary
  Lampa playback actions bypassing CinemaHall. Existing web plugins that call
  TorrServer are not automatically compatible with this native preview.
- Upstream licensing, trademarks and distribution obligations must be audited
  before publishing derivative binaries. Retain upstream notices and sources.

## Acceptance checks

Use legally available test material (e.g. Big Buck Bunny) and device-local
samples, plus a controlled torrent with multiple episode files. Compare the
same source on upstream Nuvio and the preview: startup, D-pad focus, overlays,
seek, pause, audio/subtitles, engine switching, HDR/AFR, cache/cleanup and
return to the original Lampa card. No claim of one-to-one parity until those
checks pass. No installed external video player or TorrServer should be
required for the new native path.

## Increment 2

Native episode selection now reads the actual file list through the exact bundled Nuvio Engine v0.1.7 API. It accepts a unique SxxExxx or NxNN match, rejecting samples, multi-episode ranges, truncated paths and ambiguous matches. More filename conventions still need coverage. The upstream Nuvio progress save hook additionally mirrors per-card position to durable local storage and merges it back into Lampa on return/start. Original Nuvio resume still uses its own repository; migration of pre-existing Lampa timestamps, next-episode and cross-source retry remain open. Compile/device testing is required.

## Increment 3 — source selection

Lampa now sends a bounded, deduplicated snapshot (up to 12 sources) instead of just one hash. Native source panel is populated from that snapshot. The original StreamAutoPlaySelector applies first-stream / regex / addon preferences. An explicit automatic click uses FIRST_STREAM when the Nuvio preference is MANUAL; manual quality selections keep the first candidate in that quality group. For direct torrent preparation only, fallback is enabled by the existing Nuvio fallback setting, capped to six distinct attempts with the configured timeout; cancellation is propagated. This is not a claim that first-frame/decoder or mid-play fallback and next-episode catalog integration are complete. No new resolver or codec is introduced.
