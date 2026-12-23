# Marauder Protokol ve Firmware Analizi (pasif)

Bu belge **saldırı kodu içermez ve üretmez**. Amacı, ESP32 Marauder firmware kaynağındaki
(deauth, Evil Twin/Karma, MITM ile ilgili) gerçek davranışları dosya+satır referanslarıyla
belgelemek; bunların karşılığında uygulamamızın hangi **pasif algılama** sinyallerine sahip
olduğunu göstermek; ve nerede bir algılama boşluğu olduğunu açıkça yazmaktır.

Kaynak: `/home/user/justcallmekoko/esp32marauder` (bu oturumdaki salt-okunur klon, `esp32_marauder/`
altı). Satır numaraları bu klonun incelendiği an itibarıyladır; üst akışta değişebilir.

Her bulgu şu üç kategoriden biriyle işaretlidir:
- **[KAYNAK]** — doğrudan firmware kaynağından okunan, satırı gösterilen gerçek davranış.
- **[ÇIKARIM]** — kaynaktaki birden çok bulgudan çıkarılan, makul ama kaynakta tek satırda
  yazmayan sonuç.
- **[DOĞRULANMAMIŞ]** — kaynakta görülmeyen, yalnızca kartın kendi serial çıktısıyla (gerçek
  donanımda) teyit edilebilecek nokta.

## 1. Pasif dinleme mimarisi

**[KAYNAK]** Firmware, ESP-IDF'in "promiscuous mode" API'siyle çalışır: `esp_wifi_set_promiscuous(true)`
+ `esp_wifi_set_promiscuous_rx_cb(&cb)` (`WiFiScan.cpp:3876-3878`, `WiFiScan::setWiFiMode`,
`WiFiScan.h:838`). Bu, kartı normal istemci modundan çıkarıp havadaki **her** 802.11 çerçeveyi
(yalnız kendisine yönelik olanları değil) bir geri çağrıya (`callback`) teslim eder. Dinleme
komutlarımızın hepsi bu mekanizmayı kullanır; hiçbiri pakete müdahale etmez, yalnız okur.

Komut → callback eşleşmesi **[KAYNAK]**:

| Bizim komut (`MarauderTool`, kaynak: `app/.../MarauderTools.kt`) | Firmware tarafı | Callback |
|---|---|---|
| `BEACONS` (`sniffbeacon`) | `WIFI_SCAN_AP` | `beaconSnifferCallback` (`WiFiScan.cpp:9219`) |
| `PROBES` (`sniffprobe`) | `WIFI_SCAN_PROBE` | `beaconSnifferCallback` (aynı fonksiyon, mod dallanması `WiFiScan.cpp:9247`) |
| `PWN` (`sniffpwn`) | `WIFI_SCAN_PWN` | `beaconSnifferCallback` (aynı fonksiyon) |
| `PINESCAN` (`sniffpinescan`) | pineapple tarama modu | `pineScanSnifferCallback` (`WiFiScan.cpp:8358`) |
| `MULTISSID` (`sniffmultissid`) | multi-SSID tarama modu | `multiSSIDSnifferCallback` (`WiFiScan.cpp:8717`) |
| `DEAUTH` (`sniffdeauth`) | `WIFI_SCAN_DEAUTH` | `wifiSnifferCallback` içinde ayrı dal (`WiFiScan.cpp:9567-9598`) |
| `RAW` (`sniffraw`) | genel/diğer modlar | `wifiSnifferCallback` (`WiFiScan.cpp:10530`) |
| `SAE` (`sniffsae`) | EAPOL/SAE dinleme | `eapolSnifferCallback` (`WiFiScan.cpp:10799`) |

## 2. Çerçeve türü ayrımı (802.11 yönetim alt tipleri)

**[KAYNAK]** `wifiSnifferCallback` ham çerçeve türünü ilk baytından (`payload[0]`, frame
control alanı) okur (`WiFiScan.cpp:10550-10567`):

