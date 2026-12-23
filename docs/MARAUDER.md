# WiFi Devboard + ESP32 Marauder entegrasyonu

**Durum: gerçek donanımda denenmedi.** Aşağıdakiler kaynak kodundan doğrulandı; ayrıştırıcı ve oturum
mantığı sahte seri hatla test edildi.

## Haberleşme yolu

```
Telefon (USB host) ──USB kablosu──> Flipper Zero ──başlık pinleri──> WiFi Devboard (ESP32-S2)
   uygulama              CDC seri     GPIO > USB-UART Bridge   UART0         Marauder
```

```
   FLIPPER ZERO başlığı                         WiFi DEVBOARD (ESP32-S2, UART0)
   ┌──────────────────┐                         ┌──────────────────┐
   │ 13  PB6  TX  ────┼────────────────────────>│ GPIO44  RX       │
   │ 14  PB7  RX  <───┼─────────────────────────┼─ GPIO43  TX      │
   │ 8/11/18  GND ────┼─────────────────────────┼─ GND             │
   │ 9        3V3 ────┼────────────────────────>│ 3V3  (*)         │
   └──────────────────┘                         └──────────────────┘
   (*) 3V3 ve GND pin numaraları resmî şemadan doğrulanmadı.
```

### Kaynak referansları

