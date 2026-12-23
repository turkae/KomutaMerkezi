package com.komuta.merkezi.data.labscope

import com.komuta.merkezi.data.marauder.MarauderRequest
import com.komuta.merkezi.data.marauder.MarauderRequests
import com.komuta.merkezi.data.marauder.MarauderSession

/**
 * Pasif analiz ile ağ tanılamayı (JOIN/PORT_SCAN) ayrı yollardan yönetir; ikincisini yalnızca
 * [LabScopeStore]'daki yetkilendirilmiş kapsamla eşleşen hedeflere gönderir, tümünü denetim
 * kaydına yazar. [MarauderSession]'ı sarmalar, onu değiştirmez: yeni 27 komutun hiçbirinin
 * davranışı burada değişmez, yalnızca JOIN/PORT_SCAN bu katmandan geçmeye başlar.
 *
 * "Oturum": her fiziksel bağlanma (USB takılıp [MarauderSession.connect] bağlandığında) kendi
 * [sessionId]'ini alır; kopup yeniden bağlanma yeni bir kimlik verir, denetim kaydında ayırt edilir.
 */
class LabScopeGateway(
    private val session: MarauderSession,
    private val store: LabScopeStore,
) {
    sealed interface Result {
        data object Sent : Result
        data class Blocked(val reason: String) : Result
    }

    /** Şu an geçerli oturum kimliği: [MarauderSession.generationId]. Her gerçek bağlanma/kopma ve
     * yeniden bağlanma denemesinde artar — bu nesne her erişimde yeniden kurulsa da (bkz.
     * AppContainer.labScope) kaynağı session'ın kendisi olduğu için kaybolmaz. */
    val sessionId: Int
        get() = session.generationId

    /** Dinleme/algılama/liste/kart komutları: kapsam kontrolü yok, yalnızca denetime yazılır. */
    fun sendPassive(request: MarauderRequest) {
        store.addAudit(sessionId, request.tool.command, request.secretShown, target = null, result = AuditResult.SENT)
        session.send(request)
    }

    /** `join -a <index> -p ****`. [ssid], ekranda o anda listelenen gerçek ağ adıdır (apIndex'in
     * kendisi değil) — kapsam, isme göre kontrol edilir. */
    fun joinNetwork(apIndex: Int, ssid: String, password: String): Result {
        if (!session.state.value.linked) {
            return Result.Blocked("Karta bağlı değil: önce KURULUM'dan bağlanın")
        }
        if (!store.isSsidInScope(ssid)) {
            store.addAudit(sessionId, "join", "join -a $apIndex", target = ssid, result = AuditResult.BLOCKED)
            return Result.Blocked("\"$ssid\" yetkilendirilmiş ağ listesinde değil. Önce KAPSAM sekmesinden ekleyin")
        }
        val request = try {
            MarauderRequests.join(apIndex, password)
        } catch (e: IllegalArgumentException) {
            store.addAudit(sessionId, "join", "join -a $apIndex", target = ssid, result = AuditResult.ERROR, detail = e.message)
            return Result.Blocked(e.message ?: "Geçersiz parola")
        }
        store.addAudit(sessionId, request.tool.command, request.secretShown, target = ssid, result = AuditResult.SENT)
        session.send(request)
        return Result.Sent
    }

    /** `portscan -a -t <index>`. [ip], seçilen IP listesi satırının gerçek adresidir. */
    fun portScan(ipIndex: Int, ip: String): Result {
        if (!session.state.value.linked) {
            return Result.Blocked("Karta bağlı değil: önce KURULUM'dan bağlanın")
        }
        if (!store.isIpInScope(ip)) {
            store.addAudit(sessionId, "portscan", "portscan -a -t $ipIndex", target = ip, result = AuditResult.BLOCKED)
            return Result.Blocked("\"$ip\" yetkilendirilmiş IP aralığında değil. Önce KAPSAM sekmesinden bir CIDR ekleyin")
        }
        val request = MarauderRequests.portScan(ipIndex)
        store.addAudit(sessionId, request.tool.command, request.secretShown, target = ip, result = AuditResult.SENT)
        session.send(request)
        return Result.Sent
    }
}
