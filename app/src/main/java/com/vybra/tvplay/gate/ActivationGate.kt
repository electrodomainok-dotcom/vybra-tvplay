package com.vybra.tvplay.gate

// ============================================================
// TVPLAY — Puerta de activación por código (panel VYBRA)
// Mismo sistema que VYBRA, VYBRA TV, Vybra Tube y VYBRA IPTV:
// Supabase, RPC validar_codigo_app con p_app = 'iptv', código
// de 8 dígitos del mismo panel. Sin dependencias nuevas:
// HttpURLConnection + org.json, que ya vienen con Android.
// La revalidación cada 60 s vive en MainActivity y en
// PlayerActivity: si el código vence o se da de baja desde el
// panel, se frena la reproducción y se vuelve a esta pantalla.
// Adaptado de la puerta probada de VYBRA IPTV
// (com.vybra.iptv.gate) al stack de este repo (Compose for TV),
// sin depender del theme ni del CrashLog de ese proyecto.
// ============================================================

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vybra.tvplay.data.settings.SettingsStore
import com.vybra.tvplay.data.settings.SourceConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Colores de marca VYBRA, definidos acá para que la puerta no
// dependa del theme del reproductor.
private val VybraBackground = Color(0xFF0A0618)
private val VybraViolet = Color(0xFF9D2CFF)
private val VybraCyan = Color(0xFF22D3EE)
private val VybraTextMuted = Color(0xFFB9AED6)
private val VybraError = Color(0xFFFFB3B3)

private const val SUPABASE_URL = "https://kvthbonhaamxmfqmeemi.supabase.co"
private const val SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imt2dGhib25oYWFteG1mcW1lZW1pIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTY2MTQ3MzIsImV4cCI6MjExMjE5MDczMn0.KG6LqYx2YyLzoscX0pWrCy4I9Roi2UpaLVE_jmBF2PE"
private const val APP_ID = "iptv"

const val PREFS_ACTIVACION = "activacion"
const val KEY_CODIGO = "codigo_guardado"
const val REVALIDAR_CADA_MS = 60_000L

/** Lista que se usa si el panel todavía no tiene una cargada (ver 15-tvplay-config.sql). */
const val PLAYLIST_URL_POR_DEFECTO = "https://iptv-org.github.io/iptv/countries/ar.m3u"

fun deviceId(context: Context): String =
    Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "sin-id"

fun codigoGuardado(context: Context): String? =
    context.getSharedPreferences(PREFS_ACTIVACION, Context.MODE_PRIVATE)
        .getString(KEY_CODIGO, null)?.ifBlank { null }

fun guardarCodigo(context: Context, codigo: String?) {
    val edit = context.getSharedPreferences(PREFS_ACTIVACION, Context.MODE_PRIVATE).edit()
    if (codigo == null) edit.remove(KEY_CODIGO) else edit.putString(KEY_CODIGO, codigo)
    edit.apply()
}

/** Devuelve: ok | no_existe | vencido | desactivado | otro_dispositivo | sin_conexion */
suspend fun validarCodigo(context: Context, codigo: String): String =
    withContext(Dispatchers.IO) {
        try {
            val url = URL("$SUPABASE_URL/rest/v1/rpc/validar_codigo_app")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("apikey", SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $SUPABASE_ANON_KEY")
            }
            val body = JSONObject()
                .put("p_codigo", codigo)
                .put("p_device", deviceId(context))
                .put("p_app", APP_ID)
                .toString()
            conn.outputStream.use { it.write(body.toByteArray()) }
            if (conn.responseCode !in 200..299) return@withContext "sin_conexion"
            conn.inputStream.bufferedReader().readText().trim().trim('"')
        } catch (e: Throwable) {
            // Throwable y no solo Exception: ni un Error puede cerrar la app acá.
            "sin_conexion"
        }
    }

/**
 * Días y horas que le quedan al código (RPC estado_codigo_app,
 * ver 16-estado-codigo.sql), para mostrarlos en la esquina de la
 * pantalla principal. Null si no se pudo saber (sin red, función
 * todavía no cargada en Supabase, código inexistente): la app
 * simplemente no muestra el cartelito.
 */
suspend fun obtenerDiasRestantes(codigo: String): Pair<Int, Int>? =
    withContext(Dispatchers.IO) {
        try {
            val url = URL("$SUPABASE_URL/rest/v1/rpc/estado_codigo_app")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("apikey", SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $SUPABASE_ANON_KEY")
            }
            val body = JSONObject().put("p_codigo", codigo).toString()
            conn.outputStream.use { it.write(body.toByteArray()) }
            if (conn.responseCode !in 200..299) return@withContext null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            if (!json.has("dias_restantes")) return@withContext null
            json.optInt("dias_restantes") to json.optInt("horas_restantes")
        } catch (e: Throwable) {
            null
        }
    }