| Bilgi | Kaynak | Güven |
|---|---|---|
| Flipper 13 = PB6 = USART TX, 14 = PB7 = USART RX | `flipperzero-firmware` `targets/f7/furi_hal/furi_hal_resources.c` 119-127, `furi_hal_resources.h` 196-199, `documentation/ExpansionModules.md` (USART 13/14) | kaynak kodu |
| Köprü açılışta 115200, sonra USB'nin istediği hız | `applications/main/gpio/usb_uart_bridge.c` 133 ve 153-155; sahne ayarı `scenes/gpio_scene_usb_uart.c` (`uart_ch = 0`, `baudrate = 0`) | kaynak kodu |
| Marauder konsolu 115200 | `ESP32Marauder` `esp32_marauder.ino` 338 (`Serial.begin(115200)`) | kaynak kodu |
| Devboard UART0: TX 43, RX 44 | `blackmagic-esp32-s2` `main/usb-uart.c` 11-12 | kaynak kodu |
| Kart üzerinde 43→14, 44←13 bağlantısı | [UberGuidoZ GPIO rehberi](https://github.com/UberGuidoZ/Flipper/blob/main/GPIO/ReadMe.md), [magikh0e](https://magikh0e.pl/pubHardwareHacking/flipper-esp32-wifi.html) (3V3: pin 9, GND: pin 11) | **üçüncü taraf** |
| Resmî devboard elektrik şeması | `docs.flipper.net` bu geliştirme ortamından açılamadı | **doğrulanmadı** |

- Kart başlığa doğrudan takılır; ayrı kablo gerekmez, GND başlık üzerinden ortaktır.
- Mantık seviyesi iki tarafta da 3,3 V (STM32WB55 ve ESP32-S2): seviye dönüştürücü gerekmez.
- Seri ayar 115200 8N1. Köprü "Host" hız modunda USB'den gelen ayarı kullanır.
- Telefon USB host olmalı: USB-C – USB-C veri kablosu ya da OTG adaptörü.
- Flipper'ın USB'si bir RPC oturumundayken köprü açılmaz ("Connection Is Active!"). Bu yüzden köprüyü
  açarken Flipper'a **Bluetooth** ile bağlı olunmalı ya da hiç bağlı olunmamalı.
- Kartın kendi USB-C girişi bu yol için kullanılmaz: Flipper derlemesinde USB CDC açık değil, Marauder
  konsolu UART0'dadır.

Kaynaklar: `flipperdevices/flipperzero-firmware` (`applications/main/gpio/usb_uart_bridge.c`,
`scenes/gpio_scene_usb_uart.c`, `scenes/gpio_scene_start.c`, `applications/services/rpc/rpc_cli.c`),
`flipperdevices/blackmagic-esp32-s2` (`main/usb-uart.c`: TX 43, RX 44),
`justcallmekoko/ESP32Marauder` v1.22.0, commit 5534e23 (`configs.h`, `CommandLine.cpp`, `WiFiScan.cpp`).

## Ön koşul: kartta Marauder

Devboard fabrikadan Blackmagic yazılımıyla gelir. Marauder'ın "Flipper Zero WiFi Dev Board" derlemesi
ayrıca yüklenmelidir (uygulama yazılım yüklemez). Yüklendiğinde Blackmagic'in WiFi/HTTP arayüzü
(uygulamadaki **WiFi Geliştirme Kartı** ekranı) çalışmaz; Blackmagic'i geri yükleyince Marauder ekranı
çalışmaz.

## Komutlar

Her komut tek satır gönderilir (`\n`). Kart önce `#<komut>` yankısı basar; 3 sn içinde gelmezse "Yanıt yok"
gösterilir. Akış komutlarından önce `stopscan` gönderilir (Marauder meşgulken yeni taramayı yok sayar).

| Ekrandaki ad | Gönderilen | Beklenen satır biçimi |
|---|---|---|
| Kart bilgisi | `info` | `Version: v…`, `Hardware: …`, `Station MAC: …` |
| Ağ ve cihaz tara | `scanall` | `-42 Ch: 6 <bssid> ESSID: <ad> 11 04`, `1: ap: <mac> -> sta: <mac>` |
| Ağ yayınlarını dinle | `sniffbeacon` | `-50 Ch: 1 <bssid> ESSID: <ad>` |
| Aranan ağları dinle | `sniffprobe` | `-55 Ch: 6 Client: <mac> Requesting: <ad>` |
| WPA3 el sıkışmasını izle | `sniffsae` | `<mac> -> <mac> [ACT: …] Frame Len: n` |
| Paket analizi | `sniffraw` | `Mgmt: n`, `Data: n`, `Beacon: n`, `Deauth: n`, `EAPOL: n`, `RSSI: a - b` |
| Bağlantı kesme saldırısı algıla | `sniffdeauth` | `-48 Ch: 6 <mac> -> <mac>` |
| Pineapple algıla | `sniffpinescan` | `MAC: … CH: n RSSI: n DET: … SSID: …` |
| Sahte ikiz belirtisi algıla | `sniffmultissid` | `MAC: … CH: n RSSI: n SSIDs: n SSID: …` |
| Pwnagotchi algıla | `sniffpwn` | `Name: …` + `Pwnd #: n` |
| Ağ / cihaz / aranan ağ / IP listesi | `list -a`, `-c`, `-p`, `-x`, `-m`, `-i` | `[0][CH:6] <ad> -42`, `[0] <ip>` … |
| Ağa bağlan | `join -a <n> -p "<parola>"` | `IP address: …` / `Could not connect…` |
| Cihaz bul | `pingscan`, `arpscan` | her satır bir IP |
| Port tara | `portscan -a -t <n>` | `<ip>: <port>` |
| Kanal | `channel`, `channel -s <n>` | `<n>` |
| Hareket algılama | `csimotion start <n>` / `status` / `recalibrate` | `CSI motion \| state=… \| motion=…` |
| Durdur / ağdan ayrıl | `stopscan`, `stopscan -f` | `Stopping WiFi tran/recv` |
| Listeleri temizle / yeniden başlat | `clearlist -a`, `-c`, `reboot` | — |

`join` parolayı kartın ayarlarına kaydeder (Marauder'ın davranışı). Uygulama kaydında parola gizlenir.

### v1.7.1 (kullanıcının kartı) farkları

Yukarıdaki tablo yeni sürümün (v1.22.0) biçimidir. `v1.7.1` etiketindeki kaynakla karşılaştırma:

| Konu | v1.7.1 |
|---|---|
| `scanall` | `RSSI: -42 Ch: 6 BSSID: <mac> ESSID: <ad>`; yetenek baytları ayrı `Beacon: 11 04 …` satırında |
| `sniffbeacon` | `RSSI: -50 Ch: 1 BSSID: <mac> ESSID Len: 7 ESSID: <ad>` |
| `sniffprobe` | `RSSI: -48 Ch: 6 Client: <mac> Requesting: <ad>` |
| `sniffdeauth` | `RSSI: -40 Ch: 6 BSSID: <mac> -> <mac>` |
| `channel` | `Current channel: 6` / `Set channel: 6` |
| `sniffpwn` | `Pwnagotchi Name: …` + `Pwnd Totals: n` |
| Olmayan komutlar | `sniffsae`, `arpscan`, `list -p/-x/-m`, `csimotion` — ekranda "kartta yok" gösterilir, gönderilmez |

Uygulama 1.0.66 ve öncesi `RSSI:`/`BSSID:` ön ekli satırları tanımıyordu; iki biçim de artık ayrıştırılıyor.

## Algılama sonuçları ne demek

| Ekrandaki uyarı | Firmware ölçütü | Yanlış alarm olabilir mi |
|---|---|---|
| Pineapple şüphesi · `SUSP_OUI` | MAC'in ilk 3 baytı listedeki üreticilerden (bazıları yalnız açık ya da yalnız parolalı ağda) | Evet: MediaTek gibi yaygın çipler sıradan cihazlarda da var |
| Pineapple şüphesi · `TAG+SUSP_CAP` | Yetenek alanı `0x0001` ve beacon'da yalnız ad + kanal | Evet, az rastlanır |
| Çok ağ adlı cihaz | Aynı MAC'ten en az 3 farklı ad (sayaç 3'te durur) | Evet: bazı cihazlar tek MAC ile çok ad yayınlar |
| Bağlantı kesme çerçevesi | Deauth (0xC0) **ya da** disassoc (0xA0); çıktı ikisini ayırmaz | Evet: tek tük çerçeve olağandır |

`Stopping … detection until scan is restarted` satırı listenin dolduğunu bildirir; yeni bulgu için taramayı
yeniden başlatın.

## Ağ güvenlik kontrolü (karttan bağımsız)

**WiFi ▸ Ağ Güvenlik Kontrolü** (MITM Sınama satırından da açılır). Telefonun tarama sonucu ve kendi
bağlantı ayarları okunur, paket gönderilmez.

| Denetlenen | Yakalayabildiği | Yakalayamadığı |
|---|---|---|
| Aynı ad hem açık hem parolalı | Parolasız sahte ikiz | Aynı parolayla/aynı güvenlikle kurulmuş kopya |
| Aynı adda farklı üretici | Zayıf işaret | MAC'i kopyalanmış sahte ikiz; mesh ağlarında yanlış alarm |
| Kayıtlı referansa göre geçit / DNS | Farklı ağ ayarı dağıtan araya girme ya da sahte nokta | Aynı geçit IP'siyle ARP sahteciliği |
| Giriş sayfası (captive portal) | Parola isteyen sahte portal olasılığı | Portal göstermeyen sahte nokta |

**Kalan boşluk:** Android 10+ uygulamalara ağ geçidinin MAC adresini vermez, bu yüzden ARP sahteciliği
telefondan görülemez. Sertifika/trafik denetimi de yapılmaz.

## Donanım nedeniyle devboard'da olmayanlar

| Marauder özelliği | Neden |
|---|---|
| Bluetooth tarama / izleyici algılama (`sniffbt`, `sniffskim`, …) | ESP32-S2'de Bluetooth radyosu yok; derlemede `HAS_BT` kapalı |
| Wardrive, GPS komutları | GPS modülü gerekir |
| Kayıtları karta yazma (pcap) | SD kart modülü gerekir |
| 5 GHz | ESP32-S2 yalnız 2,4 GHz |

## Uygulamaya konmayanlar

`attack` (deauth, beacon/probe spam, rickroll, …), `evilportal`, `karma`, PMKID toplama, BLE spam/taklit
komutları gönderilmez. Bu teknik bir engel değil, bilinçli karardır: başkalarının bağlantısını kesen,
onları kandıran ya da parola ele geçiren işlevler bu projede yazılmıyor. Karşılığında algılama araçları
(deauth, Pineapple, sahte ikiz belirtisi) eklendi.

Bu madde menüyü gizlemek için kullanılmadı: **WiFi ▸ Saldırı Araçları** ekranı AION Z Pro'daki orijinal
saldırı menüsünün her öğesini (Bağlantı Kesme'nin 4 modu, Toplu Ağ Yayını, Talep Spam, Aranan Ağları
Yayınla, Sahte İkiz, MITM Sınama) adıyla, ne işe yaradığıyla ve "UYGULANMADI — bilinçli karar" durumuyla
listeler; her öğe (MITM Sınama hariç — henüz karşılığı yok) dokunarak gerçek algılama aracına götürür.

Bu karar bir hesap/yetkilendirme onayına (ör. harici bir "doğrulanmış araştırmacı" programına) bağlı
değildir ve öyle bir onayla değişmez: nedeni teknik — `JOIN`/`PORT_SCAN`'in önünde gerçek bir protokol
kapısı (WPA el sıkışması) varken, deauth/beacon-spam/evil-twin/MITM'in önünde hiçbir kimlik doğrulama
adımı yoktur (doğrulandı: `esp32marauder` `CommandLine.cpp`, `ATTACK_TYPE_DEAUTH` hiçbir el sıkışma
geçmeden pasif taramadaki bir hedefe gönderilir). Gönderilen RF çerçevesi uygulamanın iç kaydından
bağımsız olarak menzildeki her cihaza ulaşır; bu nedenle aşağıdaki LabScope kapsam kaydı da bu dört
tekniği (deauth, beacon/probe spam, evil twin, MITM) kapsamaz ve kapsayamaz.

## Laboratuvar kapsamı (LabScope)

`data/labscope/` — JOIN ve PORT_SCAN'in hangi hedeflere gönderileceğini sınırlayan, denetlenebilir bir
katman. Marauder ▸ **KAPSAM** sekmesinden yönetilir.

| Bileşen | Ne yapar | Ne kanıtlamaz |
|---|---|---|
| Yetkilendirilmiş ağlar | SSID (ve isteğe bağlı bir CIDR) kaydeder; `JOIN` yalnızca listede olan SSID'ye, `PORT_SCAN` yalnızca kayıtlı bir CIDR'a düşen IP'ye gönderilir | SSID/CIDR'ın gerçekten kullanıcıya ait olduğunu — bu bir kayıt, bir sahiplik kanıtı değil |
| Laboratuvar cihaz envanteri | Etiket + MAC kaydı, yalnız iz/kayıt amaçlı | Kapsam kararını etkilemez |
| Denetim kaydı | Her JOIN/PORT_SCAN girişimini (gönderildi/kapsam dışı engellendi) zaman, oturum kimliği ve hedefle kaydeder, son 200 kayıt tutulur | — |
| Oturum kimliği | `MarauderSession.generationId`: her gerçek bağlanma/kopma/yeniden bağlanma denemesinde artan sayaç | — |

`LabScopeGateway`, `MarauderSession`'ı sarar, değiştirmez: diğer 25 komut hâlâ doğrudan gider (yalnız
denetime yazılır), yalnız `JOIN`/`PORT_SCAN` kapsam kontrolünden geçer. Kapsamda hiçbir ağ/IP yokken
varsayılan **kapalı**dır (hiçbir hedefe gönderilmez). Karttan bağlantı kesilirse (USB çıkması, hata,
kopma) kapsam kontrolü de dahil hiçbir JOIN/PORT_SCAN gönderilmez; yarım kalmış parola/kapsam-ekleme
girişi güvenle iptal edilir.