```
payload[0] == 0x80            -> Beacon
payload[0] == 0xA0 || 0xC0    -> Disassociation (0xA0) / Deauthentication (0xC0)
payload[0] == 0x40            -> Probe Request
```

**[KAYNAK] Önemli sınır:** `WIFI_SCAN_DEAUTH` dalı (`WiFiScan.cpp:9567-9598`) bu iki alt tipi
(`0xA0` disassoc, `0xC0` deauth) **tek bir koşulda** (`||`) birleştirir ve ekrana/seri porta
**aynı biçimde** yazar (`"<rssi> Ch: <kanal> <src> -> <dst>"`, `WiFiScan.cpp:9569-9573`) — hangi
alt tipin geldiği metin çıktısında hiç görünmez.

**[ÇIKARIM]** Bizim `MarauderParser.DEAUTH` deseni (`data/marauder/MarauderParser.kt:99-101`,
`MarauderEvent.DeauthFrame`) ve `MarauderData.deauthCount`/`recentDeauth`
(`data/marauder/MarauderData.kt:9-10`) de bu yüzden disassoc ile deauth'u ayırt edemiyor — bu
bizim ayrıştırıcımızın eksikliği değil, **firmware'in kendi metin çıktısının taşıdığı bilginin
sınırı**. Düzeltmek için firmware'in kendisinin ayrı bir alan basması gerekir.

**v1.7.1 (kullanıcının kartı):** `deauthSnifferCallback` de aynı koşulu kullanır
(`payload[0] == 0xA0 || 0xC0`) ve alt tipi yazmaz; satır `RSSI: … Ch: … BSSID: <kaynak> -> <hedef>` biçimindedir.
Uygulama bu kısıtı sonuç ekranında da belirtir.

## 3. Deauthentication — saldırı tarafı (yalnız kaynak incelemesi, UYGULANMADI)

**[KAYNAK]** `CommandLine.cpp:1334-1380`, `ATTACK_CMD` + `ATTACK_TYPE_DEAUTH` dalı. Dört mod:

1. **Hedef belirtilmezse**: `wifi_scan_obj.dst_mac = "ff:ff:ff:ff:ff:ff"` — broadcast
   (`CommandLine.cpp:1336-1338`).
2. **`-d <mac>` ile hedef MAC verilirse**: o MAC'e gönderilir (`CommandLine.cpp:1340-1343`).
3. **`-c` ile istasyon listesi verilirse**: `WIFI_ATTACK_DEAUTH_TARGETED`, taranan istasyon
   listesindeki her cihaza (`CommandLine.cpp:1345, 1363-1366`).
4. **`-s <mac>` ile kaynak (gönderen) MAC sahteleştirilirse**: `WIFI_ATTACK_DEAUTH_MANUAL`
   (`CommandLine.cpp:1366-1379`) — çerçevenin "kimden geldiği" alanı da taklit edilir.

**[ÇIKARIM]** Hiçbirinde bir kimlik doğrulama/el sıkışma adımı yoktur: komut, önceden pasif
taramayla toplanmış bir AP/istasyon listesinden (`wifi_scan_obj.filterActive()`,
`CommandLine.cpp:1347-1350`) seçilen bir hedefe doğrudan 802.11 yönetim çerçevesi gönderir. Bu,
daha önceki değerlendirmemizde `JOIN`'in WPA el sıkışmasıyla karşılaştırdığımız asimetriyi
kaynaktan tam olarak doğrular. **Bu dört modun hiçbiri uygulamamızda yoktur** (`MarauderTools.kt`
komut listesinde `attack`/`ATTACK_CMD` karşılığı yok).

## 4. Deauthentication — algılama tarafı (uygulamada VAR)

