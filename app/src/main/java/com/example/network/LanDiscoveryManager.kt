package com.example.network

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL

data class DiscoveredPc(
    val name: String,
    val ipAddress: String,
    val port: Int,
    val osType: String,
    val saveDir: String,
    val pinRequired: Boolean
)

data class NetworkInterfaceInfo(
    val interfaceName: String,
    val displayLabel: String,
    val ipAddress: String,
    val priority: Int
)

data class ParsedEndpoint(
    val host: String,
    val port: Int
)

data class DiagnosticStep(
    val title: String,
    val detail: String,
    val passed: Boolean
)

data class ConnectionDiagnosis(
    val targetHost: String,
    val targetPort: Int,
    val overallSuccess: Boolean,
    val summary: String,
    val suggestion: String,
    val steps: List<DiagnosticStep>
)

class LanDiscoveryManager(private val context: Context) {

    fun getAllLocalIpAddresses(): List<NetworkInterfaceInfo> {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val results = mutableListOf<NetworkInterfaceInfo>()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val name = ni.name.lowercase()
                val (priority, label) = when {
                    name.startsWith("wlan") -> 1 to "Wi-Fi"
                    name.startsWith("swlan") || name.startsWith("ap") -> 2 to "Điểm phát sóng"
                    name.startsWith("rndis") || name.startsWith("usb") -> 3 to "Cáp USB"
                    name.startsWith("eth") -> 4 to "Mạng dây / LAN"
                    else -> 5 to name
                }
                for (addr in ni.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        results.add(NetworkInterfaceInfo(ni.name, label, ip, priority))
                    }
                }
            }
            results.sortedBy { it.priority }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getLocalWifiIpAddress(): String {
        return getAllLocalIpAddresses().firstOrNull()?.ipAddress ?: "Chưa có Wi-Fi"
    }

    fun isEmulatorNatIp(ip: String): Boolean {
        return ip.startsWith("10.0.2.")
    }

    fun getSubnetPrefix(ip: String): String {
        val parts = ip.split('.')
        return if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            "${parts[0]}.${parts[1]}.${parts[2]}."
        } else {
            "192.168.1."
        }
    }

    fun parseEndpointInput(rawInput: String, fallbackPort: Int = DEFAULT_AGENT_PORT): ParsedEndpoint {
        var cleaned = rawInput.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("ws://")
            .removePrefix("wss://")
            .substringBefore('/')
            .substringBefore('?')
            .trim()

        var port = fallbackPort
        if (cleaned.contains(':')) {
            val hostPart = cleaned.substringBeforeLast(':').trim()
            val portPart = cleaned.substringAfterLast(':').trim().toIntOrNull()
            if (hostPart.isNotEmpty() && portPart != null && portPart in 1..65535) {
                cleaned = hostPart
                port = portPart
            }
        }
        return ParsedEndpoint(host = cleaned, port = port)
    }

    suspend fun scanLanForPcs(
        agentPort: Int = DEFAULT_AGENT_PORT,
        timeoutMs: Int = 2000
    ): List<DiscoveredPc> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, DiscoveredPc>()

        // Stage 1: UDP Broadcast Discovery (with WifiManager MulticastLock)
        val udpResults = scanViaUdpBroadcast(timeoutMs)
        udpResults.forEach { pc -> found["${pc.ipAddress}:${pc.port}"] = pc }

        // Stage 2: Parallel TCP + HTTP /api/ping fallback scan across local /24 subnet
        // Bypasses routers that drop UDP broadcast packets (common on home & office Wi-Fi)
        val localIp = getLocalWifiIpAddress()
        if (localIp.contains('.') && !isEmulatorNatIp(localIp)) {
            val tcpResults = scanSubnetViaTcp(localIp, agentPort)
            tcpResults.forEach { pc ->
                found.putIfAbsent("${pc.ipAddress}:${pc.port}", pc)
            }
        }

        // Also check loopback (USB adb reverse) and emulator host bridge (10.0.2.2)
        val specialHosts = listOf("127.0.0.1", "10.0.2.2")
        for (host in specialHosts) {
            if (!found.containsKey("$host:$agentPort")) {
                probePcAgentHttp(host, agentPort, timeoutMs = 450)?.let { pc ->
                    found["${pc.ipAddress}:${pc.port}"] = pc
                }
            }
        }

        found.values.toList()
    }

    private fun scanViaUdpBroadcast(timeoutMs: Int): List<DiscoveredPc> {
        val found = linkedMapOf<String, DiscoveredPc>()
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("LinkDeskLanDiscovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 400
            }
            val probe = DISCOVERY_PROBE.toByteArray(Charsets.UTF_8)
            val broadcastAddresses = collectBroadcastAddresses()
            for (target in broadcastAddresses) {
                runCatching {
                    val packet = DatagramPacket(probe, probe.size, target, UDP_DISCOVERY_PORT)
                    socket.send(packet)
                }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val recvBuf = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val reply = DatagramPacket(recvBuf, recvBuf.size)
                try {
                    socket.receive(reply)
                    val text = String(reply.data, 0, reply.length, Charsets.UTF_8)
                    val json = JSONObject(text)
                    val ip = reply.address?.hostAddress ?: continue
                    val port = json.optInt("port", DEFAULT_AGENT_PORT)
                    val pc = DiscoveredPc(
                        name = json.optString("name", "PC ($ip)"),
                        ipAddress = ip,
                        port = port,
                        osType = json.optString("os", "Desktop"),
                        saveDir = json.optString("save_dir", "~/Downloads/LinkDesk"),
                        pinRequired = json.optBoolean("pin_required", false)
                    )
                    found["$ip:$port"] = pc
                } catch (_: SocketTimeoutException) {
                    // Keep polling until deadline
                } catch (_: Exception) {
                    // Ignore non-LinkDesk UDP packets
                }
            }
        } catch (_: Exception) {
            // Network unavailable
        } finally {
            runCatching { socket?.close() }
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }
        return found.values.toList()
    }

    private suspend fun scanSubnetViaTcp(localIp: String, port: Int): List<DiscoveredPc> = coroutineScope {
        val prefix = getSubnetPrefix(localIp)
        val selfLastOctet = localIp.substringAfterLast('.').toIntOrNull()
        val semaphore = Semaphore(48)

        val jobs = (1..254).filter { it != selfLastOctet }.map { hostOctet ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val candidateIp = "$prefix$hostOctet"
                    if (isTcpPortOpen(candidateIp, port, timeoutMs = 240)) {
                        probePcAgentHttp(candidateIp, port, timeoutMs = 800)
                    } else {
                        null
                    }
                }
            }
        }
        jobs.awaitAll().filterNotNull()
    }

    private fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun probePcAgentHttp(host: String, port: Int, pin: String = "", timeoutMs: Int = 1500): DiscoveredPc? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("http://$host:$port/api/ping")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                if (pin.isNotBlank()) setRequestProperty("X-LinkDesk-Pin", pin)
            }
            val code = conn.responseCode
            if (code == 200 || code == 401) {
                val stream = if (code == 200) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                DiscoveredPc(
                    name = json?.optString("name")?.takeIf { it.isNotBlank() } ?: "PC ($host)",
                    ipAddress = host,
                    port = json?.optInt("port", port) ?: port,
                    osType = json?.optString("os")?.takeIf { it.isNotBlank() } ?: "Desktop",
                    saveDir = json?.optString("save_dir")?.takeIf { it.isNotBlank() } ?: "~/Downloads/LinkDesk",
                    pinRequired = json?.optBoolean("pin_required", code == 401) ?: (code == 401)
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun diagnoseConnection(
        rawHost: String,
        rawPort: Int,
        pin: String
    ): ConnectionDiagnosis = withContext(Dispatchers.IO) {
        val parsed = parseEndpointInput(rawHost, rawPort)
        val host = parsed.host
        val port = parsed.port
        val steps = mutableListOf<DiagnosticStep>()

        val localIp = getLocalWifiIpAddress()
        val hasLan = localIp.contains('.')
        val isEmu = isEmulatorNatIp(localIp)

        // Step 1: Phone LAN Check
        if (!hasLan) {
            steps.add(
                DiagnosticStep(
                    title = "Mạng Wi-Fi điện thoại",
                    detail = "Chưa tìm thấy địa chỉ IP Wi-Fi/LAN. Điện thoại có thể đang dùng 4G/5G hoặc tắt Wi-Fi.",
                    passed = false
                )
            )
        } else if (isEmu) {
            steps.add(
                DiagnosticStep(
                    title = "Mạng điện thoại ($localIp)",
                    detail = "Đang chạy trong mạng ảo trình giả lập (NAT 10.0.2.x). Không thể quét Wi-Fi thật trực tiếp; cần cài APK lên điện thoại thật hoặc dùng 10.0.2.2 / cáp USB.",
                    passed = host == "10.0.2.2" || host == "127.0.0.1"
                )
            )
        } else {
            steps.add(
                DiagnosticStep(
                    title = "Mạng LAN điện thoại",
                    detail = "Đã sẵn sàng với IP $localIp",
                    passed = true
                )
            )
        }

        // Step 2: Subnet comparison
        val isSpecialHost = host == "127.0.0.1" || host == "localhost" || host == "10.0.2.2"
        if (hasLan && !isEmu && !isSpecialHost && host.count { it == '.' } == 3) {
            val phonePrefix = getSubnetPrefix(localIp)
            val pcPrefix = getSubnetPrefix(host)
            val sameSubnet = phonePrefix == pcPrefix
            steps.add(
                DiagnosticStep(
                    title = "Kiểm tra cùng dải mạng Wi-Fi",
                    detail = if (sameSubnet) {
                        "Điện thoại ($localIp) và PC ($host) cùng dải mạng ${phonePrefix}x"
                    } else {
                        "Khác dải mạng! Điện thoại ở ${phonePrefix}x còn PC ở ${pcPrefix}x (kiểm tra PC có đang bật VPN, mạng ảo VirtualBox/WSL hoặc nối Wi-Fi khác không)."
                    },
                    passed = sameSubnet
                )
            )
        }

        // Step 3: Direct TCP Socket Reachability
        var tcpOpen = false
        var tcpFailureReason = ""
        try {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), 2500)
                tcpOpen = true
            }
            steps.add(
                DiagnosticStep(
                    title = "Kết nối TCP tới $host:$port",
                    detail = "Cổng $port trên PC đang mở và phản hồi bình thường.",
                    passed = true
                )
            )
        } catch (e: ConnectException) {
            tcpFailureReason = "refused"
            steps.add(
                DiagnosticStep(
                    title = "Kết nối TCP tới $host:$port",
                    detail = "PC từ chối kết nối (Connection Refused). LinkDesk PC Agent chưa chạy hoặc đang chạy ở cổng khác.",
                    passed = false
                )
            )
        } catch (e: SocketTimeoutException) {
            tcpFailureReason = "timeout"
            steps.add(
                DiagnosticStep(
                    title = "Kết nối TCP tới $host:$port",
                    detail = "Hết thời gian chờ (Timeout). Rất có thể Tường lửa Windows (Firewall) đang chặn cổng $port hoặc sai địa chỉ IP PC.",
                    passed = false
                )
            )
        } catch (e: NoRouteToHostException) {
            tcpFailureReason = "noroute"
            steps.add(
                DiagnosticStep(
                    title = "Kết nối TCP tới $host:$port",
                    detail = "Không có đường dẫn mạng tới $host. Hai thiết bị không ở cùng mạng LAN hoặc Router bật chế độ cách ly thiết bị (AP Isolation).",
                    passed = false
                )
            )
        } catch (e: Exception) {
            tcpFailureReason = "other"
            steps.add(
                DiagnosticStep(
                    title = "Kết nối TCP tới $host:$port",
                    detail = "Lỗi kết nối: ${e.localizedMessage ?: e.javaClass.simpleName}",
                    passed = false
                )
            )
        }

        // Step 4: LinkDesk Agent HTTP /api/ping Verification
        if (tcpOpen) {
            val probed = probePcAgentHttp(host, port, pin, timeoutMs = 2000)
            if (probed != null) {
                steps.add(
                    DiagnosticStep(
                        title = "Xác thực LinkDesk PC Agent",
                        detail = "Đã nhận diện PC: ${probed.name} (${probed.osType})${if (probed.pinRequired) " • Yêu cầu PIN" else ""}",
                        passed = true
                    )
                )
                return@withContext ConnectionDiagnosis(
                    targetHost = host,
                    targetPort = port,
                    overallSuccess = true,
                    summary = "Sẵn sàng kết nối tới ${probed.name}!",
                    suggestion = "Bấm \"Lưu & Kết nối\" để bắt đầu điều khiển và truyền dữ liệu.",
                    steps = steps
                )
            } else {
                steps.add(
                    DiagnosticStep(
                        title = "Xác thực LinkDesk PC Agent",
                        detail = "Cổng $port mở nhưng không phản hồi giao thức LinkDesk. Có thể cổng $port đang bị ứng dụng khác chiếm hoặc PC Agent phiên bản cũ.",
                        passed = false
                    )
                )
            }
        }

        val suggestion = when {
            isEmu && !isSpecialHost ->
                "Bạn đang dùng trình giả lập nên không thấy mạng Wi-Fi thật. Hãy cài file APK lên điện thoại thật chung Wi-Fi với PC, hoặc bật Web Portal / dùng cáp USB (adb reverse tcp:8767 tcp:8767) với IP 127.0.0.1."
            !hasLan ->
                "Hãy bật Wi-Fi trên điện thoại và kết nối vào đúng mạng Wi-Fi/Router của máy tính."
            tcpFailureReason == "refused" ->
                "Trên PC hãy mở Terminal/CMD và chạy: python linkdesk_agent.py — rồi kiểm tra xem đúng cổng $port chưa."
            tcpFailureReason == "timeout" ->
                "Trên Windows hãy mở PowerShell (Run as Administrator) và mở cổng tường lửa cho cổng $port (xem lệnh trong mục 'Hướng dẫn & Tải PC Agent'), đồng thời kiểm tra lại IP thật của PC bằng lệnh ipconfig."
            tcpFailureReason == "noroute" ->
                "Đảm bảo điện thoại và PC kết nối chung 1 Wi-Fi (tắt VPN trên cả 2 máy). Nếu Wi-Fi công ty/quán cafe chặn thiết bị thấy nhau, hãy bật Điểm phát sóng Wi-Fi từ điện thoại cho PC nối vào hoặc dùng cáp USB."
            else ->
                "Kiểm tra lại IP PC (chạy ipconfig trên Windows hoặc ifconfig trên macOS/Linux) và đảm bảo linkdesk_agent.py đang chạy."
        }

        ConnectionDiagnosis(
            targetHost = host,
            targetPort = port,
            overallSuccess = false,
            summary = "Chưa thể kết nối tới $host:$port",
            suggestion = suggestion,
            steps = steps
        )
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        runCatching { result.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    ia.broadcast?.let { result.add(it) }
                }
            }
        }
        return result.toList()
    }

    companion object {
        const val UDP_DISCOVERY_PORT = 8766
        const val DEFAULT_AGENT_PORT = 8767
        const val DISCOVERY_PROBE = "LINKDESK_DISCOVER_V1"
    }
}
