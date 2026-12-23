package com.komuta.merkezi.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import com.komuta.merkezi.domain.DeckScreen

/** Orta OLED ekranda aktif modülü gösterir. */
@Composable
fun CenterRouter(screen: DeckScreen) {
    Crossfade(targetState = screen, animationSpec = tween(160), label = "center") { s ->
        when (s) {
            DeckScreen.Home -> HomeScreen()
            DeckScreen.Clock -> ClockScreen()
            DeckScreen.WifiMenu -> WifiMenuScreen()
            DeckScreen.WifiScan -> WifiScanScreen()
            DeckScreen.WifiChannels -> WifiChannelsScreen()
            DeckScreen.WifiAttacks -> WifiAttackToolsScreen()
            DeckScreen.FlipperWifiFiles -> FlipperWifiFilesScreen()
            DeckScreen.Bluetooth -> BluetoothScreen()
            DeckScreen.Remote -> FlipperRemoteScreen()
            DeckScreen.Infrared -> InfraredScreen()
            DeckScreen.Rfid -> RfidScreen()
            DeckScreen.FlipperNfcFiles -> FlipperNfcFilesScreen()
            DeckScreen.Games -> GamesScreen()
            DeckScreen.GameSnake -> SnakeGameScreen()
            DeckScreen.GamePong -> PongGameScreen()
            DeckScreen.GameFlappy -> FlappyGameScreen()
            DeckScreen.GameCrossy -> CrossyGameScreen()
            DeckScreen.GameSpace -> SpaceGameScreen()
            DeckScreen.Torch -> TorchScreen()
            DeckScreen.SystemMenu -> SystemMenuScreen()
            DeckScreen.Settings -> SettingsScreen()
            DeckScreen.FlipperManager -> FlipperManagerScreen()
            DeckScreen.FlipperControl -> FlipperControlScreen()
            DeckScreen.FlipperLive -> FlipperLiveScreen()
            DeckScreen.FlipperFiles -> FlipperFilesScreen()
            DeckScreen.FlipperApps -> FlipperAppsScreen()
            DeckScreen.FlipperSubGhz -> FlipperSubGhzScreen()
            DeckScreen.FlipperIButton -> FlipperIButtonScreen()
            DeckScreen.FlipperGpio -> FlipperGpioScreen()
            DeckScreen.Devboard -> DevboardScreen()
            DeckScreen.Marauder -> MarauderScreen()
            DeckScreen.Terminal -> TerminalScreen()
            DeckScreen.Inspect -> InspectScreen()
            DeckScreen.Logs -> LogsScreen()
            DeckScreen.Hex -> HexScreen()
            DeckScreen.Security -> SecurityScreen()
            DeckScreen.Apps -> AppsScreen()
            DeckScreen.Errors -> ErrorsScreen()
            DeckScreen.Notepad -> NotepadScreen()
            DeckScreen.Calculator -> CalculatorScreen()
        }
    }
}