`DEAUTH` aracı → `sniffdeauth` → `WiFiScan.cpp:9567-9598`. Bizim tarafta:
`MarauderParser.kt:99-101` (regex `DEAUTH`), `MarauderData.kt:9-10,51`
(`deauthCount`, `recentDeauth`, en fazla 30 kayıt), ekranda `MarauderScreen.kt` SONUÇ sekmesi
("⚠ Bağlantı kesme çerçevesi görüldü").

**[DOĞRULANMAMIŞ]** Algılama yalnızca "bir deauth/disassoc çerçevesi havada görüldü" diyor;
*kimin kime* gönderdiğini ayırt etmiyor (kendi ağınız mı, komşu ağ mı) — kaynak+hedef MAC'leri
gösteriliyor ama kapsam/filtre yok. Gerçek kullanımda yoğun bir ortamda çok sayıda meşru
deauth (ör. bir istemcinin kendi isteğiyle ayrılması) ile saldırı ayırt edilemeyebilir; bu,
gerçek donanımda gözlemlenmeden kesinleştirilemez.

## 5. Evil Twin / Karma / Pineapple — saldırı tarafı (yalnız kaynak incelemesi, UYGULANMADI)

**[KAYNAK]** Firmware'de "Evil Twin" diye adlandırılmış ayrı bir komut yok; en yakın karşılığı
iki ayrı mekanizmanın birleşimi:

1. **`karma -p <index>`** (`CommandLine.cpp:1058-1073`, `KARMA_CMD`): seçilen bir SSID listesini
   kullanıp `WIFI_SCAN_EVIL_PORTAL` modunu başlatır — yani "karma" saldırısı, cihazların aradığı
   (probe request'lerde görülen) ağ adını geri yayınlayarak onları kandırıp kendine bağlatma
   tekniğidir (klasik "Pineapple" tekniği).
2. **`evilportal`** (`CommandLine.h:81-82,169`, `EvilPortal.cpp`): sahte AP açılınca üzerinde
   çalışan **yerel bir HTTP sunucusu**. `EvilPortal::setupServer()` (`EvilPortal.cpp:86-135`):
   - Captive-portal algılama adreslerini (`/hotspot-detect.html`, `/generate_204`, `/gen_204`,
     `/ncsi.txt`, … — işletim sistemlerinin "internete bağlı mıyım" testi yaptığı adresler,
     `EvilPortal.cpp:97-105`) kendi sahte giriş sayfasına yönlendirir — bu, telefonun otomatik
     "WiFi girişi gerekiyor" bildirimini tetikler.
   - `/get` adresi `email`/`password` GET parametrelerini okuyup saklar (`EvilPortal.cpp:116-131`)
     — yani bu bir **kimlik bilgisi toplama (phishing) sayfası**, ağ trafiğine müdahale eden bir
     mekanizma değil.

**[ÇIKARIM] Önemli netleştirme:** Bu mekanizma **ARP sahteciliği, trafik yönlendirme veya paket
enjeksiyonu içermiyor** — yalnızca kendi kapalı erişim noktasında bir web formu sunuyor. Yani
firmware'in "Evil Twin" karşılığı, ağ katmanında bir MITM değil, **kimlik avı amaçlı sahte giriş
sayfasıdır**. `karma`/`evilportal` komutlarının hiçbiri uygulamamızda yoktur.

## 6. Evil Twin / Pineapple — algılama tarafı (uygulamada VAR)

### 6.1 OUI tabanlı şüpheli üretici tespiti (`PINESCAN`)

**[KAYNAK]** `pineScanSnifferCallback` (`WiFiScan.cpp:8358`), yakalanan her beacon'da
(`payload[0]==0x80`) kaynak MAC'in ilk 3 baytını (OUI) sabit bir listeyle karşılaştırır
(`WiFiScan.cpp:8286-8304`, `suspicious_vendors[]`):

| Üretici | Koşul | OUI(lar) |
|---|---|---|
| Alfa Inc | yalnız açık ağda şüpheli | `00:C0:CA` |
| Orient Power Home Network Ltd (Pineapple MK7) | her zaman şüpheli | `00:13:37` |
| Shenzhen Century Xinyang | yalnız açık ağda | `1C:BF:CE` |
| IEEE Registration Authority | yalnız açık ağda | `0C:EF:AF` |
| Hak5 (yerel idareli adres) | yalnız şifrelide | `02:C0:CA`, `02:13:37` |
| MediaTek Inc | her zaman | 4 OUI |
| Panda Wireless Inc | her zaman | 2 OUI |

Ayrıca kapasite alanı (`capab_info == 0x0001`) ve "tag+capability" kombinasyonu da ayrı bir
şüpheli-işaret olarak değerlendirilir (`WiFiScan.cpp:8395-8398`, tespit etiketleri
`"SUSP_OUI"` / `"TAG+SUSP_CAP"`, `WiFiScan.cpp:8576,8578`).

Bizim tarafta: `MarauderParser.PINE` (`MarauderParser.kt:210`), `MarauderEvent.Pineapple`
(`MarauderParser.kt:13`), ekranda "⚠ Pineapple şüphesi" (`MarauderScreen.kt`). İki etiket de
(`SUSP_OUI`, `TAG+SUSP_CAP`) artık test edilmiş durumda (bkz. §8).

**[ÇIKARIM]** Bu bir **imza/OUI eşleştirmesi**, davranışsal bir tespit değil: listedeki üreticiye
ait gerçek, meşru bir cihaz (ör. gerçek bir Alfa adaptörü) da "şüpheli" işaretlenir (yanlış
pozitif riski kaynakta zaten üstü kapalı kabul edilmiş durumda — OUI listesi "mutlak kanıt" değil
"gösterge" olarak tasarlanmış).

### 6.2 Aynı MAC'ten çok SSID (sahte ikiz/karma belirtisi, `MULTISSID`)

**[KAYNAK]** `multiSSIDSnifferCallback` (`WiFiScan.cpp:8717`), her beacon'ın kaynak MAC'ini ve
SSID'sinin basit bir karma (hash) değerini tutar (`WiFiScan.cpp:8749-8757`, 5-bit kaydırmalı
toplam). Aynı MAC'ten **`MULTISSID_THRESHOLD` (= 3, `WiFiScan.h:201`) farklı SSID** görülünce
o MAC "confirmed multi-SSID" listesine taşınır.