## Bağlantı ve komut kuralları

| Konu | Davranış |
|---|---|
| USB izni | Yalnız kullanıcı bağlanmak istediğinde ya da kablo yeniden takıldığında sorulur. Reddedilirse durum "USB izni yok" olur, "İzin iste ve yeniden dene" seçilene kadar tekrar sorulmaz. |
| Kablo çıkması | Port, alıcılar ve o bağlantının bütün işleri kapatılır. Durum "Kablo bekleniyor"; 10 dakika içinde takılırsa yeniden bağlanılır (açılamazsa en fazla 3 deneme). |
| Yeniden bağlanma | Yalnız el sıkışma (`stopscan`, `info`) gönderilir. Yarım kalan ya da çalışan komut tekrar gönderilmez. |
| Tek bağlantı | İkinci bağlan / kes isteği etkisizdir; eski port kapanmadan yenisi açılmaz. |
| Tek komut | Yankısı beklenirken gelen dokunuş kuyruğa alınmaz, reddedilir. |
| Kesme | Başladığı anda yeni yazma yapılmaz; başlamış yazma (en çok 1 sn) bitince port bırakılır. |
| Yanıt eşleştirme | Veri ancak kartın `#komut` yankısından sonra o komuta yazılır; eski bağlantının baytları yok sayılır. |
| Zaman aşımı | 3 sn içinde yankı yoksa "Yanıt yok" ve kontrol listesi gösterilir. |

