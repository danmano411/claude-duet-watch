# Duet Watch

Sideloaded Wear OS app plus an Android companion that lets you talk to and read Claude Duet from a watch. The watch talks only to the phone over the Wearable Data Layer; the phone reads Duet's notifications and replies through them. Unofficial, not affiliated with Anthropic, Google or Samsung.

Modules: `shared` (protocol and model), `mobile` (phone companion), `wear` (watch app).

Build: `./gradlew assembleDebug testDebugUnitTest` (JDK 17).