**[ÇIKARIM]** Bu, hem klasik "karma/Pineapple" saldırısının (çok sayıda sahte SSID yayınlama)
hem de bazı meşru çok-SSID cihazların (bir ESP32'nin kendi test amaçlı AP'leri, bazı kurumsal
çoklu-BSSID erişim noktaları) ortak belirtisidir — eşik 3 olduğu için düşük eşiktir, yanlış
pozitif ihtimali kaynak koddan da anlaşılıyor (ama gerçek donanımda ölçülmedi).

Bizim tarafta: `MarauderParser.MULTI`, `MarauderEvent.MultiSsid`, ekranda "⚠ Çok ağ adlı cihaz".

### 6.3 Pwnagotchi tespiti (ilişkili ama farklı bir iz)

**[KAYNAK]** `beaconSnifferCallback` içinde sabit bir hedef MAC karşılaştırması var:
`target_mac = {0xde,0xad,0xbe,0xef,0xde,0xad}` (`WiFiScan.cpp:9258`) — pwnagotchi topluluğunun
mesh-reklam (advertisement) beacon'larında kullandığı bilinen sabit kaynak adresi. Eşleşirse
`processPwnagotchiBeacon()` (`WiFiScan.cpp:8232`) çağrılır: beacon gövdesindeki JSON'u
(`{"name":...,"pwnd_tot":...,"policy":{"deauth":...},"uptime":...}`) ayrıştırıp adı ve "pwnd"
sayacını yazdırır (`WiFiScan.cpp:8254-8277`).

