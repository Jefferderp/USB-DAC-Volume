# USB DAC Volume

Remember a separate media volume for your USB DAC and gradually add gain above an adjustable volume threshold. On-demand monitoring stops the foreground service when you unplug the DAC.

**[Download the signed APK](https://github.com/Jefferderp/USB-DAC-Volume/releases/latest/download/USB-DAC-Volume.apk)** · [Release notes and checksums](https://github.com/Jefferderp/USB-DAC-Volume/releases/latest) · [GitHub Actions](https://github.com/Jefferderp/USB-DAC-Volume/actions/workflows/release.yml)

<img src="docs/dashboard.png" width="288" alt="Simulated dashboard with gain curve and USB volume control">

*Simulated USB playback. Start with your amplifier turned down.*

A small Android 13+ foreground utility for the standard Android media path. No third-party runtime dependencies, network access, audio capture, root or accessibility service. Android 13 provides the public media-route query needed to avoid treating a plugged-in DAC as a selected DAC.

## Try it while parked

1. Turn down the car stereo. Disable Poweramp's boost and other gain processors. Use a regular Android mixer playback path rather than an exclusive USB driver.
2. Open the app after upgrading. Tap **Start monitoring** if off. Allow notifications for Stop and tap-to-retry. **On-demand monitoring** is on by default. When Android asks about battery optimization, tap **Allow** to help the app start when a DAC connects. If you decline or already saw the old setup tip, tap the amber **Battery exemption off** warning below the app name to retry. If Android reports an exemption, no request is needed. If your phone misses USB broadcasts, switch off On-demand monitoring to keep the original persistent notification. Preferences stay local; the app never stores audio or listening history.
3. Select your USB DAC as media output. Play audio and use Android's normal media buttons. With the new defaults the effect is off through 7/15. At 8/15 the target is +0.60 dB and at 15/15 it is +9 dB. Drag the grip at the bend in the chart to 67% and verify the first boosted step changes to 11/15. Use ± for 1% adjustments. Move down again to check the return to zero. Compare on and off at a safe listening level. Reduce maximum gain if you hear distortion.
4. With the stereo turned down, test switching to Bluetooth or the phone speaker with the USB cable still attached. Check the display returns to 0 dB. Verify unplugging also removes gain. **Exclude USB headsets** defaults on and bypasses outputs Android identifies as TYPE_USB_HEADSET, including some car adapters. It cannot tell what is attached to a DAC’s analog output. Stop monitoring before switching to headphones.
5. Reboot and unlock once with the DAC plugged in, then without it. **Resume after reboot** defaults on and requires prior arming. Without a DAC, on-demand mode stays armed silently. Repeat after pressing Stop; monitoring must remain off. Check locked-screen attachment after Android has evicted the process, not after force-stop. Force-stop can suppress broadcasts until you launch the app again.

## Design and limits

Target gain in dB = peak × max(0, (100 × tick / maximum − start) / (100 − start)), rounded to millibels with a minimum of one millibel above the threshold. The ceiling is adjustable from +1 to +12 dB. The start percentage ranges from 0 to 99, leaving room to reach full gain. Settings take effect immediately and saved choices survive updates. Only the bottom slider opts into changing Android media volume. Other streams are not set. The foreground notification lets you stop monitoring. The app never acquires a wake lock or schedules alarms. Only Android can grant the requested battery exemption after user consent.

### USB media volume (1.3.0)

Start monitoring **before** connecting the adapter. Note the phone volume, then connect and select the DAC. The lower slider becomes available on a verified USB media route, including while paused. It starts at Android’s current level and does nothing automatically until you move it. Set it low for the first test. Unplug, check the original output and volume, then reconnect to check recall. Hardware keys are temporary; only the lower slider saves a preset. **Forget saved volume** cancels future recall without changing the current level.

One preset applies to **all** eligible USB outputs, including headphones unless excluded. Never assume a USB headset classification distinguishes car adapters from headphones. Android can limit volume. The service checks for normal mode, conflicting players, fixed volume and a matching single connected media route. Automatic changes skip mute. Android has no atomic per-route media-volume setter, so a simultaneous route change can race a write.

Android normally maintains per-device levels. If Android carries the last observed USB volume back to the same output, the service attempts to restore the previously observed media step. If Android already chose a different level, the destination changed, or the previous route is unknown, the service leaves Android in control. The return snapshot lives only in memory; starting with USB already selected, stopping monitoring, a process restart, suppressed volume events or delayed route changes may prevent restoration. No permanent non-USB volume is stored.

### Battery behavior

- On-demand mode stores the monitoring choice separately from the service. The manifest receiver checks Android audio outputs on USB attach and boot, allowing up to 3 seconds for delayed enumeration. No eligible USB output means no foreground service or recurring work. Android can keep a cached process. Ordinary analog headphone events cannot wake the app.
- A USB event is not permission to start a foreground service. If Android rejects startup and notifications are allowed, tap the retry notification to reopen the dashboard. If no event arrives there may be no notification: reopen the app or use persistent mode. Timed-out enumeration, OEM battery restrictions or missing accessory broadcasts can prevent automatic startup.
- Persistent mode keeps the audio device callback and notification while disconnected. Use it to observe the previous volume before the switch. A cold on-demand start after Android already selected USB cannot infer the previous volume and leaves restoration to Android. The dashboard uses events, not a timer.
- On an eligible USB connection, confirm the output list and allow 500 ms for route settling. If no active players are reported, wait for a playback callback. Media-volume broadcasts are optional hints for refreshing the previous level and paused dashboard; the service reads actual values from AudioManager. While paused, route and volume reflect the last event or dashboard resume. If a player is active, recheck the selected route and volume (typically every 150 ms on USB, more slowly while bypassed) because Android can switch routes and volume without changing connected ports. These checks do not wake a sleeping CPU.
- On the last eligible removal, release the effect and stop playback checks immediately. Allow a single 500 ms return-route recheck if necessary. After a short replug grace period, on-demand mode unregisters the remaining callbacks, removes the notification and stops the service without disarming. **Stop monitoring** or notification **Stop** also disables future starts.
- For a physical check, start monitoring with the DAC out, lock the phone and play through Bluetooth. Check for no periodic USB DAC Volume & Boost work in a system trace. Plug in the DAC, play, pause, resume, disconnect and reconnect without opening the dashboard. Compare idle CPU time and wake locks with `adb shell dumpsys batterystats moe.derp.daclift` over comparable screen-off intervals. Simulated tests count audio queries, not battery drain.

The service requires one USB media route confirmed by the connected output list, normal audio mode, active media and an adjustable stream. Unknown routes, competing non-media audio and effect failures cause bypass. USB devices and accessories are accepted. USB headsets require turning off exclusion. Android Auto projection is not necessarily USB audio.

Android's `getAudioDevicesForAttributes` predicts the standard media route. Apps can override routing and Android generally hides individual track device IDs. `LoudnessEnhancer(0)` uses the optional, deprecated global mix, not a hardware-bound USB effect. A route change may briefly precede detection. Absolute per-output isolation cannot be guaranteed. Some phones block this effect; exclusive USB, bit-perfect, offloaded or direct players may bypass it even when Android accepts the gain. The display shows the requested target, not measured sound pressure or effective gain. The platform effect may compress peaks. Do not rely on it for hearing protection.

## Build

JDK 17 or 21 and Android SDK 35. Set ANDROID_HOME, then run `./gradlew testDebugUnitTest lintDebug assembleDebug`. The debug build is in `app/build/outputs/apk/debug/`. For `./gradlew assembleRelease`, set DAC_LIFT_SIGNING to an absolute directory containing your own daclift.p12 (alias daclift) and a password file named `password` (same store and key password). Private signing files are intentionally excluded. A different signing key requires uninstalling the original APK before installation.

Tests use JUnit and Robolectric. Audio devices and native effects are simulated. The manual checks above require your phone, player and USB DAC.

## Verify a release

Download `USB-DAC-Volume.apk` and `SHA256SUMS.txt` from the same release. With Android SDK Build Tools on your PATH, run:

```sh
sha256sum -c SHA256SUMS.txt
apksigner verify --print-certs USB-DAC-Volume.apk
```

Expected signer SHA-256: `c4f1cb0fd235629337aeb53cf875048c22d80e582b5cc9c5588d205575bc8703`.

The **Release build** workflow runs tests and lint, then builds the release variant with `-PofflineSigning=true`. The workflow artifact is an unsigned intermediate, not an installer. The maintainer verifies the run and signs the APK outside GitHub with the original key before publishing it under the matching source tag. Install only the signed APK from Releases.
