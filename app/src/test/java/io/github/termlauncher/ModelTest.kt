package io.github.termlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelTest {
    private val base = Config().place("a", null).place("b", "social").place("c", "social")

    @Test fun `place sposta senza duplicare`() {
        val c = base.place("a", "social")
        assertEquals(listOf(HomeEntry(folder = "social", apps = listOf("b", "c", "a"))), c.home)
    }

    @Test fun `le app si spostano nel proprio livello e non escono dai bordi`() {
        assertEquals(listOf("c", "b"), base.moveApp("c", -1).home[1].apps)
        assertEquals(base, base.moveApp("a", -1))
        assertEquals("social", base.moveApp("a", 1).home[0].folder)
    }

    @Test fun `eliminare una cartella conserva le app`() {
        assertEquals(listOf("a", "b", "c"), base.dissolveFolder("social").home.map { it.app })
    }

    @Test fun `rinominare una cartella non crea doppioni`() {
        val c = base.place("d", "lavoro")
        assertEquals(c, c.renameFolder("lavoro", "social"))
        assertEquals("ufficio", c.renameFolder("lavoro", "ufficio").home.last().folder)
    }

    @Test fun `esportazione e importazione completa`() {
        val c = base.copy(theme = Theme(text = "#FFB000", prefix = "> "), bottom = true)
        assertEquals(c, importInto(Config(), json.encodeToString(ExportFile.serializer(), ExportFile(config = c))))
    }

    @Test fun `importare un tema non tocca il resto`() {
        val t = Theme(text = "#FFB000")
        assertEquals(base.copy(theme = t), importInto(base, json.encodeToString(ExportFile.serializer(), ExportFile(theme = t))))
    }

    @Test fun `file non validi rifiutati e valori assurdi corretti`() {
        assertNull(importInto(base, "ciao"))
        assertNull(importInto(base, "{}"))
        val c = importInto(base, """{"theme":{"text":"rosso","size":900,"align":"BOH"},"nuovo":1}""")!!
        assertEquals(Theme(size = 40), c.theme)
    }

    @Test fun `font di sistema accettato e font sconosciuto scartato`() {
        assertEquals("system", Theme(font = "system").sanitized().font)
        assertEquals("monospace", Theme(font = "boh").sanitized().font)
    }

    @Test fun `cambiare stile conserva le modifiche`() {
        val mine = base.copy(theme = Theme(size = 16, spacing = 0))
        val list = mine.applyStyle("lista")
        assertEquals(Deco.PLAIN, list.theme.deco)
        assertEquals(mine.theme, list.applyStyle("terminale").theme)
        assertEquals(mine, mine.applyStyle("boh"))
        assertEquals(Theme(), mine.resetStyle().theme)
        assertEquals(base.home, list.home)
    }

    @Test fun `gli stili sono validi e le vecchie configurazioni restano terminale`() {
        STYLES.forEach { assertEquals(it, it.sanitized()) }
        assertEquals(STYLES.size, STYLES.map { it.style }.toSet().size)
        assertEquals(Theme(size = 16), decodeConfig("""{"theme":{"size":16}}""").theme)
    }

    @Test fun `righe e conteggi delle notifiche`() {
        val lines = listOf(NoteLine(1, "giulio", "ciao\n  come va"), NoteLine(2, "tu", "bene", mine = true), NoteLine(3, "", "solo testo"))
        assertEquals(listOf("giulio:" to "ciao come va", "tu:" to "bene", "" to "solo testo"), lines.map { it.head to it.body })
        assertEquals("solo titolo", NoteLine(1, "solo titolo", " ").head)
        assertEquals(listOf(true, false), listOf(NoteLine(1, " ", "\n").isEmpty, lines[0].isEmpty))
        assertEquals(2, noteCount(lines))
        assertEquals(1, noteCount(lines.filter { it.mine }))
        assertEquals(" [2]", badge(2))
        assertEquals("", badge(0))
    }

    @Test fun `gruppi di notifiche dal più recente`() {
        val items = listOf("mail" to 5L, "chat" to 9L, "mail" to 1L, "chat" to 2L)
        assertEquals(listOf("chat" to listOf(2L, 9L), "mail" to listOf(1L, 5L)), groupRecent(items, { it.first }, { it.second }).map { g -> g.first to g.second.map { it.second } })
    }

    @Test fun `le nuove opzioni sono spente per chi aggiorna`() {
        val c = decodeConfig("{}")
        assertEquals(List(6) { false }, listOf(c.lockWallpaper, c.notifCount, c.notifSection, c.listCount, c.updateCheck, c.hideStatusBar))
        assertNull(c.list)
    }

    @Test fun `le righe in fondo si ordinano solo fra loro`() {
        val c = Config().place("a", null).place("b", null).place("c", null).place("d", null)
            .editEntry("b") { it.copy(end = true) }.editEntry("d") { it.copy(end = true) }
        fun order(x: Config) = x.home.partition { !it.end }.toList().map { g -> g.map { it.app } }
        assertEquals(listOf(listOf("a", "c"), listOf("b", "d")), order(c))
        assertEquals(listOf(listOf("c", "a"), listOf("b", "d")), order(c.moveEntry("a", 1)))
        assertEquals(listOf(listOf("a", "c"), listOf("d", "b")), order(c.moveEntry("d", -1)))
        assertEquals(c, c.moveEntry("c", 1))
        assertEquals(c, c.moveEntry("boh", 1))
    }

    @Test fun `righe non valide, doppie o con misure assurde`() {
        val link = HomeEntry(link = "https://a.it", name = "a")
        val c = Config(home = listOf(link, link, HomeEntry(), HomeEntry(app = "x", link = "https://b.it"), HomeEntry(link = "javascript:alert(1)"), HomeEntry(app = "y", gap = -5, below = 9999, shift = 9999)))
        assertEquals(listOf(link, HomeEntry(app = "y", gap = 0, below = MAX_GAP, shift = MAX_SHIFT)), c.sanitized().home)
        assertEquals(c.sanitized(), c.sanitized().addEntry(link))
    }

    @Test fun `link e azioni rapide nelle cartelle`() {
        val link = HomeEntry(link = "https://a.it", name = "a")
        val pin = HomeEntry(pin = Pin("p", "nuovo", 0), name = "Aggiungi")
        val c = base.addEntry(link.copy(gap = 8, below = 8, end = true)).addEntry(pin).place(link.id, "social").place(pin.id, "social")
        assertEquals(listOf(null, "social"), c.home.map { it.folder })
        assertEquals(listOf("b", "c", link.id, pin.id), c.home[1].apps)
        assertEquals(listOf(link, pin), c.home[1].extra)
        assertEquals(c, c.addEntry(link))
        assertEquals(c, c.sanitized())
        assertEquals(c, importInto(Config(), json.encodeToString(ExportFile.serializer(), ExportFile(config = c))))
        assertEquals("b", c.editEntry(link.id) { it.copy(name = "b") }.entry(link.id)?.name)
        assertEquals(listOf("b", link.id, "c", pin.id), c.moveApp(link.id, -1).home[1].apps)
        assertEquals(link, c.place(link.id, null).home.last())
        assertEquals(listOf(pin), c.place(link.id, "altro").home[1].extra)
        assertEquals(listOf(link), c.place(link.id, "altro").home[2].extra)
        assertEquals(listOf("a", "b", "c", link.id, pin.id), c.dissolveFolder("social").home.map { it.id })
        val gone = c.removeFromHome(link.id)
        assertEquals(listOf(pin) to listOf("b", "c", pin.id), gone.home[1].extra to gone.home[1].apps)
        assertEquals(listOf("b"), HomeEntry(folder = "f", apps = listOf("b", "link:x"), extra = listOf(HomeEntry(link = "x"))).sanitized().apps)
    }

    @Test fun `indirizzi web`() {
        assertEquals("https://esempio.it/a?b=c", webAddress(" esempio.it/a?b=c "))
        assertEquals("http://esempio.it", webAddress("http://esempio.it"))
        listOf("", "https://", "file:///etc", "intent://x", "due parole").forEach { assertNull(it, webAddress(it)) }
        assertEquals("esempio.it", hostOf("https://www.esempio.it/a?b=c"))
    }

    @Test fun `elenco con aspetto separato`() {
        val c = Config(theme = Theme(size = 20), notifCount = true)
        assertEquals(c.theme, c.listTheme)
        assertEquals(true, c.listCount)
        val own = c.copy(list = ListStyle(c.theme).copy(size = 99), notifCountList = false).sanitized()
        assertEquals(40, own.listTheme.size)
        assertEquals(20, own.theme.size)
        assertEquals(false, own.listCount)
        assertEquals(c.theme.text, own.listTheme.text)
    }

    @Test fun `versioni nuove`() {
        listOf("v0.3.1", "0.10.0", "v1.0").forEach { assertEquals(it, true, isNewer(it, "0.3.0")) }
        listOf("v0.3.0", "v0.2.9", "0.3", "boh", "v1.0-beta", "").forEach { assertEquals(it, false, isNewer(it, "0.3.0")) }
        assertEquals(Release("v0.3.0", null), parseRelease("""{"tag_name":"v0.3.0","id":1}"""))
    }

    @Test fun `la release indica il suo APK`() {
        val body = """{"tag_name":"v0.3.5","assets":[
            {"name":"note.txt","browser_download_url":"https://github.com/x/note.txt"},
            {"name":"term-launcher-0.3.5.apk","browser_download_url":"https://github.com/x/term-launcher-0.3.5.apk","size":1}
        ]}"""
        assertEquals(Release("v0.3.5", "https://github.com/x/term-launcher-0.3.5.apk"), parseRelease(body))
        assertNull(parseRelease("""{"tag_name":"v1","assets":[{"name":"a.apk","browser_download_url":"http://x/a.apk"}]}""").apk)
    }

    @Test fun `nella cache resta solo l'APK della versione da installare`() {
        val names = listOf("term-launcher-0.3.4.apk", "term-launcher-0.3.5.apk", "term-launcher-0.3.5.apk.part")
        assertEquals(listOf("term-launcher-0.3.4.apk", "term-launcher-0.3.5.apk.part"), staleUpdates(names, "v0.3.5"))
        assertEquals(names, staleUpdates(names, null))
    }

    @Test fun `dimensione di ora e data`() {
        val t = Theme(size = 20, bigClock = true)
        assertEquals(listOf(48, 20), listOf(t.timeSp, t.dateSp))
        assertEquals(20, t.copy(bigClock = false).timeSp)
        val own = t.copy(timeSize = 999, dateSize = 3).sanitized()
        assertEquals(listOf(120, 10), listOf(own.timeSp, own.dateSp))
    }

    @Test fun `i blocchi mancanti vengono ripristinati`() {
        val c = Config(blocks = listOf(Block(BlockType.APPS))).sanitized()
        assertEquals(BlockType.APPS, c.blocks.first().type)
        assertEquals(BlockType.entries.toSet(), c.blocks.map { it.type }.toSet())
    }

    @Test fun `ricerca ordinata e senza accenti`() {
        val apps = listOf("Wikipedia", "Google Keep", "Keep", "Perché")
        assertEquals(listOf("Keep", "Google Keep"), search(apps, "kee") { it })
        assertEquals(listOf("Perché"), search(apps, "perche") { it })
        assertEquals('P', indexLetter("però"))
        assertEquals('#', indexLetter("1Password"))
    }

    @Test fun `meteo in una riga`() {
        val body = """{"current":{"time":"x","temperature_2m":13.6,"weather_code":3},
            "daily":{"temperature_2m_max":[16.2],"temperature_2m_min":[8.9],"precipitation_probability_max":[40]}}"""
        assertEquals("Roma 14° coperto ↑16 ↓9 pioggia\u00A040%", parseForecast(body, City("Roma", 41.9, 12.5), 0).line())
        assertEquals(emptyList<GeoResult>(), parseCities("""{"generationtime_ms":0.5}"""))
    }

    @Test fun `le app con notifiche seguono la home, cartelle comprese`() {
        val c = Config().place("com.a/.Main#0", null).place("com.b/.Main#10", "social").addEntry(HomeEntry(link = "https://a.it", name = "a")).place("link:https://a.it", "social")
        assertEquals(NotifApps.HOME, c.notifApps)
        assertEquals(setOf("com.a#0", "com.b#10"), c.notifAllowed)
        assertEquals(setOf("com.b#10"), c.removeFromHome("com.a/.Main#0").notifAllowed)
        assertNull(c.showNotifApps(NotifApps.ALL).notifAllowed)
    }

    @Test fun `la scelta a mano parte dalla home e resta salvata`() {
        val c = Config().place("com.a/.Main#0", null).showNotifApps(NotifApps.PICKED)
        assertEquals(setOf("com.a#0"), c.notifAllowed)
        val own = c.toggleNotifApp("com.a#0").toggleNotifApp("com.c#0")
        assertEquals(setOf("com.c#0"), own.showNotifApps(NotifApps.ALL).showNotifApps(NotifApps.PICKED).notifAllowed)
        val none = c.toggleNotifApp("com.a#0").showNotifApps(NotifApps.HOME).showNotifApps(NotifApps.PICKED)
        assertEquals(emptySet<String>(), none.notifAllowed)
        assertEquals(emptySet<String>(), c.uninstalled("com.a/.Main#0").notifAllowed)
        assertEquals(own, importInto(Config(), json.encodeToString(ExportFile.serializer(), ExportFile(config = own))))
        assertEquals(own, decodeConfig(json.encodeToString(Config.serializer(), own)))
    }

    @Test fun `chi usava già le notifiche continua a vederle tutte`() {
        assertEquals(NotifApps.ALL, decodeConfig("""{"notifPanel":true}""").notifApps)
        assertEquals(NotifApps.ALL, importInto(Config(), """{"config":{"notifCount":true}}""")!!.notifApps)
        assertEquals(NotifApps.HOME, decodeConfig("""{"notifPanel":false}""").notifApps)
        assertEquals(NotifApps.HOME, decodeConfig(json.encodeToString(Config.serializer(), Config(notifCount = true))).notifApps)
    }

    @Test fun `il nome lungo sostituisce quello breve solo se è troncato`() {
        assertEquals("Mario Rossi (Chiama)", shortcutName("Mario Rossi…", "Mario Rossi (Chiama)", "id"))
        assertEquals("Mario", shortcutName("Mario", "Mario Rossi", "id"))
        assertEquals("Mario…", shortcutName("Mario…", null, "id"))
        assertEquals("id", shortcutName(" ", "", "id"))
    }

    @Test fun `posizione del campo di ricerca nello spazio sopra la tastiera`() {
        fun top(p: SearchPlace, shift: Int = 0, free: Int = 500, results: Int = 100) = searchTop(p, shift, free, 40, results, 120)
        assertEquals(listOf(0, 138, 230, 360), listOf(SearchPlace.TOP, SearchPlace.UPPER, SearchPlace.CENTER, SearchPlace.KEYBOARD).map { top(it) })
        assertEquals(214, top(SearchPlace.CENTER, -16))
        // Non salta quando cambiano i risultati e non esce mai dallo spazio libero.
        assertEquals(230, top(SearchPlace.CENTER, results = 400))
        assertEquals(340, top(SearchPlace.CENTER, 240))
        assertEquals(0, top(SearchPlace.CENTER, -240))
        assertEquals(0, top(SearchPlace.CENTER, free = 100))
        assertEquals(0, top(SearchPlace.KEYBOARD, results = 460))
    }

    @Test fun `le scelte della ricerca si esportano e quelle fuori limite si correggono`() {
        val c = Config(searchPlace = SearchPlace.CENTER, searchShift = -24, webAbove = true)
        assertEquals(c, importInto(Config(), json.encodeToString(ExportFile.serializer(), ExportFile(config = c))))
        assertEquals(c, c.applyStyle("libro").applyStyle("terminale").copy(themes = emptyMap()))
        assertEquals(0, decodeConfig("""{"searchPlace":"TOP","searchShift":-50}""").searchShift)
        assertEquals(MAX_SEARCH_SHIFT, decodeConfig("""{"searchPlace":"CENTER","searchShift":9999}""").searchShift)
        assertEquals(SearchPlace.HOME, decodeConfig("{}").searchPlace)
    }

    private fun does(a: LauncherAction) = GestureAction(launcher = a)

    @Test fun `i gesti di prima restano uguali per chi aggiorna`() {
        val off = decodeConfig("""{"notifPanel":false,"doubleTapLock":false}""")
        assertEquals(DEFAULT_GESTURES, off.gestures)
        assertNull(off.action(Gesture.LEFT))
        assertEquals(GestureAction.NONE, off.action(Gesture.RIGHT))
        val on = importInto(Config(), """{"config":{"notifPanel":true,"doubleTapLock":true}}""")!!
        assertEquals(does(LauncherAction.NOTES), on.action(Gesture.RIGHT))
        assertEquals(does(LauncherAction.LOCK), on.action(Gesture.DOUBLE_TAP))
        assertEquals(does(LauncherAction.APPS), on.action(Gesture.UP))
    }

    @Test fun `i gesti scelti si salvano e si esportano`() {
        val pin = Pin("com.a", "nuovo", 0)
        val c = Config().withGesture(Gesture.LEFT, GestureAction(pin = pin, name = "Nuovo"))!!
            .withGesture(Gesture.RIGHT, GestureAction(link = "https://a.it"))!!.withGesture(Gesture.DOUBLE_TAP, GestureAction(app = "com.a/.M#0"))!!
        assertEquals(c, importInto(Config(), json.encodeToString(ExportFile.serializer(), ExportFile(config = c))))
        assertEquals(c, decodeConfig(json.encodeToString(Config.serializer(), c)))
        // Togliere la riga dalla home non sgancia l'azione usata dal gesto.
        val row = HomeEntry(pin = pin, name = "Nuovo")
        assertEquals(listOf(pin), c.addEntry(row).removeFromHome(row.id).pins)
    }

    @Test fun `le impostazioni restano raggiungibili`() {
        val c = Config().withGesture(Gesture.LONG_PRESS, GestureAction.NONE)!! // restano in tutte le app
        assertNull(c.withGesture(Gesture.UP, GestureAction.NONE))
        assertEquals(GestureAction.NONE, c.withGesture(Gesture.LEFT, does(LauncherAction.SETTINGS))!!.withGesture(Gesture.UP, GestureAction.NONE)!!.action(Gesture.UP))
        val broken = decodeConfig("""{"gestures":{"UP":{},"LONG_PRESS":{"launcher":"BOH"},"SCUOTI":{"launcher":"APPS"},"LEFT":{"app":"a","link":"b"}}}""")
        assertEquals(does(LauncherAction.SETTINGS), broken.action(Gesture.LONG_PRESS))
        assertEquals(GestureAction.NONE, broken.action(Gesture.LEFT))
        assertEquals(false, "SCUOTI" in broken.gestures)
    }

    @Test fun `il font caricato delle versioni precedenti diventa uno dei font caricati`() {
        assertEquals(LEGACY_FONT, Theme(font = "file").sanitized().font)
        assertEquals("file:Inter.ttf", Theme(font = "file:Inter.ttf").sanitized().font)
        assertEquals("casual", Theme(font = "casual").sanitized().font)
        assertEquals(Theme().font, Theme(font = "boh").sanitized().font)
        assertEquals(Theme().font, Theme(font = USER_FONT).sanitized().font)
    }

    @Test fun `nomi dei font`() {
        assertEquals("di sistema", fontLabel("system"))
        assertEquals("JetBrains Mono", fontLabel("file:JetBrains Mono.TTF"))
        assertEquals("font caricato", fontLabel(LEGACY_FONT))
        assertEquals("a_b_c.ttf", fontFileName("a/b:c.ttf"))
        assertEquals("font", fontFileName(null))
        assertEquals("_x.ttf", fontFileName("../x.ttf"))
    }

    @Test fun `eliminando un font ogni stile torna al suo font di partenza`() {
        val mine = "file:Mio.ttf"
        val c = Config().applyStyle("libro").let { it.copy(theme = it.theme.copy(font = mine)) }.applyStyle("terminale")
            .let { it.copy(theme = it.theme.copy(font = mine)) }
        val clean = c.withoutFont(mine)
        assertEquals("monospace", clean.theme.font)
        assertEquals("serif", clean.themes.getValue("libro").font)
        assertEquals(c, c.withoutFont("file:Altro.ttf"))
    }
}