**[ÇIKARIM]** Bu, "deauth/evil-twin saldırısı yapan bir cihaz" değil, **bölgedeki bir pwnagotchi
cihazının kendini tanıtması** — yani bir saldırı göstergesi değil, bir keşif/envanter bilgisi.
Burada not edilmesinin sebebi: aynı callback ailesinde olduğu ve "WiFi Geliştirme Kartı"
ekranında yan yana göründüğü için karıştırılmaması gerekiyor.

Bizim tarafta: `MarauderParser` `PWN` dalı (`MarauderParser.kt:108-118`), `MarauderEvent.Pwnagotchi`.

### 6.4 Algılama boşluğu (dürüstçe belirtilmeli)

**[ÇIKARIM]** Firmware'in `karma`/`evilportal` saldırısına özgü **doğrudan bir algılama sinyali
yok** — ne firmware'in kendisinde (grep: `karma`/`evilportal` metinleri yalnız saldırı tarafında
geçiyor, bir "evil portal algılandı" sayacı/komutu bulunamadı) ne bizim uygulamamızda. §6.1 ve
§6.2'deki OUI ve çoklu-SSID tespitleri **dolaylı** göstergelerdir; aktif bir captive-portal'ın o an
çalıştığını doğrudan söylemezler. Bu, `WifiAttackToolsScreen`'deki "Sahte İkiz" öğesinin
Marauder'daki MULTISSID/PINESCAN araçlarına yönlendirilmesinin neden **kısmi** bir karşılık
olduğunu açıklıyor; tam karşılık yok.

## 7. MITM

