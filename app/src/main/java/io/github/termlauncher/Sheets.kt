package io.github.termlauncher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun Sheets(m: LauncherModel, sheet: Sheet, go: (Sheet?) -> Unit) {
    val close = { go(null) }
    val c = m.config
    when (sheet) {
        is Sheet.App -> m.byKey[sheet.key]?.let { a ->
            val key = a.key
            val onHome = c.isOnHome(key)
            val inFolder = c.home.any { key in it.apps }
            Panel(a.label, close) {
                if (!onHome || inFolder) MenuLine(if (inFolder) "sposta fuori dalla cartella" else "aggiungi alla home") { m.update { it.place(key, null) }; close() }
                MenuLine("metti in una cartella...") { go(Sheet.PickFolder(key)) }
                if (onHome) {
                    MenuLine("sposta su") { m.update { it.moveApp(key, -1) } }
                    MenuLine("sposta giù") { m.update { it.moveApp(key, 1) } }
                    MenuLine("togli dalla home") { m.update { it.removeFromHome(key) }; close() }
                }
                MenuLine("rinomina") { go(Sheet.Rename(key)) }
                val hidden = key in c.hidden
                MenuLine(if (hidden) "mostra nell'elenco" else "nascondi dall'elenco") {
                    m.update { it.copy(hidden = if (hidden) it.hidden - key else it.hidden + key) }; close()
                }
                MenuLine("informazioni app") { close(); m.info(a) }
                MenuLine("disinstalla") { close(); m.uninstall(a) }
            }
        }
        is Sheet.PickFolder -> Panel("cartella", close) {
            c.home.mapNotNull { it.folder }.forEach { f -> MenuLine(LocalLook.current.folder(f)) { m.update { it.place(sheet.key, f) }; close() } }
            MenuLine("+ nuova cartella") { go(Sheet.NewFolder(sheet.key)) }
        }
        is Sheet.NewFolder -> Prompt("nome della cartella", "", close) { name ->
            if (name.isNotEmpty()) m.update { it.place(sheet.key, name) }
            close()
        }
        is Sheet.Rename -> Prompt("nuovo nome (vuoto = originale)", m.byKey[sheet.key]?.label.orEmpty(), close) { name ->
            m.update { it.copy(names = if (name.isEmpty()) it.names - sheet.key else it.names + (sheet.key to name)) }
            close()
        }
        is Sheet.Folder -> Panel(LocalLook.current.folder(sheet.name), close) {
            MenuLine("sposta su") { m.update { it.moveFolder(sheet.name, -1) } }
            MenuLine("sposta giù") { m.update { it.moveFolder(sheet.name, 1) } }
            MenuLine("rinomina") { go(Sheet.RenameFolder(sheet.name)) }
            MenuLine("elimina cartella (le app restano)") { m.update { it.dissolveFolder(sheet.name) }; close() }
        }
        is Sheet.RenameFolder -> Prompt("nome della cartella", sheet.name, close) { name ->
            m.update { it.renameFolder(sheet.name, name) }
            close()
        }
        Sheet.PickCity -> CityPrompt(m, close)
        Sheet.PickWeatherApp -> Panel("quale app apre il meteo?", close) {
            m.visible.forEach { a -> MenuLine(a.label) { m.update { it.copy(weatherApp = a.key) }; close() } }
        }
    }
}

@Composable
private fun CityPrompt(m: LauncherModel, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<GeoResult>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    Prompt("città per il meteo", m.config.city?.name.orEmpty(), close, extra = {
        if (status.isNotEmpty()) Line(status)
        results.forEach { r -> MenuLine(r.label) { m.setCity(City(r.name, r.latitude, r.longitude)); close() } }
    }) { name ->
        if (name.isNotEmpty()) scope.launch {
            status = "cerco..."
            try {
                results = findCities(name)
                status = if (results.isEmpty()) "nessun risultato" else "scegli:"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "connessione non riuscita"
            }
        }
    }
}
