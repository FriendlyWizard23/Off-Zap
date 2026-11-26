# Third-party notices

Off-Zap itself is released under the [MIT License](../LICENSE). The APK also contains the
components below, each under its own license. The app lists these components under **About →
Open-source components**, where their license texts can be read in full. The texts are stored in
[`app/src/main/assets/licenses/`](../app/src/main/assets/licenses/).

| Component | Used for | License | License text |
|---|---|---|---|
| AndroidX and Jetpack Compose: Activity, Core, Lifecycle, Navigation, Paging, Room, SQLite, Material 3, Material icons | Screens, navigation, database layer, icons | Apache License 2.0 | `apache-2.0.txt` |
| Kotlin standard library, kotlinx.coroutines | Language runtime | Apache License 2.0 | `apache-2.0.txt` |
| AndroidX Media3 (ExoPlayer and UI), with Guava as a dependency | Video, voice message and audio playback | Apache License 2.0 | `apache-2.0.txt` |
| Coil (Compose, GIF and video modules), with Okio as a dependency | Images, GIFs, stickers and video thumbnails | Apache License 2.0 | `apache-2.0.txt` |
| libphonenumber | Matching phone numbers from the contacts file | Apache License 2.0 | `apache-2.0.txt` |
| Bouncy Castle (`bcprov`) | Decrypting Crypt15 backups (AES-256-GCM) | Bouncy Castle License (MIT) | `bouncycastle.txt` |
| SQLCipher for Android | Encrypted archive database | BSD 3-Clause License (Zetetic LLC) | `sqlcipher.txt` |
| SQLite | Database engine, part of SQLCipher | Public domain | None needed |
| `desugar_jdk_libs` | Date and time APIs on Android 6 and 7 | GNU GPL v2 with the Classpath Exception | `desugar_jdk_libs.txt` |

`off-zap.txt` in the same folder is Off-Zap's own MIT license.

## Notes

- **Transitive dependencies.** The table lists the direct dependencies and their main
  dependencies. Smaller transitive libraries, for example annotation libraries, carry their own
  licenses. To see the exact set that a build includes, run:

  ```sh
  ./gradlew :app:dependencies --configuration releaseRuntimeClasspath
  ```

- **SQLCipher's native library** bundles further native components, such as its cryptographic
  provider. See the [SQLCipher for Android](https://github.com/sqlcipher/sqlcipher-android)
  project for those components and their notices.
- **Compatibility with the MIT License.** The Apache 2.0, BSD 3-Clause and Bouncy Castle
  licenses are permissive. They allow distributing these components together with MIT code,
  provided their license texts and notices are kept. SQLite is in the public domain. The
  Classpath Exception of `desugar_jdk_libs` allows linking it with independent code under any
  license, so it does not change the license of Off-Zap's own code.
- **No code from format research.** The projects listed in [FORMAT_NOTES.md](FORMAT_NOTES.md)
  were used as references only. In particular, no code from the GPL-3.0 project
  `wa-crypt-tools` is included.
- **Test-only libraries**, such as JUnit and the SQLite JDBC driver used by unit tests, are not
  part of the APK.

## Adding a dependency

When you add a dependency that ships in the APK:

1. Check that its license is compatible with the MIT License.
2. Add it to the table above and to `COMPONENTS` in `ui/about/AboutScreen.kt`.
3. If its license text is not already included, add it to `app/src/main/assets/licenses/` and to
   `LicenseText.kt`.

## Trademarks

Off-Zap is an independent project. It is not affiliated with, endorsed by or sponsored by
WhatsApp LLC or Meta Platforms, Inc. "WhatsApp" is a trademark of WhatsApp LLC.
