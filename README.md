# myTVS Dashcam (custom Android client)

A working Android app for the Goke/Hisilicon dashcam (`G3518-FV` / `YDMY_DK`, AP `192.168.0.1`)
that the stock **myTVS DCam** app can't drive. Scope = only capabilities verified live on the unit.

## Why the stock app fails (and this one doesn't)
1. **Dynamic IP.** Stock app hardcodes `192.168.1.254` / `192.168.169.1`. This cam is `192.168.0.1`.
   → We read the DHCP gateway (`WifiBinder.cameraIp()`).
2. **Leading-`&` bug.** Stock app sends `getdirfilelist.cgi?&-dir=...`; this firmware rejects it
   (`-2222`). → Every query here omits the leading `&` (`CameraClient.cgi`).
3. **Network binding.** Cam Wi-Fi has no internet, so Android routes to cellular. → We
   `requestNetwork(WIFI without INTERNET)` + `bindProcessToNetwork()` so all sockets hit the cam.

## Features
- **Live** — RTSP `livestream/1` via Media3 ExoPlayer, with signal strength, a retry overlay when
  the stream drops, record start/stop, and emergency lock.
- **Files** — segments regrouped into the recordings they came from (see below), continuous
  playback of a whole recording, join-to-one-file, per-recording download and delete.
- **Saved** — everything on the phone: play, share, export to the gallery, delete.
- **Settings** — the params this firmware actually accepts, with plain-language descriptions;
  plus app preferences (auto-connect, clock correction, keep-awake, theme).
- **Status** — device info, animated card-usage ring, link quality, clock-drift warning, and a
  **self-test** that walks every endpoint the app depends on and names whichever one fails.
- **Danger zone** — format SD / factory reset, behind confirm dialogs.

Excluded (not supported on this unit): photo capture, GPS, cloud/remote, Novatek/Yizhi.

## The 60-second segment problem
The firmware closes every clip at exactly 60 s (`getfileinfo` reports `time="60000"`) and exposes
no way to change it — 38 candidate parameter names all answer `-2222`, and `getcamparam.cgi`
rejects every argument with `-5555`. So a 15-minute drive is 15 files on the card.

The app reassembles them instead, and does so **by default**:
- **Session grouping** (`Clip.toSessions()`) — segments whose start times are within 75 s belong to
  one continuous recording; a longer gap means the camera was stopped.
- **Save as one video** — the primary action on any recording. Segments are downloaded and remuxed
  into a single MP4 with `MediaExtractor` + `MediaMuxer`. Same encoder, same resolution, same frame
  rate, so the compressed samples are copied through: no re-encode, no quality loss. Turn off
  *Save recordings as one video* in Settings to keep the raw segments instead.
- **Quick preview** — a secondary action that streams the segments as an ExoPlayer playlist, for
  checking footage without downloading it.

Nothing here can make the camera write a longer file. If your unit's own screen has a
*Loop recording* / *Cyclic record* menu, the largest option there (usually 3 or 5 min) reduces the
segment count, but joining on the phone is what produces a file as long as the drive.

## Watching footage
Playback of anything saved to the phone happens in **your** video player, not in a cramped in-app
view: saving a recording ends with a *Play* action, and the Saved tab's play button fires
`ACTION_VIEW` through a `FileProvider` URI.

Streaming straight off the camera is the one exception, and has to be. The app binds its own socket
to the camera's Wi-Fi (`WifiBinder`) because that network has no internet, and other apps aren't
bound — hand an external player `http://192.168.0.1/…` and it will route the request to mobile data
and fail. So live view and quick preview stay in-app; everything you actually keep opens outside.

## Download speed
The camera's web server, not the radio, is the ceiling on a single connection, so transfers run
three at a time (`PARALLEL_DOWNLOADS`) with 256 KB buffers, and the size of a recording is measured
with parallel `getfileinfo` calls rather than one round trip per segment. Progress updates are
throttled to 250 ms — unthrottled, a 60 MB segment pushed hundreds of state updates a second and
the UI churn slowed the download it was reporting on. The transfer card shows live MB/s so a slow
link is visible rather than merely suspected.

## Navigation
Back moves through the app: out of an open day back to the day list, off any tab back to Live, and
only then out of the app.

## Reading `-2222`
The firmware returns HTTP 200 with `SvrFuncResult="-NNNN"` in the body, and the codes carry less
information than they appear to:
- `-5555` — the argument name is wrong or missing. Useful: it's how you tell a real parameter from an
  imagined one. `deletefile.cgi` accepts `-name` and nothing else.
- `-2222` — "didn't happen", for every reason there is. Busy, unsupported, locked, or a filename that
  was never on the card all answer identically. Nothing that matters is decided on this code alone;
  deletes are confirmed with `getfileinfo`, which returns real values for a file that exists.

Verified behaviours worth not re-learning: deleting works **during** an active recording and
recording continues, so nothing needs stopping first. Listing a directory is the opposite — it
answers `-2222` until recording stops, which is why the Files tab stops once on entry and restarts
once on exit.

## When the camera stops listening
After enough stop/start cycles this firmware locks up in a way that reads as healthy: it answers
`getdeviceattr` and `getsdstatus` normally, reports the card as fine, and returns `Success` to
`workmodecmd -cmd=start` — while `running` stays `false` and every file operation answers `-2222`.
Only a power cycle clears it.

The app treats `Success` as a claim rather than a fact: `resumeRecording()` re-checks the work state
and retries before reporting `CamError.Wedged`, which tells the user to power-cycle. A dashcam that
has quietly stopped recording is the one failure here that actually costs something.

## Error handling
Failures are typed (`CamError`) and phrased for a driver, not a log reader. The same firmware code
means different things by context — `-2222` is "unsupported parameter" on a settings read but
"not while recording" on a file listing — so call sites choose the message. Every request gets one
quiet retry, recoverable failures offer **Retry** in the snackbar, and a watchdog polls status and
rebinds the network when the link drops.

## Build
Open in Android Studio (Giraffe+), or:
```
# add a Gradle wrapper once (no wrapper jar is committed):
gradle wrapper --gradle-version 8.9
./gradlew assembleDebug
```
APK → `app/build/outputs/apk/debug/app-debug.apk`.

For a copy that's easy to sideload:
```
./gradlew exportDebugApk    # writes apk/MyTvsDashcam-debug.apk
```

## Use
1. Phone → join the camera Wi-Fi (`MYTVS_…`). Keep mobile data on; the app binds to Wi-Fi itself.
2. Grant Location permission (Android needs it to read Wi-Fi info).
3. Open app → it connects on its own, or tap **Connect to camera**.

## Reference
Full reverse-engineered API: `../mytvs_dashcam_api.md`.
