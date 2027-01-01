# ZIRULI call network and TURN setup

## What the Android client now supports

- Multiple TURN endpoints can be supplied in `TURN_URLS`, separated by commas or semicolons. The existing single `TURN_URL` property remains a fallback for compatibility.
- TURN URLs may use the provider's supported `turn:` or `turns:` URI, including TCP/TLS transport parameters such as `?transport=tcp`.
- TURN credentials are injected at build time through `TURN_USERNAME` and `TURN_PASSWORD`; do not commit real credentials to Git.
- `TURN_ONLY=true` forces relay candidates. Keep it false for normal operation so WebRTC can use direct ICE paths and fall back to TURN when needed.
- ICE candidate pool is pre-warmed to reduce setup delay.
- During an active call, the app monitors validated network changes, Wi-Fi/cellular/VPN transport, metered status and the Android-reported upstream/downstream bandwidth estimates. It surfaces a Persian status message when the network changes or appears constrained.

## Gradle properties

Put provider values in an untracked local `gradle.properties` or GitHub Actions secrets and pass them as Gradle properties:

```properties
TURN_URLS=turn:turn.example.net:3478?transport=udp,turn:turn.example.net:3478?transport=tcp,turns:turn.example.net:5349?transport=tcp
TURN_USERNAME=provider-issued-username
TURN_PASSWORD=provider-issued-secret
TURN_ONLY=false
```

For GitHub Actions, map repository secrets to Gradle project properties; never place TURN secrets in tracked workflow YAML or source files.

## Provider/service requirement

The app does not create or host a TURN server. A TURN provider must supply a reachable relay hostname, supported ports/transports and credentials. Use a provider that supports UDP plus TCP/TLS fallback and short-lived or rotatable credentials where possible. Do not use anonymous public TURN servers or credentials copied from public examples: they are unreliable and may expose relay capacity to abuse.

No TURN provider account, relay hostname or credentials were available in this repository session, so no live TURN service has been provisioned and restrictive-network call success is not yet verified.

## Validation still required

1. Configure a real TURN provider and inject credentials through untracked local properties or CI secrets.
2. Build the Android app and verify the Gradle values are embedded without exposing secrets in logs or artifacts.
3. Test two accounts on different networks: Wi-Fi to Wi-Fi, Wi-Fi to cellular, and at least one restrictive/mobile network.
4. Confirm ICE selects relay candidates when direct paths fail; test with `TURN_ONLY=true` as a diagnostic, then restore false for normal use.
5. Verify network changes during a call and Samsung background behavior on physical devices.

The network monitor reports Android capability/bandwidth estimates; it is not a packet-loss/jitter probe and does not guarantee that a TURN relay is reachable. FCM background incoming-call delivery is a separate remaining integration.
