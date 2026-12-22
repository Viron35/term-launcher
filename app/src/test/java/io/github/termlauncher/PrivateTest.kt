package io.github.termlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateTest {
    @Test fun `la password si salva come hash con salt e si verifica`() {
        val a = hashPassword("segreta 1", iterations = 1000)
        assertFalse("segreta" in a)
        assertTrue(checkPassword("segreta 1", a))
        assertFalse(checkPassword("segreta1", a))
        assertFalse(checkPassword("", a))
        assertNotEquals(a, hashPassword("segreta 1", iterations = 1000))
        listOf("", "boh", "pbkdf2$1$$", "md5$1\$YQ==\$YQ==").forEach { assertFalse(it, checkPassword("x", it)) }
    }

    @Test fun `i comandi valgono solo con la modalità privata attivata`() {
        assertFalse(PrivateLock().isCommand("su"))
        val lock = PrivateLock(method = Unlock.DEVICE)
        assertTrue(lock.isCommand(" SU "))
        assertFalse(lock.isCommand("sudo"))
        assertTrue(lock.isExit("Exit"))
        assertFalse(PrivateLock(method = Unlock.PASSWORD).isCommand("su")) // manca la password
    }

    @Test fun `comandi non validi o uguali tornano ai predefiniti`() {
        assertEquals(PrivateLock(), PrivateLock(command = " ", exitCommand = "due parole", minutes = -3).sanitized())
        assertEquals("exit", PrivateLock(command = "apri", exitCommand = "APRI").sanitized().exitCommand)
        assertEquals(MAX_MINUTES, PrivateLock(minutes = 999).sanitized().minutes)
        assertNull(commandOf("a b"))
        assertEquals("root", commandOf(" root "))
    }

    @Test fun `la password e i comandi non finiscono nell'export, le fonti sì`() {
        val c = Config(privateSearch = PrivateSearch().set(Source.CONTACTS, true).copy(max = 3, folders = listOf("Download")))
        val text = json.encodeToString(ExportFile.serializer(), ExportFile(config = c))
        listOf("hash", "command", "pbkdf2", "method").forEach { assertFalse(it, it in text) }
        val back = importInto(Config(), text)!!
        assertEquals(c.privateSearch, back.privateSearch)
        assertTrue(back.privateSearch.isOn(Source.CONTACTS))
    }

    @Test fun `fonti, cartelle e lucchetto si correggono`() {
        val p = PrivateSearch(
            sources = listOf(SourceOn(Source.FILES, true), SourceOn(Source.FILES, false)),
            max = 99, folders = listOf("/Download/", "../etc", "Documents/Lavoro", "", "Download"),
            lock = LockStyle(text = "  ", size = 999, gap = -1),
        ).sanitized()
        assertEquals(Source.entries.toSet(), p.sources.map { it.kind }.toSet())
        assertEquals(listOf(Source.FILES, Source.APPS), p.active)
        assertEquals(MAX_PER_SOURCE, p.max)
        assertEquals(listOf("Download", "Documents/Lavoro"), p.folders)
        assertEquals(LockStyle(size = INFO_SIZES.last), p.lock)
        assertEquals(listOf(Source.APPS, Source.FILES), p.move(Source.APPS, -1).active)
    }

    @Test fun `chi aggiorna trova il lucchetto e le sole app accese`() {
        val c = decodeConfig("""{"blocks":[{"type":"APPS"}]}""")
        assertEquals(BlockType.LOCK, c.blocks.last().type)
        assertEquals(listOf(Source.APPS), c.privateSearch.active)
        assertEquals(PrivateSearch(), decodeConfig("{}").privateSearch)
    }

    @Test fun `una fonte che non esiste più non rende illeggibile la configurazione`() {
        val c = decodeConfig("""{"theme":{"size":20},"privateSearch":{"sources":[{"source":"MEDIA","on":true},{"source":"FILES","on":true}]}}""")
        assertEquals(20, c.theme.size)
        assertEquals(listOf(Source.FILES, Source.APPS), c.privateSearch.active)
        assertEquals(Source.entries.map { it.name }.toSet(), c.privateSearch.sources.map { it.source }.toSet())
    }

    @Test fun `spostare una riga salta quelle nascoste`() {
        val c = Config(blocks = listOf(Block(BlockType.APPS), Block(BlockType.LOCK), Block(BlockType.DRAWER))).sanitized()
        val moved = c.moveBlock(BlockType.APPS, 1, setOf(BlockType.LOCK))
        assertEquals(listOf(BlockType.DRAWER, BlockType.APPS), moved.blocks.map { it.type }.filter { it != BlockType.LOCK }.take(2))
        assertEquals(c, c.moveBlock(BlockType.DRAWER, -5))
    }

    @Test fun `eventi prossimi prima, poi i passati, uno per evento`() {
        data class E(val id: Int, val begin: Long, val end: Long)
        val list = listOf(E(1, 10, 11), E(2, 50, 60), E(3, 30, 40), E(2, 90, 100), E(4, 5, 6))
        assertEquals(listOf(3, 2, 1, 4), upcomingFirst(list, 20, { it.id }, { it.begin }, { it.end }).map { it.id })
    }

    @Test fun `file per nome, prima chi comincia con la ricerca`() {
        val index = listOf(
            FileEntry("/a/bolletta luce.pdf", "bolletta luce.pdf", "Download", 3),
            FileEntry("/a/vecchia-bolletta.pdf", "vecchia-bolletta.pdf", "Download", 2),
            FileEntry("/a/Bolletta.pdf", "Bolletta.pdf", "Documents", 1),
            FileEntry("/a/foto.jpg", "foto.jpg", "Download", 4),
        )
        assertEquals(listOf("bolletta luce.pdf", "Bolletta.pdf", "vecchia-bolletta.pdf"), findFiles(index, "bollètta", 5).map { it.title })
        assertEquals(1, findFiles(index, "bolletta", 1).size)
        assertEquals(emptyList<FileHit>(), findFiles(index, " ", 5))
    }

    @Test fun `il testo cercato nel LIKE resta letterale`() {
        assertEquals("%50\\% di sconto\\_x%", likeArg("50% di sconto_x"))
    }
}
