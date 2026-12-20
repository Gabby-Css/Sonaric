# Signing key

The release APK is signed in CI from GitHub secrets. Keystore files never live in git.

Required repository secrets (Settings > Secrets and variables > Actions):

| Secret | Meaning |
| --- | --- |
| `SONARIC_KEYSTORE_B64` | `base64 -w0 sonaric-release.p12` |
| `SONARIC_KEYSTORE_PASSWORD` | keystore password |
| `SONARIC_KEY_ALIAS` | key alias (`sonaric`) |
| `SONARIC_KEY_PASSWORD` | key password (same as store for PKCS12) |

If the secrets are missing, the workflow makes a one-off key so the build still succeeds. Updates signed
with a different key cannot install over an older build, so keep the secrets set once and never change them.

Create a key:

```
keytool -genkeypair -v -storetype PKCS12 -keystore sonaric-release.p12 -alias sonaric \
  -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=Sonaric, O=Sonaric, C=GH"
```
