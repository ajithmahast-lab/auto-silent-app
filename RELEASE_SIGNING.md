# Release signing setup

The release workflow deliberately does **not** generate a signing key from the public repository name. Such a key and password would be reproducible by anyone and would allow forged APK updates.

Create one release keystore locally and keep it private. Reuse this exact keystore for every future release:

```bash
export STORE_PASS='choose-a-long-unique-password'
export KEY_PASS='choose-another-long-unique-password'
keytool -genkeypair -v \
  -keystore release.jks \
  -storepass "$STORE_PASS" -keypass "$KEY_PASS" \
  -alias autosilent-release \
  -keyalg RSA -keysize 3072 -validity 10000 \
  -dname "CN=Auto Silent 9to6, OU=Android, O=Auto Silent"
```

Add these GitHub repository Actions secrets:

- `ANDROID_RELEASE_KEYSTORE_BASE64`: Base64 encoding of the binary `release.jks` file (`base64 -w0 release.jks` on Linux).
- `ANDROID_RELEASE_STORE_PASSWORD`: keystore password.
- `ANDROID_RELEASE_KEY_ALIAS`: `autosilent-release`.
- `ANDROID_RELEASE_KEY_PASSWORD`: key password.

Never commit `release.jks`, its passwords, or a base64 copy to the repository. Back up the keystore securely: losing it prevents signing compatible updates.

The first release signed with this key cannot update an older APK installed from the previous debug-build workflow because Android requires the signing certificate to match. Uninstall that earlier debug build once, then install the first signed release. Subsequent releases will update in place.

Android still displays its package-installer confirmation. The app cannot silently install APK updates through ordinary third-party app APIs.