Sınır: Marauder protokolünde istek numarası yoktur. Zaman aşımına uğrayan bir komutun çok geç gelen
yankısı, hemen ardından gönderilen **birebir aynı** komutun yankısından ayırt edilemez.

## Gerçek donanım doğrulama planı

Yalnız **kendi** ağınız ve cihazlarınızla yapın. Her adımda KAYIT ▸ **Kaydı paylaş** ile ham kaydı saklayın
(ağ adları ve MAC adresleri içerir).

Bağlantı: kartı Flipper'a takın → uygulamadan Flipper'a Bluetooth ile bağlanın → WiFi ▸ Marauder ▸ KURULUM ▸
**1 · Flipper'da köprüyü aç** → veri aktaran USB-C kablo → **2 · USB'den karta bağlan** ▸ İzin ver.

| # | Yapılacak | Geçti sayılır | Durum |
|---|---|---|---|
| 1 | Bağlan | "BAĞLI", `Marauder v1.7.1` | **geçti** (kullanıcı ekran görüntüsü) |
| 2 | Ağ yayınlarını dinle, 20 sn | SONUÇ'ta kendi ağınız doğru ad/kanal ile | bekliyor |
| 3 | Ağ ve cihaz tara, telefonunuz ağa bağlıyken | Telefonunuz bağlı cihazlarda | bekliyor |
| 4 | Aranan ağları dinle, telefonda WiFi kapat-aç | Aranan ağ adı listede | bekliyor |
| 5 | Kanalı 6 yap, sonra Kanalı göster | `6` | bekliyor |
| 6 | Bağlantı kesme algıla, telefonda ağdan elle ayrıl | En az 1 çerçeve (bazı modemlerde 0 olabilir) | bekliyor |
| 7 | Sahte ikiz / Pineapple algıla, 60 sn | Hata yok; çıkan her uyarıyı modem MAC'leriyle karşılaştırın | bekliyor |
| 8 | Ağ listesi → kendi ağınıza bağlan → ping tara → IP listesi → port tara (kendi cihazınız) | IP ve açık portlar doğru | bekliyor |
| 9 | Kabloyu çek, tak | "Kablo bekleniyor" → "BAĞLI"; komut kendiliğinden yinelenmez | bekliyor |
| 10 | Tarama sürerken Flipper'ı kapat | Uygulama çökmez, durum hata/kopuk | bekliyor |
| 11 | Ağ Güvenlik Kontrolü: "Bu ağı güvenli say", WiFi kapat-aç | "Referansla aynı" | bekliyor |
| 12 | Modemde DNS'i geçici değiştirip yeniden bağlan | "DNS sunucusu değişti" | bekliyor |

