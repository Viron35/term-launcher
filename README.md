# term-launcher

Launcher Android testuale in stile terminale: le app sono righe di testo, non icone.

Compilazione (JDK 17 e Android SDK 36):

    ./gradlew testDebugUnitTest assembleDebug

Dati meteo: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0).

## Permessi facoltativi

Servono solo se attivi le funzioni corrispondenti:

- **Accesso alle notifiche**: numero accanto alle app, sezione "notifiche" e pannello. Le notifiche restano in memoria: non vengono salvate né inviate.
- **Accessibilità**: blocco dello schermo con doppio tocco. Il servizio non legge le schermate.
- **Widget**: per ogni app Android chiede conferma prima di mostrarne i widget nella home.
- **Posizione approssimativa**: meteo del luogo in cui ti trovi, richiesto a Open-Meteo.

## Aggiornamenti

Se attivi il controllo automatico, una volta al giorno il launcher chiede a GitHub il numero dell'ultima versione e, se è più nuova, mostra `[*]` accanto alle impostazioni. Non scarica né installa niente da solo.

## Release

La prima volta crea la chiave di firma (in `~/.term-launcher`, fuori dal repo) e conservane una copia:

    ./scripts/crea-chiave.sh

Poi, dopo aver aumentato `versionCode` e `versionName` in `app/build.gradle.kts`:

    ./gradlew testDebugUnitTest assembleRelease

L'APK firmato è `app/build/outputs/apk/release/app-release.apk`.

## Licenza

Distribuito sotto [GNU General Public License versione 3](LICENSE) (GPL-3.0).
