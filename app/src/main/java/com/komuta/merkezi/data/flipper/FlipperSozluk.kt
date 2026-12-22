package com.komuta.merkezi.data.flipper

/**
 * Flipper (resmi ve Momentum yazılımı) menü yazılarının Türkçe karşılıkları. Anahtarlar ekranda
 * görünen İngilizce satırın aynısıdır. Listede olmayan yazı (dosya adı, sayı vb.) olduğu gibi kalır.
 */
internal object FlipperSozluk {
    val tr: Map<String, String> = buildMap {
        fun add(table: String) {
            for (line in table.trim().lines()) {
                val (en, t) = line.trim().split('=', limit = 2)
                put(en, t)
            }
        }
        // Ana menü
        add(
            """
            Apps=Uygulamalar
            Settings=Ayarlar
            Infrared=Kızılötesi
            SubGHz=Radyo
            Sub-GHz=Radyo
            RFID=RFID
            125 kHz RFID=125 kHz RFID
            NFC=NFC
            GPIO=Pinler
            iButton=iButton
            Bad KB=Klavye
            Bad USB=Klavye
            U2F=U2F
            MNTM=Momentum
            Momentum=Momentum
            Archive=Arşiv
            Clock=Saat
            Passport=Kimlik
            Bluetooth=Bluetooth
            Favorites=Sık Kullanılan
            Games=Oyunlar
            Media=Medya
            Tools=Araçlar
            System=Sistem
            Storage=Depolama
            Power=Güç
            About=Hakkında
            Desktop=Masaüstü
            Input=Girişler
            """,
        )
        // Ortak işlemler
        add(
            """
            OK=Tamam
            Ok=Tamam
            Back=Geri
            Cancel=Vazgeç
            Exit=Çık
            Done=Bitti
            Next=İleri
            More=Fazlası
            Save=Kaydet
            Saved=Kayıtlı
            Saved!=Kaydedildi!
            Send=Gönder
            Sent!=Gönderildi!
            Info=Bilgi
            Add=Ekle
            Edit=Düzenle
            Delete=Sil
            Delete?=Silinsin mi?
            Deleted=Silindi
            Remove=Kaldır
            Removed=Kaldırıldı
            Rename=Yeniden Adlandır
            Retry=Tekrar
            Run=Çalıştır
            Start=Başlat
            Stop=Durdur
            Pause=Duraklat
            Resume=Devam
            Continue=Devam
            Hold=Basılı Tut
            Press=Bas
            Skip=Atla
            Stay=Kal
            Hide=Gizle
            Show=Göster
            List=Liste
            Item=Öge
            New=Yeni
            Config=Ayar
            Default=Varsayılan
            Reset=Sıfırla
            Restore=Geri Yükle
            Install=Kur
            Mount=Bağla
            Unmount=Ayır
            Format=Biçimlendir
            Reboot=Yeniden Başlat
            Unlock=Kilit Aç
            Lock=Kilitle
            Erase=Sil
            Finish=Bitir
            Load=Yükle
            Open=Aç
            Close=Kapat
            Error=Hata
            Error!=Hata!
            Success!=Başarılı!
            Yes=Evet
            No=Hayır
            ON=AÇIK
            OFF=KAPALI
            Auto=Otomatik
            None=Yok
            Left=Sol
            Right=Sağ
            Up=Yukarı
            Down=Aşağı
            """,
        )
        // Okuma / yazma / taklit
        add(
            """
            Read=Oku
            Reading=Okunuyor
            Read RAW=Ham Oku
            Write=Yaz
            Writing=Yazılıyor
            Write ID=Kimlik Yaz
            Emulate=Taklit Et
            Emulating=Taklit ediliyor
            Emulate UID=UID Taklit Et
            Add Manually=Elle Ekle
            Add Manually [Advanced]=Elle Ekle [Gelişmiş]
            Extra Actions=Ek İşlemler
            More Actions=Diğer İşlemler
            Decode=Çöz
            Data Info=Veri Bilgisi
            Card info=Kart Bilgisi
            Card Info=Kart Bilgisi
            Edit UID=UID Düzenle
            Change UID=UID Değiştir
            Restore to Original State=Aslına Döndür
            Update from Initial Card=Asıl Karttan Güncelle
            Load from Library File=Kütüphaneden Yükle
            Read Specific Card Type=Kart Türü Seçip Oku
            Unlock NTAG/Ultralight=NTAG Kilidi Aç
            Unlock SLIX-L=SLIX-L Kilidi Aç
            Unlock With Reader=Okuyucuyla Aç
            Unlock with Dictionary=Sözlükle Aç
            Enter Password Manually=Şifreyi Elle Gir
            Write and set password=Yaz ve şifre koy
            Clear T5577 Password=T5577 Şifresi Sil
            Read ASK (FDX,Regular)=ASK Oku (FDX)
            Read PSK (Indala)=PSK Oku (Indala)
            RAW RFID=Ham RFID
            Write (Copy Key)=Yaz (Anahtarı Kopyala)
            Write (Keep Key)=Yaz (Anahtarı Koru)
            Key Already Exists!=Anahtar zaten var!
            Save the Key?=Anahtar kaydedilsin mi?
            Retry Reading?=Tekrar okunsun mu?
            Don't move=Kıpırdatma
            """,
        )
        // Radyo ve kızılötesi
        add(
            """
            Frequency=Frekans
            Frequency Analyzer=Frekans Analizi
            Modulation=Modülasyon
            Hopper Freq=Tarama Frekansı
            Hopper Freqs=Tarama Frekansları
            Static Freq=Sabit Frekans
            Static Freqs=Sabit Frekanslar
            Add Static Freq=Sabit Frekans Ekle
            Add Hopper Freq=Tarama Frek. Ekle
            Remove Static Freq=Sabit Frek. Kaldır
            Remove Hopper Freq=Tarama Frek. Kaldır
            Radio Settings=Radyo Ayarları
            RSSI Threshold:=Sinyal Eşiği:
            Invalid frequency!=Geçersiz frekans!
            Module=Modül
            TX Power=Verici Gücü
            Transmit Power=Verici Gücü
            Protocols=Protokoller
            Protocol Names=Protokol Adları
            Counter Mode=Sayaç Modu
            Counter Incr.=Sayaç Artışı
            Edit Counter=Sayacı Düzenle
            Transmit=Gönder
            Universal Remotes=Evrensel Kumandalar
            Learn New Remote=Yeni Kumanda Öğret
            Saved Remotes=Kayıtlı Kumandalar
            Add Button=Düğme Ekle
            Edit Button=Düğmeyi Düzenle
            Move Button=Düğmeyi Taşı
            Rename Button=Düğme Adı Değiştir
            Delete Button=Düğmeyi Sil
            Delete Button?=Düğme silinsin mi?
            Rename Remote=Kumanda Adı Değiştir
            Delete Remote=Kumandayı Sil
            Delete Remote?=Kumanda silinsin mi?
            Exit to Infrared Menu?=Menüye dönülsün mü?
            Exit to NFC Menu?=Menüye dönülsün mü?
            Exit to Remote Menu?=Menüye dönülsün mü?
            Signal Output=Sinyal Çıkışı
            TVs=Televizyonlar
            ACs=Klimalar
            Audio=Ses Sistemleri
            Projectors=Projektörler
            Fans=Vantilatörler
            LEDs=LED'ler
            Monitors=Monitörler
            Blu-ray/DVDs=Blu-ray/DVD
            Digital Signs=Dijital Tabelalar
            """,
        )
        // Pinler ve USB köprüsü
        add(
            """
            USB-UART Bridge=USB-UART Köprüsü
            GPIO Manual Control=Elle Pin Kontrolü
            GPIO Pins=Pinler
            GPIO Settings=Pin Ayarları
            5V on GPIO=Pinlerde 5V
            UART Pins=UART Pinleri
            Baudrate=Hız (Baud)
            USB Channel=USB Kanalı
            RTS/DTR Pins=RTS/DTR Pinleri
            DE/RE Pin=DE/RE Pini
            Exit USB-UART?=Köprüden çıkılsın mı?
            ESP32/8266 UART=ESP32/8266 Seri
            I2C-Scanner=I2C Tarayıcı
            Debug=Hata Ayıklama
            """,
        )
        // Ayarlar
        add(
            """
            LCD and Notifications=Ekran ve Bildirim
            LCD Backlight=Ekran Işığı
            LCD Contrast=Ekran Kontrastı
            LED Brightness=LED Parlaklığı
            Backlight Time=Işık Süresi
            RGB Backlight=RGB Aydınlatma
            Rainbow LCD=Gökkuşağı Ekran
            Volume=Ses Düzeyi
            Sound=Ses
            Vibro=Titreşim
            Buttons Vibro=Tuş Titreşimi
            Dark Mode=Koyu Tema
            Hand Orient=El Yönü
            Left Handed=Solak
            Units=Birimler
            Time Format=Saat Biçimi
            Date Format=Tarih Biçimi
            Clock & Alarm=Saat ve Alarm
            Expansion Modules=Ek Modüller
            Log Level=Günlük Düzeyi
            Log Device=Günlük Cihazı
            Log Baud Rate=Günlük Hızı
            Sleep Method=Uyku Yöntemi
            Heap Trace=Bellek İzleme
            Firmware Upgrade=Yazılım Güncelleme
            Update needed=Güncelleme gerekli
            Set PIN=PIN Belirle
            Change PIN=PIN Değiştir
            Remove PIN=PIN Kaldır
            PIN Setup=PIN Kurulumu
            PIN Code Settings=PIN Ayarları
            Auto Lock Time=Oto. Kilit Süresi
            Auto PowerOff=Oto. Kapanma
            Allow Poweroff=Kapatmaya İzin Ver
            Lock Keyboard=Tuş Kilidi
            Show Clock=Saati Göster
            Show Hidden Files=Gizli Dosyaları Göster
            Show Internal Tab=Dahili Sekmeyi Göster
            Show Path=Yolu Göster
            Battery Info=Pil Bilgisi
            Battery Icon=Pil Simgesi
            Power OFF=Kapat
            Power Off=Kapat
            Turn Off Device?=Cihaz kapatılsın mı?
            Reboot Flipper=Flipper'ı Yeniden Başlat
            Reboot Flipper?=Yeniden başlatılsın mı?
            Reboot to DFU Mode?=DFU kipine geçilsin mi?
            Unpair=Eşleşmeyi Kaldır
            Unpair All Devices=Tüm Eşleşmeleri Sil
            Unpair All Devices?=Tüm eşleşmeler silinsin mi?
            Pairing Mode=Eşleşme Kipi
            Internal Storage Error=Dahili bellek hatası
            SD Card Mounted=SD Kart Takılı
            SD Card Not Mounted=SD Kart Bağlı Değil
            SD Card Unmounted=SD Kart Ayrıldı
            Format SD=SD Biçimlendir
            Format SD Card?=SD biçimlensin mi?
            Unmount SD Card?=SD ayrılsın mı?
            Mount SD Card?=SD bağlansın mı?
            Benchmark=Hız Testi
            Factory Reset=Fabrika Ayarları
            Confirm Factory Reset?=Sıfırlama onaylansın mı?
            File Browser=Dosyalar
            Directory=Klasör
            Press to continue=Devam için bas
            """,
        )
        // Momentum ayarları
        add(
            """
            Interface=Arayüz
            Misc=Diğer
            General=Genel
            Graphics=Görünüm
            Mainmenu=Ana Menü
            Main App=Ana Uygulama
            Lockscreen=Kilit Ekranı
            Statusbar=Durum Çubuğu
            Status Icons=Durum Simgeleri
            File Naming=Dosya Adlandırma
            Spoofing Options=Kimlik Seçenekleri
            Asset Pack=Görsel Paketi
            Choose Asset Pack:=Görsel paketi seç:
            Menu Style=Menü Stili
            Choose Menu Style:=Menü stili seç:
            Anim Speed=Animasyon Hızı
            Cycle Anims=Animasyon Döngüsü
            Unlock Anims=Animasyonları Aç
            Add Item=Öge Ekle
            Move Item=Öge Taşı
            Remove Item=Öge Kaldır
            Reset Menu=Menüyü Sıfırla
            Flipper Name=Flipper Adı
            Set Device Name=Cihaz Adı Belirle
            Shell Color=Gövde Rengi
            Show Seconds=Saniyeyi Göster
            Show Date=Tarihi Göster
            Show Time=Saati Göster
            Keybinds Setup=Kısayol Tuşları
            Dolphin=Yunus
            Dolphin Level=Yunus Seviyesi
            Dolphin XP=Yunus Puanı
            Happy Mode=Mutlu Mod
            Show Momentum Intro=Tanıtımı Göster
            """,
        )
    }
}
