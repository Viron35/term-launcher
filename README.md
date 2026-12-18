# term-launcher

Launcher Android testuale in stile terminale: le app sono righe di testo, non icone.

Compilazione (JDK 17 e Android SDK 36):

    ./gradlew testDebugUnitTest assembleDebug

Dati meteo: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0).

## Release

La prima volta crea la chiave di firma (in `~/.term-launcher`, fuori dal repo) e conservane una copia:

    ./scripts/crea-chiave.sh

Poi, dopo aver aumentato `versionCode` e `versionName` in `app/build.gradle.kts`:

    ./gradlew testDebugUnitTest assembleRelease

L'APK firmato è `app/build/outputs/apk/release/app-release.apk`.

## Licenza

Distribuito sotto [GNU General Public License versione 3](LICENSE) (GPL-3.0).
