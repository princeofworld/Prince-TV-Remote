# Prince TV Remote

A native Android TV / Google TV remote using Android TV Remote Protocol v2 over the local Wi-Fi network. It is not yet a universal remote for every TV brand.

## Features

- Discovers `_androidtvremote2._tcp.` services with Android `NsdManager`.
- Provides a hotspot subnet scan fallback; an open port is shown as a candidate and is not treated as proof of protocol compatibility.
- Pairs through the six-character code shown by the TV.
- Uses a per-install RSA client certificate and TLS on pairing port 6467 and remote port 6466.
- Pins the TV certificate after successful pairing.
- Discovers Samsung Smart TVs through the local Tizen remote WebSocket API (8002 secure / 8001 legacy), with on-TV approval and a saved per-TV token.
- Supports LG webOS SSAP registration, TV approval, saved client keys, pointer-socket navigation and volume commands (3001 secure / 3000 legacy).
- Allows manual IP connection with an explicit platform choice for Android/Google TV, Samsung, LG webOS or Roku.
- Discovers Roku TVs through the Roku ECP device-info endpoint and supports D-pad, Select, Back, Home and volume commands when Roku network control is enabled.
- Sends D-pad Up, Down, Left, Right, OK, Back, Home, Volume Up and Volume Down key events.
- No TV-side app, ADB, cloud account or Internet service is needed; phone and TV must share the same local network.

## Build

Requires JDK 17, Android SDK platform 35 and Gradle 8.9.

```bash
gradle wrapper --gradle-version 8.9
./gradlew assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions runs the same build on pushes to `main` / `master` and uploads the debug APK as the `Prince-TV-Remote-debug` artifact.

## Pairing

1. Turn on the TV's Android TV Remote Service.
2. Connect the phone and TV to the same Wi-Fi network.
3. Open Prince TV Remote and tap the discovered TV.
4. Enter the six-character hexadecimal code shown on the TV.
5. Use the remote buttons after the secure session connects.

Some routers isolate wireless clients or block multicast. In that case, TV discovery may not work until client/AP isolation is disabled on the network.

## Compatibility

Implemented drivers: Android TV / Google TV Remote v2, Samsung Smart TV local remote, LG webOS SSAP and initial Roku ECP support. Android TV / Google TV Remote v2 is brand-independent and includes EVM-branded and Chinese-manufactured / white-label TVs only when their firmware actually provides Android TV Remote Service v2 on the local network. Samsung support requires a model/firmware that exposes its local remote WebSocket API and approval on the TV. Roku support requires ECP network control to be enabled. The app does not assume that every EVM or Chinese TV uses Android TV; models running a different OS or vendor-only protocol need a separate driver. The hotspot fallback only checks whether TCP port 6467 is reachable; it cannot identify the TV brand or prove that the service speaks Remote v2 until pairing succeeds.

Not implemented yet: Fire TV, Vizio SmartCast, VIDAA, Titan OS, Panasonic My Home Screen, Philips Saphi, and other vendor-specific remote protocols. Samsung, LG webOS and Roku drivers still require physical-device testing across model and firmware generations. These systems require separate discovery, authorization/pairing, and command drivers; they cannot be controlled by sending Android TV Remote v2 messages. A successful APK build does not replace testing against physical TVs.