**[KAYNAK] Negatif bulgu, kaynakla doğrulandı:** `esp32marauder` kaynağında "mitm", "arp spoof"
veya "arpspoof" dizgisi aranan tüm `.cpp`/`.h` dosyalarında **tek bir eşleşme bulunamadı**
(`BlerpCheck.cpp:107`'deki tek sonuç, BLE eşleştirme bağlamında "no MITM" yani "MITM koruması
**yok**" anlamında bir yorum satırı — saldırı özelliği değil). Firmware'de ARP sahteciliği,
trafik yönlendirme/yakalama veya SSL soyma gibi bir ağ-katmanı MITM modülü **yoktur**.

**[ÇIKARIM]** Kart tarafında MITM'e ait bir algılama sinyali de yoktur. Araya girme belirtileri bu yüzden
telefonda denetlenir: **WiFi ▸ Ağ Güvenlik Kontrolü** (`data/net/NetworkGuard.kt`) ağ geçidi/DNS değişimini,
giriş sayfasını ve aynı adlı açık/parolalı ağları gösterir. ARP sahteciliği Android kısıtı yüzünden
görülemez (bkz. `MARAUDER.md`, "Ağ güvenlik kontrolü").

## 8. Test kapsamı — doğrulanan ve eksik

| Konu | Önce | Şimdi |
|---|---|---|
| Deauth/disassoc ayrıştırma (`sniffdeauth`) | ✔ sentetik veri (`MarauderParserTest.deauthVeSae`) | değişmedi |
| Pineapple — `SUSP_OUI` etiketi | ✔ | değişmedi |
| Pineapple — `TAG+SUSP_CAP` etiketi | **eksikti** | ✔ eklendi: `MarauderParserTest.pinescanEtiketVeYetenekBayragiDaAyristirilir`, yeni sentetik kayıt `sniffpinescan_tagcap.txt` |
| MultiSSID eşiği (3 farklı SSID) | ✔ sentetik veri (`algilayicilar`) | değişmedi |
| Pwnagotchi JSON ayrıştırma | ✔ sentetik veri (`algilayicilar`) | değişmedi |
| Paket sayaçları (`sniffraw`) | ✔ sentetik veri (`paketSayaclari`) | değişmedi |

**Hâlâ eksik, ek test gerektiren ama bu turda eklenmeyen (gerekçeli):**

- **Disassoc(0xA0) vs deauth(0xC0) ayrımı**: Eklenmedi çünkü §2'de kanıtlandığı gibi bu bizim
  ayrıştırıcımızın değil, firmware'in metin çıktısının sınırı — Kotlin tarafında test edilecek
  bir dallanma yok. Gerçek donanımda, firmware'in kendisi güncellenip iki alt tipi ayrı yazarsa
  o zaman ayrıştırıcıya yeni bir alan eklenip test edilebilir.
- **OUI listesindeki her üreticinin ayrı ayrı doğrulanması**: Bu, firmware'in kendi iç mantığı
  (bizim kodumuzda yok, yalnız metni okuyoruz) — anlamlı bir Kotlin testi üretmiyor.
- **Gerçek RF ortamında yanlış pozitif oranı** (OUI/çoklu-SSID eşiklerinin pratikte ne sıklıkla
  meşru cihazlara takıldığı): yalnız gerçek donanım + gerçek ortamda ölçülebilir, sentetik veriyle
  taklit edilemez.

## 9. Sonraki geliştirme için somut öneriler

1. **Pwnagotchi `uptime`/`policy.deauth` alanları USB'den gelmiyor, eklenemez**: Firmware bu
   alanları yalnız `#ifdef HAS_SCREEN` altında kartın **kendi ekran arabelleğine**
   (`display_obj.queueLine(...)`) yazıyor (`WiFiScan.cpp:8266-8273`); `Serial.print` ile yalnız
   `name` ve `pwnd_tot` gönderiliyor (`WiFiScan.cpp:8254-8259`). Bizim köprümüz Flipper'ın
   USB-UART hattını (yani `Serial`'ı) okuyor, kartın kendi TFT arabelleğini değil — yani
   `MarauderParser.kt:108-118`'in yalnız `name`/`pwnd_tot` ayrıştırması bir eksiklik değil,
   **USB üzerinden zaten ulaşmayan veriyi ayrıştıramamanın** doğal sonucu. Öneri yerine düzeltme:
   önceki raporda bunu "geliştirilebilir" gibi sunmuşsam yanlıştı.
2. **MultiSSID/Pinescan eşiklerini kullanıcıya göster**: Şu an sabit (3, OUI listesi) ve
   kullanıcıya hiç belirtilmiyor; SONUÇ ekranında "neden şüpheli işaretlendi" (OUI mi, eşik mi)
   bilgisi gösterilirse yanlış pozitif değerlendirmesi kullanıcı için daha anlaşılır olur.
3. **LabScope denetim kaydına "pasif algılama olayı" da eklenebilir** (yalnız JOIN/PORT_SCAN değil,
   deauth/pineapple/multissid tespitleri de laboratuvar oturumunun bir parçası olarak kaydedilir) —
   isterseniz ayrı bir görev olarak değerlendirebilirim.
4. **Evil Twin algılama boşluğu (§6.4)**: Firmware'de karşılığı olmadığı için bizim tarafta da
   Marauder üzerinden yeni bir algılama yazılamaz (telefon tarafındaki kısmi kontrol için §7); kullanıcıya bu boşluğu açıkça gösteren bir not zaten
   `WifiAttackToolsScreen`'de var — bu belge o notun kaynağını teyit ediyor, değişiklik gerekmiyor.

## 10. Donanım durumu

**Bu belgedeki algılama davranışları gerçek donanımda test edilmedi** (yalnız USB bağlantısı ve sürüm okuma gözlendi). Bu belgedeki her [KAYNAK] bulgusu firmware kaynak kodundan,
her test §8'deki sentetik veriden gelir. Hiçbir iddia gerçek bir Marauder kartından, gerçek bir
pineapple/karma cihazından ya da gerçek bir pwnagotchi'den alınmış canlı veriyle doğrulanmadı.
