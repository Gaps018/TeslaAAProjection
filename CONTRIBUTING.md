# Contributing to TeslaAAProjection

Thank you for your interest in improving **TeslaAAProjection**!

## Reporting Issues

When opening an issue, please include:
- App version (`versionName` shown in Settings / `app/build.gradle.kts`)
- Android device model and Android version
- Hub mode used (`Docker Hub`, `Cloudflare Worker`, `Node Relay`, or `Local DDNS`)
- Reproduction steps and redacted logs (never share tokens, domains, cookies, or IPs)

## Pull Request Workflow

1. Fork the repository and create a feature branch from `main`.
2. Keep changes focused and well-tested.
3. Run the verification suites before submitting a PR:

   **Docker Hub tests (Node.js):**
   ```bash
   node relay/docker-hub/test.js
   ```

   **Android unit tests:**
   ```bash
   ./gradlew testDebugUnitTest
   ```

   If you modify files inside `app/src/main/assets/web/`, sync them to the hub directory:
   ```bash
   bash relay/docker-hub/sync-assets.sh
   ```

## Privacy & Security Rules (Mandatory)

Never commit or upload:
- `local.properties` or any real tokens (`RELAY_TOKEN`, `CF_API_TOKEN`, `VIEWER_SECRET_PATH`)
- `.env` files (use `.env.example` or `local.properties.example` with `example.com` placeholders)
- Compiled `.apk` / `.aab` binaries containing embedded `BuildConfig` credentials
- TLS private keys or certificates (`.p12`, `.pem`, `.jks`, `.keystore`)

## Licensing

By contributing to this repository, you agree that your contributions will be licensed under the **GNU General Public License v3.0 (GPL-3.0)** and preserve existing copyright and attribution notices as specified in [LICENSE](LICENSE) and [NOTICE](NOTICE).
