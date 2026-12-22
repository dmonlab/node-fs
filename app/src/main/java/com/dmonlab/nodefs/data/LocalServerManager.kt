package com.dmonlab.nodefs.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

data class LocalServerConfig(
    val rootPath: String,
    val port: Int,
    val username: String,
    val password: String,
    val readOnly: Boolean,
)

data class LocalServerState(
    val running: Boolean = false,
    val port: Int = LocalHttpServer.DEFAULT_PORT,
    val rootPath: String = "",
    val username: String = "",
    val password: String = "",
    val readOnly: Boolean = true,
    val lastError: String? = null,
)

/** Process-wide holder for the embedded sharing server driven by LocalServerService. */
object LocalServerManager {
    private var server: LocalHttpServer? = null
    private val _state = MutableStateFlow(LocalServerState())
    val state: StateFlow<LocalServerState> = _state.asStateFlow()

    @Synchronized
    fun start(config: LocalServerConfig): Boolean {
        stopInternal()
        val root = File(config.rootPath)
        _state.value = LocalServerState(
            running = false,
            port = config.port,
            rootPath = config.rootPath,
            username = config.username,
            password = config.password,
            readOnly = config.readOnly,
        )
        if (!root.exists() || !root.isDirectory) {
            _state.update { it.copy(lastError = "Shared folder not found: ${config.rootPath}") }
            return false
        }
        return runCatching {
            val instance = LocalHttpServer(
                root = root,
                port = config.port.coerceIn(1024, 65535),
                username = config.username,
                password = config.password,
                readOnly = config.readOnly,
            )
            instance.start()
            server = instance
            _state.update { it.copy(running = true, port = instance.port, lastError = null) }
        }.getOrElse { error ->
            _state.update { it.copy(running = false, lastError = error.message ?: "Could not start the sharing server.") }
            false
        }.let { if (it is Boolean) it else true }
    }

    @Synchronized
    fun stop() {
        stopInternal()
        _state.update { it.copy(running = false) }
    }

    private fun stopInternal() {
        runCatching { server?.close() }
        server = null
    }

    /** Non-loopback IPv4 addresses that other devices on the LAN can use. */
    fun localAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces()
            ?.toList()
            .orEmpty()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress.orEmpty() }
            .filter { it.isNotBlank() && !it.startsWith("169.254.") }
            .distinct()
    }.getOrDefault(emptyList())
}
