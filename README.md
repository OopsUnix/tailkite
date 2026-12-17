# TailKite

[简体中文](./README_CN.md)

TailKite is an unofficial Android client for Tailscale. It connects to your tailnet through Android's VPN service and the Tailscale Go engine. The bundled build supports Android 8.0+ on ARM64 devices.

## Screenshots

![TailKite home screen showing the VPN, local network, direct route, and traffic chart](./docs/screenshots/home.png)

The home screen uses fictional network and traffic data.

## Features

- **Home** · Connect the VPN, inspect local and public IPs and STUN diagnostics, and monitor the selected peer's route, latency, packet loss, and traffic.
- **Mesh** · Find devices by status or role, identify subnet routers and exit nodes, and review pending devices.
- **Settings** · Sign in using the built-in browser, switch accounts, and choose a light, dark, or system theme. The interface supports English and Simplified Chinese.

Sign in via **Settings → Add Account**, then enable **Tailscale VPN** on **Home**. Device approval requires a Tailscale API access token or OAuth client credentials on the active account. Rejecting a pending device removes it from the tailnet.

## Build and install

Use JDK 17+ and Android SDK Platform 35 with Build Tools 35.0.0. The project uses the bundled `app/libs/libtailscale.aar`.

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

See the [implementation guide](./docs/IMPLEMENTATION_PLAN.md) for source entry points and native engine build steps, and the [UI guide](./DESIGN.md) for design conventions.

The [Android workflow](./.github/workflows/android.yml) builds APKs on GitHub Actions. Push a matching version tag such as `v1.0.0` to publish to GitHub Releases. See the [release signing setup](./docs/IMPLEMENTATION_PLAN.md#github-releases) for APKs that can update an existing installation.

## License

TailKite is licensed under [GPL-3.0](./LICENSE). See the [third-party licenses and notices](./THIRD_PARTY_LICENSES.md) for dependency licenses and trademark information.
