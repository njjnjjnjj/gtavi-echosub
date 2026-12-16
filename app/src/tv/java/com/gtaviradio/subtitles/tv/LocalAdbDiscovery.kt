package com.gtaviradio.subtitles.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException

internal object LocalAdbDiscovery {
    const val DEFAULT_PORT = 5555
    enum class Kind(val type: String) {
        TCP("_adb._tcp."), TLS("_adb-tls-connect._tcp."), PAIRING("_adb-tls-pairing._tcp.")
    }

    class Result {
        var tcpPort: Int? = null
            private set
        private val wirelessPorts = mutableSetOf<Int>()
        val wireless get() = wirelessPorts.isNotEmpty()

        fun accepts(port: Int) = port in 1..65535 && port !in wirelessPorts

        fun candidates(profilePort: Int? = null) =
            listOfNotNull(tcpPort, DEFAULT_PORT, profilePort).distinct().filter(::accepts)

        fun accept(kind: Kind, port: Int, local: Boolean) {
            if (!local || port !in 1..65535) return
            if (kind == Kind.TCP) tcpPort = port else wirelessPorts.add(port)
        }
    }

    // Called on Dispatchers.IO. Never use an advertised address as the ADB target.
    suspend fun find(context: Context): Result {
        val result = Result()
        val manager = context.getSystemService(NsdManager::class.java) ?: return result
        val pending = Channel<Pair<Kind, NsdServiceInfo>>(Channel.BUFFERED)
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        try {
            for (kind in Kind.values()) {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(type: String) = Unit
                    override fun onDiscoveryStopped(type: String) = Unit
                    override fun onServiceLost(info: NsdServiceInfo) = Unit
                    override fun onServiceFound(info: NsdServiceInfo) {
                        pending.trySend(kind to info)
                    }
                    override fun onStartDiscoveryFailed(type: String, code: Int) {
                        Log.d("EchoSubTv", "NSD start failed: $type ($code)")
                    }
                    override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
                }
                try {
                    manager.discoverServices(kind.type, NsdManager.PROTOCOL_DNS_SD, listener)
                    listeners.add(listener)
                } catch (failure: RuntimeException) {
                    Log.d("EchoSubTv", "NSD unavailable for ${kind.type}", failure)
                }
            }
            // Older Android releases only allow one outstanding service resolution.
            if (listeners.isNotEmpty()) withTimeoutOrNull(4500) {
                while (result.tcpPort == null) {
                    val (kind, info) = pending.receive()
                    val resolved = resolve(manager, info) ?: continue
                    val host = resolved.host ?: continue
                    result.accept(kind, resolved.port, isLocal(host))
                }
            }
        } finally {
            pending.close()
            listeners.forEach { runCatching { manager.stopServiceDiscovery(it) } }
        }
        return result
    }

    private fun isLocal(address: InetAddress): Boolean = try {
        address.isLoopbackAddress || NetworkInterface.getByInetAddress(address) != null
    } catch (_: SocketException) {
        false
    } catch (_: SecurityException) {
        false
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(manager: NsdManager, info: NsdServiceInfo): NsdServiceInfo? {
        val response = CompletableDeferred<NsdServiceInfo?>()
        try {
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(service: NsdServiceInfo, code: Int) {
                    response.complete(null)
                }
                override fun onServiceResolved(service: NsdServiceInfo) {
                    response.complete(service)
                }
            })
        } catch (_: RuntimeException) {
            return null
        }
        return response.await()
    }
}
