package com.komuta.merkezi.data.labscope

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Laboratuvar cihaz envanteri, yetkilendirilmiş ağ/IP kapsamı ve denetim kaydı.
 * [com.komuta.merkezi.data.settings.SettingsStore] ile aynı yöntem: SharedPreferences + JSON;
 * yeni bir derleme bağımlılığı (Room, kotlinx.serialization) eklemez.
 *
 * Burada tutulan "yetkilendirme" yalnızca bir kayıttır, bir sahiplik kanıtı değildir — bkz.
 * docs/MARAUDER.md "Uygulamaya konmayanlar".
 */
class LabScopeStore(context: Context) {
    private val prefs = context.getSharedPreferences("komuta_labscope", Context.MODE_PRIVATE)

    private val _devices = MutableStateFlow(loadDevices())
    val devices: StateFlow<List<LabDevice>> = _devices.asStateFlow()

    private val _networks = MutableStateFlow(loadNetworks())
    val networks: StateFlow<List<ScopeNetwork>> = _networks.asStateFlow()

    private val _audit = MutableStateFlow(loadAudit())
    val audit: StateFlow<List<AuditEntry>> = _audit.asStateFlow()

    fun addDevice(label: String, mac: String, note: String = "") {
        val d = LabDevice(UUID.randomUUID().toString(), label.trim(), mac.trim(), note.trim(), System.currentTimeMillis())
        _devices.value = _devices.value + d
        saveDevices()
    }

    fun removeDevice(id: String) {
        _devices.value = _devices.value.filterNot { it.id == id }
        saveDevices()
    }

    fun addNetwork(label: String, ssid: String, cidr: String?) {
        val n = ScopeNetwork(
            UUID.randomUUID().toString(),
            label.trim(),
            ssid.trim(),
            cidr?.trim()?.ifBlank { null },
            System.currentTimeMillis(),
        )
        _networks.value = _networks.value + n
        saveNetworks()
    }

    fun removeNetwork(id: String) {
        _networks.value = _networks.value.filterNot { it.id == id }
        saveNetworks()
    }

    fun isSsidInScope(ssid: String): Boolean = LabScope.isSsidInScope(_networks.value, ssid)
    fun isIpInScope(ip: String): Boolean = LabScope.isIpInScope(_networks.value, ip)

    fun addAudit(sessionId: Int, tool: String, line: String, target: String?, result: AuditResult, detail: String? = null) {
        val entry = AuditEntry(System.currentTimeMillis(), sessionId, tool, line, target, result, detail)
        _audit.value = (listOf(entry) + _audit.value).take(AUDIT_LIMIT)
        saveAudit()
    }

    fun clearAudit() {
        _audit.value = emptyList()
        saveAudit()
    }

    private fun loadDevices(): List<LabDevice> = runCatching {
        val arr = JSONArray(prefs.getString("devices", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            LabDevice(o.getString("id"), o.getString("label"), o.getString("mac"), o.optString("note", ""), o.getLong("at"))
        }
    }.getOrDefault(emptyList())

    private fun saveDevices() {
        val arr = JSONArray()
        _devices.value.forEach { d ->
            arr.put(JSONObject().put("id", d.id).put("label", d.label).put("mac", d.mac).put("note", d.note).put("at", d.addedAt))
        }
        prefs.edit().putString("devices", arr.toString()).apply()
    }

    private fun loadNetworks(): List<ScopeNetwork> = runCatching {
        val arr = JSONArray(prefs.getString("networks", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ScopeNetwork(
                o.getString("id"),
                o.getString("label"),
                o.getString("ssid"),
                if (o.isNull("cidr") || !o.has("cidr")) null else o.getString("cidr"),
                o.getLong("at"),
            )
        }
    }.getOrDefault(emptyList())

    private fun saveNetworks() {
        val arr = JSONArray()
        _networks.value.forEach { n ->
            val o = JSONObject().put("id", n.id).put("label", n.label).put("ssid", n.ssid).put("at", n.addedAt)
            if (n.cidr != null) o.put("cidr", n.cidr) else o.put("cidr", JSONObject.NULL)
            arr.put(o)
        }
        prefs.edit().putString("networks", arr.toString()).apply()
    }

    private fun loadAudit(): List<AuditEntry> = runCatching {
        val arr = JSONArray(prefs.getString("audit", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            AuditEntry(
                o.getLong("ts"),
                o.getInt("sid"),
                o.getString("tool"),
                o.getString("line"),
                if (o.isNull("target") || !o.has("target")) null else o.getString("target"),
                AuditResult.valueOf(o.getString("result")),
                if (o.isNull("detail") || !o.has("detail")) null else o.getString("detail"),
            )
        }
    }.getOrDefault(emptyList())

    private fun saveAudit() {
        val arr = JSONArray()
        _audit.value.forEach { a ->
            val o = JSONObject().put("ts", a.ts).put("sid", a.sessionId).put("tool", a.tool).put("line", a.line).put("result", a.result.name)
            o.put("target", a.target ?: JSONObject.NULL)
            o.put("detail", a.detail ?: JSONObject.NULL)
            arr.put(o)
        }
        prefs.edit().putString("audit", arr.toString()).apply()
    }

    companion object {
        const val AUDIT_LIMIT = 200
    }
}
