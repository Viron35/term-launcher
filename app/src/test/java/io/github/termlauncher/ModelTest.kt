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
        assertEquals(listOf(false, false, false, false, false), listOf(c.doubleTapLock, c.lockWallpaper, c.notifCount, c.notifSection, c.notifPanel))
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
}
