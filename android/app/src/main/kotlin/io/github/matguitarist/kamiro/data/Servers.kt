package io.github.matguitarist.kamiro.data

import java.util.concurrent.ConcurrentHashMap
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.edit
import io.github.matguitarist.androidlib.discovery.LocalNetworkAccess
import io.github.matguitarist.androidlib.discovery.ServiceDiscovery
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.androidlib.store.SecretException
import io.github.matguitarist.androidlib.store.SecretStore
import io.github.matguitarist.androidlib.store.Secrets
import io.github.matguitarist.kamiro.model.Server
import io.github.matguitarist.kamiro.model.ServerAddress
import io.github.matguitarist.kamiro.server.Account
import io.github.matguitarist.kamiro.server.ServerFiles
import io.github.matguitarist.kamiro.server.ServerLink
import io.github.matguitarist.kamiro.server.ServerTrouble
import io.github.matguitarist.kamiro.server.Trouble
import io.github.matguitarist.kamiro.server.answers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The servers the person added. Their passwords are encrypted by the phone's Keystore, and nothing else here sees them. */
class Servers(context: Context, private val secrets: Secrets = SecretStore(context, "servers")) {
    private val app = context.applicationContext
    private val store = app.getSharedPreferences("servers-known", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val known = MutableStateFlow(read())
    val all: StateFlow<List<Server>> = known

    /** Which ones answered the last time they were asked, by their host. Not in it: not asked yet. */
    private val asked = MutableStateFlow(emptyMap<String, Boolean>())
    val answering: StateFlow<Map<String, Boolean>> = asked

    /** Whether the phone is on Wi-Fi or a cable: thumbnails would use up a mobile plan. */
    @Volatile
    var isNear = false
        private set

    init {
        ServerFiles.accounts = { host -> known.value.firstOrNull { it.host == host }?.let(::account) }
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, about: NetworkCapabilities) {
                val wasNear = isNear
                isNear = about.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || about.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                // From Wi-Fi to the mobile network: Android says so here, not in onLost.
                if (wasNear && !isNear) leave()
            }

            override fun onAvailable(network: Network) {
                scope.launch { look() }
            }

            override fun onLost(network: Network) {
                isNear = false
                leave()
            }
        })
    }

    /** Lines through a network that's gone are dead: whoever waits on one hears it now, not in a minute. */
    private fun leave() {
        scope.launch {
            ServerFiles.hangUp()
            look()
        }
    }

    /** Asked for at every step on a server, and the Keystore takes its time. */
    private val accounts = ConcurrentHashMap<Server, Account>()

    private fun account(server: Server) = accounts.getOrPut(server) {
        Account(server.host, server.address, server.port, server.user, secrets.string(server.host).orEmpty())
    }

    /** Those that say on the network that they share files, by name. */
    fun around(): Flow<List<Server>> = ServiceDiscovery(app).services(TYPE)
        .map { found -> found.map { Server(ServerAddress.hostFor(it.name), it.name, it.host, it.port, announced = it.name) }.distinctBy { it.host } }
        .catch { AppLog.w("Server", "Can't look for servers", it); emit(emptyList()) }

    /** Tries it, and keeps it when it lets the person in. Null [password]: the one it had. Returns what went wrong, or null. */
    suspend fun add(server: Server, password: String?, old: Server? = null): Trouble? = withContext(Dispatchers.IO) {
        try {
            val word = password ?: old?.let { secrets.string(it.host) }.orEmpty()
            ServerLink(Account(server.host, server.address, server.port, server.user, word)).use { it.connect() }
            secrets.set(server.host, word)
            accounts.clear()
            if (old != null && old.host != server.host) secrets.write(old.host, null)
            change { all -> if (old == null && all.none { it.host == server.host }) all + server else all.map { if (it.host == (old?.host ?: server.host)) server else it } }
            asked.update { it + (server.host to true) }
            null
        } catch (error: ServerTrouble) {
            AppLog.w("Server", "Not added: ${error.why}, ${error.message}")
            error.why
        } catch (error: SecretException) {
            AppLog.w("Server", "The password can't be kept", error)
            Trouble.Other
        }
    }

    fun forget(server: Server) {
        change { it - server }
        accounts.clear()
        scope.launch {
            runCatching { secrets.write(server.host, null) }
            ServerFiles.hangUp()
        }
    }

    /** Asks each one whether it's there. Three seconds at most, and nobody waits for it. */
    suspend fun look() = coroutineScope {
        if (LocalNetworkAccess.isMissing(app)) return@coroutineScope
        for (server in known.value) launch(Dispatchers.IO) {
            val isThere = answers(server.address, server.port)
            asked.update { it + (server.host to isThere) }
            if (!isThere) find(server)
        }
    }

    /** Its box may have given it another address since. */
    private suspend fun find(server: Server) {
        val name = server.announced ?: return
        val now = runCatching { ServiceDiscovery(app).first(TYPE) { it.name == name } }.getOrNull() ?: return
        if (now.host == server.address && now.port == server.port || !answers(now.host, now.port)) return
        AppLog.i("Server", "It moved to another address")
        change { all -> all.map { if (it == server) it.copy(address = now.host, port = now.port) else it } }
        asked.update { it + (server.host to true) }
    }

    @Synchronized
    private fun change(how: (List<Server>) -> List<Server>) {
        val new = how(known.value)
        known.value = new
        store.edit {
            putString(KEY, JSONArray(new.map {
                JSONObject().put("host", it.host).put("name", it.name).put("address", it.address).put("port", it.port).put("user", it.user).putOpt("announced", it.announced)
            }).toString())
        }
    }

    private fun read(): List<Server> = try {
        val saved = JSONArray(store.getString(KEY, "[]"))
        (0 until saved.length()).map(saved::getJSONObject).map {
            Server(it.getString("host"), it.getString("name"), it.getString("address"), it.optInt("port", Server.PORT), it.optString("user"), it.optString("announced").ifEmpty { null })
        }
    } catch (_: JSONException) {
        emptyList()
    }

    private companion object {
        const val TYPE = "_smb._tcp"
        const val KEY = "all"
    }
}