Ayrıştırılamayan satır varsa kayıt `app/src/test/resources/marauder/gercek-*.txt` olarak eklenip ayrıştırıcı düzeltilmeli.

## Doğrulama durumu

| Konu | Otomatik test | Kaynak kodu | Gerçek donanım |
|---|---|---|---|
| Satır bölme, parçalı / bozuk veri | ✔ sahte veri | — | bekliyor |
| Komut çıktılarını ayrıştırma | ✔ kaynaktan türetilmiş örnekler | ✔ | bekliyor |
| Her araç: başarılı, kart hatası, boş, beklenmeyen, yanıtsız | ✔ sahte kart (`MarauderScenarioTest`) | — | bekliyor |
| İzin reddi, kablo çıkıp takılma, zaman aşımı | ✔ sahte seri hat (`MarauderSessionTest`) | — | bekliyor |
| Yarış durumları (kesme, 10 dokunuş, geç yanıt) | ✔ sahte seri hat (`MarauderRaceTest`) | — | bekliyor |
| LabScope: CIDR/SSID kapsam mantığı | ✔ saf JUnit (`LabScopeLogicTest`) | — | — |
| LabScope: SharedPreferences kalıcılığı (cihaz/ağ/denetim) | ✔ Robolectric (`LabScopeStoreTest`) | — | bekliyor |
| LabScope: JOIN/PORT_SCAN kapsam engeli, 10 dokunuş, bağlantı kopması, oturum kimliği | ✔ sahte seri hat (`LabScopeGatewayTest`) | — | bekliyor |
| Ekranda canlı veri, izin reddi ve yeniden deneme | ✔ Robolectric + sahte kart | — | bekliyor |
| `UsbMarauderLink.kt`: cihaz yokken hata | ✔ Robolectric | ✔ inceleme | bekliyor |
| `UsbMarauderLink.kt`: izin penceresi, arayüz, okuma/yazma, kopma | ✘ yok | ✔ inceleme | bekliyor |
| Flipper'da köprüyü Bluetooth'tan açma | ✘ yok | ✔ menü sırası | bekliyor |
| 115200 ve 13/14 hattı | ✘ | ✔ (kart izleri üçüncü taraf) | bekliyor |

**Gerçek donanımda gözlenen (kullanıcı ekran görüntüsü, S23 Ultra):** USB izni, Flipper köprüsü, komut/cevap ve
sürüm okuma (`v1.7.1`). Bunun dışındaki hiçbir satır gerçek donanımda doğrulanmadı.
