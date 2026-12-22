# Linee guida per le impostazioni

Regole da seguire ogni volta che si aggiunge, sposta o rinomina un'impostazione.
Vengono dalle linee guida Android ([AOSP](https://source.android.com/docs/core/settings/settings-guidelines),
[developer.android.com](https://developer.android.com/design/ui/mobile/guides/patterns/settings)),
adattate allo stile a righe di testo del launcher. Dove il launcher se ne discosta di proposito, è scritto.

## Struttura

- **Una pagina, un argomento.** Se il titolo di una pagina ha bisogno di una "e" o di una virgola
  ("meteo e ricerca", "sistema, file e aggiornamenti"), probabilmente sono due pagine.
- **Al massimo 10-15 righe per pagina.** Oltre, si sposta un gruppo in una pagina a sé.
  Sotto le 7 righe non servono intestazioni di gruppo.
- **Gruppi piccoli e con un'intestazione (`Head`)** quando le righe collegate sono 3 o più.
- **Un solo livello di profondità** finché basta: elenco delle pagine → pagina. Una sotto-pagina solo
  per un gruppo di almeno 4 impostazioni collegate.
- **Il nome della riga che apre una pagina è uguale al titolo della pagina** (oggi lo garantisce `Page.title`).
- **Ogni impostazione sta in un posto solo.** Se va cercata da due parti, la seconda è un rimando che porta
  alla prima (come "pannello notifiche" → gesti), mai una copia del controllo.
- **Le impostazioni che riguardano la stessa cosa stanno insieme.** Font, dimensione, spessore e spaziatura
  sono tutte "testo": non vanno divise tra due pagine.

## Ordine

- Nell'elenco delle pagine e dentro ogni pagina: prima ciò che si usa spesso, in fondo ciò che serve di rado
  (versione, file, ripristini).
- Un'impostazione da cui dipende il funzionamento del launcher (launcher predefinito, un permesso mancante)
  si mostra in cima finché non è a posto, non sepolta in "sistema".
- Un'impostazione che dipende da un'altra sta subito sotto di essa.

## Nomi e valori

- Nomi brevi e impersonali, la parola importante per prima: "barra di stato", non "voglio vedere la barra di stato".
- Niente verbi generici (imposta, gestisci, scegli, modifica, usa) e niente parole già presenti nel titolo
  della pagina o del gruppo.
- A destra il **valore attuale**, non una descrizione: "duckduckgo", "in alto", "sì".
  `...` solo per le righe che aprono un campo di testo, `›` per quelle che aprono una pagina o un elenco.
- Niente negazioni nei nomi ("non mostrare..."): si usa la forma positiva con valore sì/no.
- Una spiegazione serve solo se il nome non basta: va in un `Tip` sotto la riga o il gruppo, una o due frasi.

## Controlli

- **Due valori** (sì/no, in alto/in basso): il tocco alterna. Va bene.
- **Tre valori con un ordine ovvio** (sinistra/centro/destra): il tocco può ancora far girare i valori.
- **Più di tre valori, o valori senza un ordine ovvio** (font, motore di ricerca, posizione della ricerca,
  spessore, prefisso): il tocco apre un elenco con tutte le scelte e quella attuale segnata (`look.check`).
  Far girare cinque valori costringe a toccare alla cieca.
- **Numeri**: `Stepper` con − e +, e il valore visibile.
- **Valore personalizzato** (indirizzo, prefisso, colore): è l'ultima voce dell'elenco delle scelte, non una riga a parte.
- Le azioni frequenti stanno vicino a ciò che cambiano (pressione lunga nella home), non solo nelle impostazioni.

## Permessi e dipendenze

- Il permesso si chiede quando si accende la funzione che lo usa, mai in anticipo.
- La riga del permesso sta in cima alla sua pagina e mostra lo stato ("sì" / "no, imposta").
- Se una funzione dipende da un'impostazione di Android, si spiega perché e si porta alla pagina giusta
  di Android, compreso il caso delle "impostazioni con limitazioni" (Android 13+).
- Un'impostazione che non può funzionare si lascia visibile e toccabile, e il tocco spiega cosa manca.
  Si nasconde solo ciò che non esiste su quel telefono (per esempio una funzione che richiede Android 9).

## Valori predefiniti

- Quelli che sceglierebbe la maggior parte delle persone, a basso rischio e a basso consumo.
- Tutto ciò che usa la rete, i dati personali o un permesso parte spento (controllo aggiornamenti,
  posizione automatica, modalità privata).

## Azioni distruttive

- Ripristinare uno stile, importare una configurazione, cancellare una password: in fondo al loro gruppo
  e con una conferma che dica cosa si perde. Dove si può, si offre di esportare prima.
- Le azioni distruttive non si eseguono mai con un solo tocco su una riga che sembra un'impostazione.

## Eccezioni volute del launcher

- **Ricerca privata**: una volta attivata, la sua pagina si vede solo in modalità privata. Va contro la regola
  "ogni impostazione deve essere trovabile", ma è lo scopo della funzione.
- **Versione e aggiornamenti** stanno nelle impostazioni, anche se Android consiglia di tenere fuori la
  versione: il launcher si installa fuori dagli store e si aggiorna da qui.
- **Niente interruttori grafici**: lo stile è a righe di testo, quindi sì/no a destra fa da interruttore.

## Prima di chiudere una modifica alle impostazioni

- [ ] La pagina ha ancora al massimo 10-15 righe?
- [ ] La nuova riga sta nella pagina del suo argomento, e una sola volta?
- [ ] Il nome è breve, senza verbi generici, e a destra c'è il valore?
- [ ] Con più di tre scelte si apre un elenco?
- [ ] Il valore predefinito è quello prudente?
- [ ] Se è distruttiva, chiede conferma?
- [ ] README e schermate in `docs/img` sono ancora giusti?
