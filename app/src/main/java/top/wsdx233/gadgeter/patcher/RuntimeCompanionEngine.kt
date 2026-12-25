package top.wsdx233.gadgeter.patcher

import java.net.InetSocketAddress
import java.net.Socket

/**
 * Pure-JVM Runtime Companion & TCP Port Probe Engine for Wave 2 Stage 5.
 *
 * Parses the active Frida Gadget JSON configuration without org.json, generates
 * tailored `adb` / `frida` / `objection` / `logcat` companion commands, and
 * performs real TCP reachability probes against localhost or LAN hosts.
 */
object RuntimeCompanionEngine {

    data class GadgetEndpoint(
        val interactionType: String = "listen",
        val host: String = "127.0.0.1",
        val port: Int = 27042,
        val onLoad: String = "resume",
        val scriptPath: String = ""
    ) {
        val isListenMode: Boolean get() = interactionType.equals("listen", ignoreCase = true)
        val isConnectMode: Boolean get() = interactionType.equals("connect", ignoreCase = true)
        val isScriptMode: Boolean get() = interactionType.equals("script", ignoreCase = true) ||
            interactionType.equals("script-directory", ignoreCase = true)
    }

    data class CliCommand(
        val id: String,
        val title: String,
        val command: String,
        val note: String = ""
    )

    data class ProbeResult(
        val host: String,
        val port: Int,
        val reachable: Boolean,
        val latencyMillis: Long = 0L,
        val errorMessage: String = "",
        val checkedAtMillis: Long = System.currentTimeMillis()
    )

