# term-launcher

Un launcher Android fatto di testo: le app sono righe, non icone. Nasce in stile terminale, ma cambia aspetto quanto vuoi.

<p align="center">
  <img src="docs/img/stile-terminale.png" width="24%" alt="Home in stile terminale">
  <img src="docs/img/stile-libro.png" width="24%" alt="Home in stile libro">
  <img src="docs/img/stile-poster.png" width="24%" alt="Home in stile poster">
  <img src="docs/img/stile-notte.png" width="24%" alt="Home in stile notte">
</p>

**[Scarica l'ultima versione](https://github.com/Viron35/term-launcher/releases/latest)** · Android 8 o successivo · gratuito e open source (GPL-3.0)

## Cosa fa

- **Home di solo testo**: ora, data, batteria, sveglia, meteo, ricerca, app e cartelle. Ogni riga si può spegnere e riordinare.
- **Widget testuali**: le azioni rapide delle app, come "Aggiungi promemoria", diventano righe della home. Puoi aggiungere anche un contatto da chiamare, una chat o un percorso, se l'app offre il collegamento.
- **Pagine web** nella home e nelle cartelle, accanto alle app.
- **Posizione libera**: ordine, spazio sopra e sotto, allineamento e distanza dal lato per ogni riga, oppure in fondo allo schermo.
- **Ricerca dove vuoi**: mentre scrivi, campo e risultati possono stare in alto, al centro o appena sopra la tastiera.
- **Modalità privata** (facoltativa): con una password o con il blocco del telefono la ricerca trova anche contatti, chat WhatsApp, eventi del calendario, file, azioni rapide e ricerche dentro le app. Si entra con un comando scritto nella ricerca e si esce con il lucchetto aperto nella home.
- **Tutte le app** con filtro, barra delle lettere e, se vuoi, un aspetto diverso dalla home.
- **Notifiche** (facoltative): numero accanto alle app e pannello nello stile del tema, per le app della home, per tutte o per quelle che scegli.
- **Gesti a scelta**: swipe nelle quattro direzioni, doppio tocco e pressione lunga aprono un'app, una sua azione rapida, una pagina web o una funzione del launcher, come il blocco dello schermo.
- Barra di stato nascondibile, sfondo del telefono (blocco e home) come il tema.
- **Esporta e importa** il tema o tutta la configurazione in JSON.

<table>
  <tr>
    <td width="25%"><img src="docs/img/elenco.png" alt="Elenco di tutte le app"></td>
    <td width="25%"><img src="docs/img/azioni.png" alt="Menu di un'app con le azioni rapide"></td>
    <td width="25%"><img src="docs/img/libera.png" alt="Home con le righe spostate"></td>
    <td width="25%"><img src="docs/img/posizione.png" alt="Pannello posizione e spazi"></td>
  </tr>
  <tr>
    <td align="center">Tutte le app</td>
    <td align="center">Azioni rapide di un'app</td>
    <td align="center">Righe spostate una a una</td>
    <td align="center">Posizione e spazi</td>
  </tr>
</table>

## Stili

Ogni stile cambia scritte, font, spazi e colori. Le modifiche che fai a uno stile restano anche se passi a un altro.

<table>
  <tr>
    <td width="25%"><img src="docs/img/stile-terminale.png" alt="Stile terminale"></td>
    <td width="25%"><img src="docs/img/stile-lista.png" alt="Stile lista"></td>
    <td width="25%"><img src="docs/img/stile-lista-chiara.png" alt="Stile lista chiara"></td>
    <td width="25%"><img src="docs/img/stile-libro.png" alt="Stile libro"></td>
  </tr>
  <tr>
    <td align="center"><b>terminale</b><br>prompt e percorsi</td>
    <td align="center"><b>lista</b><br>essenziale, scuro</td>
    <td align="center"><b>lista chiara</b><br>essenziale, chiaro</td>
    <td align="center"><b>libro</b><br>carta e caratteri con grazie</td>
  </tr>
  <tr>
    <td><img src="docs/img/stile-dattilo.png" alt="Stile dattilo"></td>
    <td><img src="docs/img/stile-poster.png" alt="Stile poster"></td>
    <td><img src="docs/img/stile-notte.png" alt="Stile notte"></td>
    <td></td>
  </tr>
  <tr>
    <td align="center"><b>dattilo</b><br>macchina da scrivere</td>
    <td align="center"><b>poster</b><br>grande e in grassetto</td>
    <td align="center"><b>notte</b><br>sottile e centrato</td>
    <td></td>
  </tr>
</table>

### Colori

Su qualsiasi stile puoi applicare una combinazione pronta (verde, ambra, bianco, solarized, dracula, gruvbox, carta) o scegliere testo, sfondo e accento con un codice `#RRGGBB`.

<table>
  <tr>
    <td width="25%"><img src="docs/img/colori-ambra.png" alt="Colori ambra"></td>
    <td width="25%"><img src="docs/img/colori-solarized.png" alt="Colori solarized"></td>
    <td width="25%"><img src="docs/img/colori-dracula.png" alt="Colori dracula"></td>
    <td width="25%"><img src="docs/img/colori-gruvbox.png" alt="Colori gruvbox"></td>
  </tr>
  <tr>
    <td align="center">ambra</td>
    <td align="center">solarized</td>
    <td align="center">dracula</td>
    <td align="center">gruvbox</td>
  </tr>
</table>

In impostazioni → testo cambi spessore, dimensione, spaziatura, allineamento, maiuscole e prefisso delle righe. Il font si sceglie da una pagina con tutti i font, ognuno scritto con sé stesso: toccandone uno lo provi nell'anteprima e lo usi solo dopo "applica". Puoi aggiungere i tuoi font (`.ttf` o `.otf`): restano nell'elenco e si possono eliminare.

## Installazione

1. Scarica l'APK dalla [pagina delle release](https://github.com/Viron35/term-launcher/releases/latest) e aprilo.
2. Consenti l'installazione da questa fonte. Sui Samsung può servire disattivare "Blocco automatico".
3. Alla prima apertura scegli term-launcher come launcher predefinito: senza, i widget e "Aggiungi a schermata Home" non funzionano.

## Come si usa

| Gesto | Cosa fa |
|---|---|
| Swipe verso l'alto | tutte le app |
| Swipe verso il basso | notifiche di Android |
| Swipe a destra | a scelta, per esempio il pannello notifiche del launcher |
| Swipe a sinistra | a scelta: la prima volta ti chiede cosa fare |
| Tocco su una riga | apre l'app, la cartella o la pagina |
| Pressione lunga su una riga | menu: azioni rapide, widget, cartelle, posizione, nome |
| Pressione lunga su uno spazio vuoto | impostazioni |
| Doppio tocco su uno spazio vuoto | a scelta, per esempio blocca lo schermo |

Swipe, doppio tocco e pressione lunga su uno spazio vuoto si cambiano in impostazioni → gesti.

### Modalità privata

Si attiva in impostazioni → ricerca privata, con una password del launcher oppure con impronta, volto o PIN del telefono. Da quel momento:

- per entrare scrivi `su` nella ricerca della home e conferma; il comando si può cambiare e non finisce mai nella ricerca web;
- in modalità privata i risultati sono raggruppati per fonte: app, contatti, calendario, file, azioni rapide, "cerca in un'app". Ogni fonte si accende a parte e si può riordinare;
- per uscire tocca il lucchetto aperto, scrivi `exit` oppure aspetta il ritorno automatico, allo spegnimento dello schermo o dopo qualche minuto senza usare il launcher;
- la pagina delle impostazioni compare solo in modalità privata, e dopo un riavvio si riparte sempre in modalità pubblica.

È un filtro di comodità, non una protezione: chi ha il telefono sbloccato può comunque aprire Contatti o i file. Il testo dei messaggi, gli SMS e le email non si possono cercare, perché Android non lo permette.

<p align="center"><img src="docs/img/impostazioni.png" width="25%" alt="Menu delle impostazioni"></p>

## Permessi e privacy

Nessuna pubblicità e nessun account. I permessi servono solo se attivi la funzione corrispondente:

- **Accesso alle notifiche**: numero accanto alle app, sezione "notifiche" e pannello. Le notifiche restano in memoria: non vengono salvate né inviate.
- **Accessibilità**: blocco dello schermo con un gesto (Android 9 o successivo). Il servizio non legge le schermate.
- **Posizione approssimativa**: meteo del luogo in cui ti trovi. In alternativa scrivi la città a mano.
- **Installazione di app**: solo per installare un aggiornamento quando tocchi `scarica la versione x.y.z`. Android chiede di autorizzarla la prima volta.
- **Contatti, telefono, calendario, accesso a tutti i file, impronta**: solo per la modalità privata, ciascuno quando accendi la fonte che lo usa. Non escono dal telefono. La password è salvata come hash e, come i comandi, non finisce nell'export.

Se Android blocca notifiche o accessibilità: informazioni app, menu ⋮, "Consenti impostazioni con limitazioni".

Il launcher si collega a Internet per due cose: il meteo, chiesto a Open-Meteo, e il controllo aggiornamenti, spento finché non lo attivi. Il controllo chiede a GitHub il numero dell'ultima versione una volta al giorno e, se è più nuova, mostra `[*]` accanto alle impostazioni. Scarica e installa un aggiornamento solo quando tocchi `scarica la versione x.y.z` in impostazioni → sistema: l'APK arriva dalla release su GitHub, si installa solo se ha la stessa firma di quello installato e dopo la tua conferma, e la configurazione resta com'è.

## Compilazione

Servono JDK 17 e Android SDK 36:

    ./gradlew testDebugUnitTest assembleDebug

### Release firmata

La prima volta crea la chiave di firma (in `~/.term-launcher`, fuori dal repo) e conservane una copia:

    ./scripts/crea-chiave.sh

Poi, dopo aver aumentato `versionCode` e `versionName` in `app/build.gradle.kts`:

    ./gradlew testDebugUnitTest assembleRelease

L'APK firmato è `app/build/outputs/apk/release/app-release.apk`.

## Licenza

Distribuito sotto [GNU General Public License versione 3](LICENSE) (GPL-3.0).

Dati meteo: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0).
