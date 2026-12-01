# Prince TV Remote

A minimal native Android remote for Android TV and Google TV using Android TV Remote Protocol v2 over the local Wi-Fi network.

## Features

- Discovers `_androidtvremote2._tcp.` services with Android `NsdManager`.
- Pairs through the six-character code shown by the TV.
- Uses a per-install RSA client certificate and TLS on pairing port 6467 and remote port 6466.
- Pins the TV certificate after successful pairing.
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

The TV must expose Android TV Remote Service v2. Discovery and pairing depend on the TV firmware and network configuration. A successful APK build does not replace testing against a physical TV.