    private val typeRegex = Regex(""""type"\s*:\s*"([^"]+)"""")
    private val addressRegex = Regex(""""address"\s*:\s*"([^"]+)"""")
    private val portRegex = Regex(""""port"\s*:\s*(\d{1,5})""")
    private val onLoadRegex = Regex(""""on_load"\s*:\s*"([^"]+)"""")
    private val pathRegex = Regex(""""path"\s*:\s*"([^"]+)"""")

    fun parseEndpointFromJson(jsonText: String): GadgetEndpoint {
        if (jsonText.isBlank()) return GadgetEndpoint()
        val type = typeRegex.find(jsonText)?.groupValues?.get(1)?.trim().orEmpty().ifBlank { "listen" }
        val rawAddr = addressRegex.find(jsonText)?.groupValues?.get(1)?.trim().orEmpty()
        val host = when {
            rawAddr.isBlank() || rawAddr == "0.0.0.0" || rawAddr == "::" -> "127.0.0.1"
            else -> rawAddr
        }
        val port = portRegex.find(jsonText)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 27042
        val onLoad = onLoadRegex.find(jsonText)?.groupValues?.get(1)?.trim().orEmpty().ifBlank { "resume" }
        val scriptPath = pathRegex.find(jsonText)?.groupValues?.get(1)?.trim().orEmpty()
        return GadgetEndpoint(
            interactionType = type,
            host = host,
            port = port,
            onLoad = onLoad,
            scriptPath = scriptPath
        )
    }

    fun buildCommands(
        endpoint: GadgetEndpoint,
        packageName: String = "",
        scriptFileName: String = "hook.js"
    ): List<CliCommand> {
        val cleanHost = endpoint.host.trim().ifBlank { "127.0.0.1" }
        val cleanPort = endpoint.port.coerceIn(1, 65535)
        val cleanPkg = packageName.trim()
        val safeScript = scriptFileName.trim().ifBlank { "hook.js" }
        val isLoopback = cleanHost == "127.0.0.1" || cleanHost.equals("localhost", ignoreCase = true)

        val commands = mutableListOf<CliCommand>()

        if (cleanPkg.isNotEmpty()) {
            commands.add(
                CliCommand(
                    id = "launch",
                    title = "Launch Target App",
                    command = "adb shell monkey -p $cleanPkg -c android.intent.category.LAUNCHER 1",
                    note = "Starts the patched app before probing or attaching."
                )
            )
        }

        if (endpoint.isListenMode) {
            if (isLoopback) {
                commands.add(
                    CliCommand(
                        id = "adb_forward",
                        title = "USB Port Forward",
                        command = "adb forward tcp:$cleanPort tcp:$cleanPort",
                        note = "Required when connecting from a desktop host over USB."
                    )
                )
            }
            commands.add(
                CliCommand(
                    id = "frida_attach",
                    title = "Frida Attach",
                    command = "frida -H $cleanHost:$cleanPort -n Gadget",
                    note = if (endpoint.onLoad.equals("wait", ignoreCase = true)) {
                        "on_load=wait: app pauses until Frida attaches and resumes."
                    } else {
                        "Connects to the running Frida Gadget listener."
                    }
                )
            )
            commands.add(
                CliCommand(
                    id = "frida_script",
                    title = "Frida Attach + Script",
                    command = "frida -H $cleanHost:$cleanPort -n Gadget -l $safeScript",
                    note = "Loads your local JS script directly into the session."
                )
            )
            commands.add(
                CliCommand(
                    id = "frida_ps",
                    title = "List Gadget Process",
                    command = "frida-ps -H $cleanHost:$cleanPort",
                    note = "Quick check to verify Gadget responds over RPC."
                )
            )
            commands.add(
                CliCommand(
                    id = "objection",
                    title = "Objection Explore",
                    command = "objection -N -h $cleanHost -p $cleanPort -g Gadget explore",
                    note = "Opens an interactive Objection REPL against Gadget."
                )
            )
        } else if (endpoint.isScriptMode) {
            commands.add(
                CliCommand(
                    id = "script_mode_info",
                    title = "Autonomous Script Mode",
                    command = "# Gadget runs bundled script: ${endpoint.scriptPath.ifBlank { "embedded JS" }}",
                    note = "No TCP port is opened in script mode; inspect output via Logcat."
                )
            )
        } else if (endpoint.isConnectMode) {
            commands.add(
                CliCommand(
                    id = "adb_reverse",
                    title = "USB Reverse Forward",
                    command = "adb reverse tcp:$cleanPort tcp:$cleanPort",
                    note = "connect mode: Gadget connects outward to your host listener."
                )
            )
        }

        commands.add(
            CliCommand(
                id = "logcat",
                title = "Live Logcat Monitor",
                command = "adb logcat -s Gadgeter:I Frida:I AndroidRuntime:E",
                note = "Streams Gadgeter beacons, Frida logs, and runtime errors."
            )
        )

        return commands
    }

    fun formatAllCommands(
        endpoint: GadgetEndpoint,
        packageName: String = "",
        scriptFileName: String = "hook.js"
    ): String {
        val cmds = buildCommands(endpoint, packageName, scriptFileName)
        return buildString {
            append("# Gadgeter Runtime Companion (")
            append(endpoint.interactionType)
            if (endpoint.isListenMode || endpoint.isConnectMode) {
                append(" ")
                append(endpoint.host)
                append(":")
                append(endpoint.port)
            }
            append(", on_load=").append(endpoint.onLoad).append(")\n\n")
            cmds.forEach { cmd ->
                append("# ").append(cmd.title).append('\n')
                append(cmd.command).append("\n\n")
            }
        }.trimEnd()
    }

    fun probeTcpPort(
        host: String,
        port: Int,
        timeoutMs: Int = 1500
    ): ProbeResult {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) {
            return ProbeResult(host = host, port = port, reachable = false, errorMessage = "Host is empty")
        }
        if (port !in 1..65535) {
            return ProbeResult(host = cleanHost, port = port, reachable = false, errorMessage = "Invalid port (1-65535)")
        }
        val safeTimeout = timeoutMs.coerceIn(200, 10_000)
        val startNs = System.nanoTime()
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(cleanHost, port), safeTimeout)
            }
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            ProbeResult(
                host = cleanHost,
                port = port,
                reachable = true,
                latencyMillis = elapsedMs
            )
        } catch (e: Exception) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            ProbeResult(
                host = cleanHost,
                port = port,
                reachable = false,
                latencyMillis = elapsedMs,
                errorMessage = e.message ?: e.javaClass.simpleName
            )
        }
    }
}