/** True si el panel/código rechaza el acceso (no cuenta un corte de red). */
fun esRechazo(resultado: String): Boolean =
    resultado == "vencido" || resultado == "desactivado" ||
        resultado == "otro_dispositivo" || resultado == "no_existe"

fun mensajePara(resultado: String): String = when (resultado) {
    "no_existe" -> "Ese código no existe. Revisá que esté bien escrito."
    "vencido" -> "Tu código venció. Comunicate con tu proveedor para renovarlo."
    "desactivado" -> "Este código está desactivado. Comunicate con tu proveedor."
    "otro_dispositivo" -> "Este código ya alcanzó el máximo de 4 dispositivos en esta app."
    else -> "No se pudo validar. Revisá tu conexión e intentá de nuevo."
}

/**
 * URL de la playlist que manda el panel: se lee de la tabla
 * `tvplay_config` (clave 'playlist_url') vía REST con la anon key.
 * Si la tabla todavía no existe, la fila no está o el valor no es
 * una URL http(s), cae a [PLAYLIST_URL_POR_DEFECTO].
 */
suspend fun obtenerPlaylistUrlRemota(): String =
    withContext(Dispatchers.IO) {
        try {
            val url = URL("$SUPABASE_URL/rest/v1/tvplay_config?clave=eq.playlist_url&select=valor")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("apikey", SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $SUPABASE_ANON_KEY")
            }
            if (conn.responseCode !in 200..299) return@withContext PLAYLIST_URL_POR_DEFECTO
            val filas = JSONArray(conn.inputStream.bufferedReader().readText())
            val valor = if (filas.length() > 0) filas.getJSONObject(0).optString("valor").trim() else ""
            if (valor.startsWith("http://") || valor.startsWith("https://")) valor
            else PLAYLIST_URL_POR_DEFECTO
        } catch (e: Throwable) {
            PLAYLIST_URL_POR_DEFECTO
        }
    }

/**
 * Configura la fuente del reproductor con la lista del panel,
 * usando el mecanismo propio del repo (SourceConfig/DataStore).
 * Si la fuente M3U ya cargada es la misma URL, no toca nada para
 * no invalidar la caché del catálogo en cada arranque.
 */
suspend fun configurarFuenteDesdePanel(settings: SettingsStore) {
    val url = obtenerPlaylistUrlRemota()
    val actual = settings.sourceConfig.first()
    if (actual is SourceConfig.M3u && actual.url == url) return
    settings.saveM3u(url)
}

@Composable
fun ActivationGateScreen(errorExterno: String = "", onActivado: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var codigo by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var validando by remember { mutableStateOf(false) }
    // D-pad/TV: el foco arranca en el campo del código para poder
    // tipear con el control remoto (o teclado USB) sin navegar.
    val focoCodigo = remember { FocusRequester() }

    // Error que viene de afuera (p. ej. el código guardado dejó de
    // ser válido): se muestra en la puerta en vez de cerrar la app.
    LaunchedEffect(errorExterno) {
        if (errorExterno.isNotBlank()) error = errorExterno
    }
    LaunchedEffect(Unit) {
        runCatching { focoCodigo.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(VybraBackground, Color(0xFF2E0A52), VybraBackground)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .padding(28.dp)
                .border(1.dp, VybraViolet.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                .background(Color(0xCC120826), RoundedCornerShape(24.dp))
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Vybra TV",
                color = Color.White,
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Ingresá tu código de acceso de 8 dígitos",
                color = VybraTextMuted,
                fontSize = 17.sp,
                textAlign = TextAlign.Center
            )
            OutlinedTextField(
                value = codigo,
                onValueChange = { nuevo ->
                    codigo = nuevo.filter { it.isDigit() }.take(8)
                    error = ""
                },
                placeholder = { Text("Código de 8 dígitos") },
                singleLine = true,
                enabled = !validando,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focoCodigo)
            )
            if (error.isNotEmpty()) {
                Text(
                    text = error,
                    color = VybraError,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )
            }
            Button(
                onClick = {
                    if (codigo.length != 8) {
                        error = "El código tiene 8 dígitos: completalo para ingresar."
                        return@Button
                    }
                    validando = true
                    error = ""
                    scope.launch {
                        val resultado = validarCodigo(context, codigo)
                        validando = false
                        if (resultado == "ok") {
                            onActivado(codigo)
                        } else {
                            error = mensajePara(resultado)
                        }
                    }
                },
                enabled = !validando,
                colors = ButtonDefaults.buttonColors(
                    containerColor = VybraViolet,
                    contentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (validando) "Validando…" else "INGRESAR", fontSize = 17.sp)
            }
            Text(
                text = "El mismo código de tu panel VYBRA",
                color = VybraCyan.copy(alpha = 0.8f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
