# Marauder seri çıktı örnekleri

Bu dosyalar **gerçek karttan alınmış kayıt değildir**. Her satır, ESP32 Marauder v1.22.0
(commit 5534e23) kaynağındaki `Serial.print` çağrılarının ürettiği biçime göre elle yazıldı.
MAC adresleri ve ağ adları uydurmadır.

Gerçek kart kaydı geldiğinde (MARAUDER > KAYIT > Kaydı paylaş) buraya `gercek-*.txt` olarak eklenip
aynı testlerden geçirilmeli.

| Dosya | Komut | Kaynak |
|---|---|---|
| info.txt | info | WiFiScan::RunInfo |
| scanall.txt | scanall | WiFiScan::apSnifferCallbackFull |
| sniffbeacon.txt | sniffbeacon | WiFiScan::beaconSnifferCallback |
| sniffprobe.txt | sniffprobe | WiFiScan::beaconSnifferCallback (probe dalı) |
| sniffdeauth.txt | sniffdeauth | WiFiScan::beaconSnifferCallback (deauth dalı) |
| sniffsae.txt | sniffsae | WiFiScan::beaconSnifferCallback (SAE dalı) |
| sniffraw.txt | sniffraw | WiFiScan::renderRawStats |
| sniffpinescan.txt | sniffpinescan | WiFiScan::pineScanSnifferCallback |
| sniffmultissid.txt | sniffmultissid | WiFiScan::multiSSIDSnifferCallback |
| sniffpwn.txt | sniffpwn | WiFiScan::processPwnagotchiBeacon |
| list-a.txt, list-c.txt, list-p.txt, list-i.txt | list | CommandLine::runCommand (LIST_AP_CMD) |
| pingscan.txt, portscan.txt | pingscan, portscan | WiFiScan::pingScan / portScan |
| list-x.txt, list-m.txt | list -x, -m | getPineScanLabel / getMultiSSIDLabel |
| arpscan.txt | arpscan | WiFiScan::fullARP |
| errors.txt | hata satırları | CommandLine.cpp, WiFiScan::joinWiFi |
| join.txt | join | WiFiScan::joinWiFi |
| channel.txt | channel | CommandLine::runCommand (CH_CMD) |
| csimotion.txt | csimotion | CsiMotionMonitor |

## v1.7.1 örnekleri (`v171-*.txt`)

Kullanıcının kartındaki sürüm. Biçimler `v1.7.1` etiketindeki `WiFiScan.cpp` (`apSnifferCallbackFull`,
`beaconSnifferCallback`, `probeSnifferCallback`, `deauthSnifferCallback`) kaynağından türetildi; bunlar da
gerçek kart kaydı değildir.
