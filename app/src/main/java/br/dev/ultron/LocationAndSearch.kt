package br.dev.ultron

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.*
import android.net.Uri
import android.os.CancellationSignal
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume

fun Context.granted(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
suspend fun MainActivity.locate(): ToolResult {
    val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
    if (!precise && !granted(Manifest.permission.ACCESS_COARSE_LOCATION))
        return failure("LOCATION","Permita a localização durante o uso do Ultron. A aproximada é suficiente.")
    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        return failure("FOREGROUND","Abra o Ultron para consultar a localização.")
    val manager = getSystemService(LocationManager::class.java)
    if (!manager.isLocationEnabled) return failure("GPS","Ative a localização nas configurações do aparelho.")
    val providers = listOfNotNull(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER,
        LocationManager.GPS_PROVIDER.takeIf { precise }).filter { it in manager.allProviders && manager.isProviderEnabled(it) }
    if (providers.isEmpty()) return failure("GPS","Ative a localização e verifique os provedores de GPS ou rede.")
    var point: Location? = null
    for (provider in providers) {
        point = withTimeoutOrNull(5500L) {
            suspendCancellableCoroutine<Location?> { result ->
                val signal = CancellationSignal()
                result.invokeOnCancellation { signal.cancel() }
                manager.getCurrentLocation(provider,signal,mainExecutor) { if (result.isActive) result.resume(it) }
            }
        }
        if (point != null) break
    }
    val loc = point ?: return failure("LOCATION_TIMEOUT","A localização não chegou a tempo. Tente novamente em área aberta.")
    val coords = String.format(Locale.US,"%.5f, %.5f",loc.latitude,loc.longitude)
    val data = JSONObject().put("latitude",loc.latitude).put("longitude",loc.longitude).put("accuracy_m",loc.accuracy)
    val place = if (!Geocoder.isPresent()) null else try {
        withTimeoutOrNull(2500L) {
            suspendCancellableCoroutine<String?> { result ->
                Geocoder(this@locate, Locale.forLanguageTag("pt-BR")).getFromLocation(loc.latitude, loc.longitude, 1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            val label = addresses.firstOrNull()?.let {
                                listOfNotNull(it.subLocality,it.locality ?: it.subAdminArea,it.adminArea)
                                    .distinct().joinToString(", ").ifBlank { null }
                            }
                            if (result.isActive) result.resume(label)
                        }
                        override fun onError(errorMessage: String?) { if (result.isActive) result.resume(null) }
                    })
            }
        }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return failure("FOREGROUND","Abra o Ultron novamente.")
    data.put("place",place ?: JSONObject.NULL)
    return success("Localização aproximada: ${place ?: coords}. Precisão de ${loc.accuracy.toInt()} metros.",data)
}

fun interface WebSearchProvider { suspend fun search(query: String): ToolResult }

class PublicSearch(private val settings: Preferences) : WebSearchProvider {
    override suspend fun search(query: String): ToolResult = withContext(Dispatchers.IO) {
        if (settings.origin.isNotBlank() && settings.provider == "gemini") {
            try {
                val request = requestPayload(settings.copy(personality=""), query, emptyList())
                return@withContext requestWorker(settings,"search",request) { conn ->
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val sources = json.getJSONArray("sources")
                    require(sources.length() > 0)
                    val names = (0 until sources.length()).map { sources.getJSONObject(it).getString("title") }
                    success(json.getString("reply") + "\nFontes: " + names.joinToString(", "), json)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Try a cited public encyclopedia below. */ }
        }
        val url = "https://pt.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrsearch=" +
            Uri.encode(query) + "&gsrlimit=1&prop=extracts&exintro=1&explaintext=1&exsentences=2"
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 4500
            connection.readTimeout = 6000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent","UltronMobile/0.4 (https://github.com/ImperadorLUnar/Ultron-mobile)")
            val response = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val pages = response.getJSONObject("query").getJSONObject("pages")
            val page = pages.getJSONObject(pages.keys().next())
            val excerpt = page.getString("extract").trim().take(550)
            require(excerpt.isNotBlank())
            success("Wikipédia, ${page.getString("title")}. $excerpt",
                JSONObject().put("source","https://pt.wikipedia.org/?curid=${page.getLong("pageid")}"))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure("SEARCH","Não consegui uma fonte para essa busca. Posso abrir a pesquisa no navegador.") }
        finally { connection.disconnect() }
    }
}
