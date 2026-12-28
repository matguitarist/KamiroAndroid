package io.github.matguitarist.kamiro.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.model.Server
import io.github.matguitarist.kamiro.model.ServerAddress
import io.github.matguitarist.kamiro.server.Trouble
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** What's typed about a server. The password stays in memory: Android would write a saved state down as it is. */
class ServerViewModel(app: Application, saved: SavedStateHandle) : AndroidViewModel(app) {
    private val servers = (app as KamiroApp).servers
    /** The one that's changed, or null for a new one. */
    val old: Server? = saved.get<String>("host")?.let { host -> servers.all.value.firstOrNull { it.host == host } }

    var address by mutableStateOf(old?.let { ServerAddress(it.address, it.port).toString() }.orEmpty())
        private set
    var name by mutableStateOf(old?.name.orEmpty())
    var user by mutableStateOf(old?.user.orEmpty())
        private set
    var password by mutableStateOf("")
        private set
    /** Until it's touched, the password is the one it had. */
    var isPasswordKept by mutableStateOf(old != null && old.user.isNotEmpty())
        private set
    var trouble by mutableStateOf<Trouble?>(null)
        private set
    var isAddressWrong by mutableStateOf(false)
        private set
    var isTrying by mutableStateOf(false)
        private set
    /** The one that was picked in the list, as long as its address isn't changed by hand. */
    private var picked: Server? = old?.takeIf { it.announced != null }

    val around: Flow<List<Server>> = servers.around()

    fun type(text: String) {
        address = text
        picked = null
        isAddressWrong = false
        if (trouble != Trouble.Password) trouble = null
    }

    fun typeUser(text: String) {
        user = text
        if (trouble == Trouble.Password) trouble = null
    }

    fun typePassword(text: String) {
        password = text
        isPasswordKept = false
        if (trouble == Trouble.Password) trouble = null
    }

    fun pick(server: Server) {
        type(ServerAddress(server.address, server.port).toString())
        picked = server
    }

    fun connect(onDone: (Server) -> Unit) {
        val where = ServerAddress.of(address)
        isAddressWrong = where == null
        if (where == null || isTrying) return
        val from = picked
        val server = Server(
            // Its paths stay the same, whatever else changes.
            host = old?.host ?: from?.host ?: where.toString().lowercase(),
            name = name.trim().ifEmpty { from?.name ?: where.host },
            address = where.host, port = where.port, user = user.trim(), announced = from?.announced,
        )
        isTrying = true
        trouble = null
        viewModelScope.launch {
            trouble = servers.add(server, password.takeIf { !isPasswordKept }, old)
            isTrying = false
            if (trouble == null) onDone(server)
        }
    }
}
