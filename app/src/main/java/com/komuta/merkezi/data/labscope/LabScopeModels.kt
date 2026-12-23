package com.komuta.merkezi.data.labscope

/** Kullanıcının beyan ettiği laboratuvar cihazı. Yalnız kayıt/izlenebilirlik amaçlıdır; tek başına
 * bir sahiplik kanıtı değildir (bkz. [LabScope] belgeleri). */
data class LabDevice(val id: String, val label: String, val mac: String, val note: String, val addedAt: Long)

/** Yetkilendirilmiş test kapsamı: bir ağ adı, isteğe bağlı bir IP/CIDR aralığıyla. [cidr] boşsa
 * yalnızca JOIN için kapsamdadır; PORT_SCAN için ayrıca bir CIDR gerekir. */
data class ScopeNetwork(val id: String, val label: String, val ssid: String, val cidr: String?, val addedAt: Long)

enum class AuditResult(val label: String) {
    SENT("GÖNDERİLDİ"),
    BLOCKED("KAPSAM DIŞI ENGELLENDİ"),
    ERROR("HATA"),
}

data class AuditEntry(
    val ts: Long,
    val sessionId: Int,
    val tool: String,
    val line: String,
    val target: String?,
    val result: AuditResult,
    val detail: String? = null,
)

/** Saf, Android'den bağımsız kapsam mantığı: Context/SharedPreferences gerektirmediği için
 * düz JUnit ile test edilir (bkz. LabScopeLogicTest). */
object LabScope {
    fun isSsidInScope(networks: List<ScopeNetwork>, ssid: String): Boolean =
        ssid.isNotBlank() && networks.any { it.ssid == ssid }

    fun isIpInScope(networks: List<ScopeNetwork>, ip: String): Boolean =
        networks.any { n -> n.cidr?.let { runCatching { ipInCidr(ip, it) }.getOrDefault(false) } == true }

    /** "192.168.1.0/24" gibi bir IPv4 CIDR aralığında [ip] var mı. Hatalı biçimde false döner. */
    fun ipInCidr(ip: String, cidr: String): Boolean {
        val parts = cidr.trim().split("/")
        if (parts.size != 2) return false
        val prefixLen = parts[1].toIntOrNull() ?: return false
        if (prefixLen !in 0..32) return false
        val networkInt = ipv4ToInt(parts[0]) ?: return false
        val ipInt = ipv4ToInt(ip) ?: return false
        if (prefixLen == 0) return true
        val mask = -1 shl (32 - prefixLen)
        return (networkInt and mask) == (ipInt and mask)
    }

    private fun ipv4ToInt(ip: String): Int? {
        val octets = ip.trim().split(".")
        if (octets.size != 4) return null
        var result = 0
        for (o in octets) {
            val v = o.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            result = (result shl 8) or v
        }
        return result
    }
}
