package com.sealion.retrohub.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sealion.retrohub.GamePlayActivity
import com.sealion.retrohub.data.controller.ControllerSettingsRepository
import com.sealion.retrohub.data.controller.GamepadDetector
import com.sealion.retrohub.data.controller.GamepadPortManager
import com.sealion.retrohub.data.controller.RetroButton
import com.sealion.retrohub.data.controller.UsbGamepadManager
import com.sealion.retrohub.data.controller.VirtualPadMode
import com.sealion.retrohub.data.launcher.LaunchResult
import com.sealion.retrohub.data.launcher.RetroArchLauncher
import com.sealion.retrohub.data.model.ConsoleTab
import com.sealion.retrohub.data.model.RomGame
import com.sealion.retrohub.data.scanner.BundledRomExtractor
import com.sealion.retrohub.data.scanner.RomScanner
import com.sealion.retrohub.data.server.WifiGamepadServer
import com.sealion.retrohub.data.server.WifiRomUploadServer
import com.sealion.retrohub.data.updater.ApkDownloadInstaller
import com.sealion.retrohub.data.updater.ApkInstallResult
import com.sealion.retrohub.data.updater.GitHubReleaseUpdater
import com.sealion.retrohub.data.updater.RetroArchSetupHelper
import com.sealion.retrohub.data.updater.UpdateCheckResult
import com.sealion.retrohub.ui.state.DownloadTaskState
import com.sealion.retrohub.ui.state.ErrorDialogState
import com.sealion.retrohub.ui.state.RetroHubUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RetroHubViewModel(application: Application) : AndroidViewModel(application) {

    private val extractor = BundledRomExtractor(application)
    private val scanner = RomScanner(application)
    private val launcher = RetroArchLauncher(application)
    private val releaseUpdater = GitHubReleaseUpdater()
    private val apkInstaller = ApkDownloadInstaller(application)
    private val controllerRepo = ControllerSettingsRepository(application)
    private val portManager = GamepadPortManager()
    private val wifiUploadServer = WifiRomUploadServer(application) { uploadedLabel ->
        _uiState.update { state ->
            state.copy(wifiUploadLogs = listOf(uploadedLabel) + state.wifiUploadLogs)
        }
        refreshRoms(extractBundledFirst = false)
    }

    private val _uiState = MutableStateFlow(RetroHubUiState())
    val uiState: StateFlow<RetroHubUiState> = _uiState.asStateFlow()

    private var hasInitializedOnce = false
    private var hasCheckedUpdateOnStartup = false

    init {
        UsbGamepadManager.ensureInitialized(application)
        viewModelScope.launch {
            WifiGamepadServer.state.collect { serverState ->
                _uiState.update { it.copy(wifiGamepadState = serverState) }
            }
        }
        viewModelScope.launch {
            UsbGamepadManager.connectedDirectPads.collect {
                refreshUsbDiagnostics()
            }
        }
        viewModelScope.launch {
            UsbGamepadManager.lastStatusMessage.collect { msg ->
                _uiState.update { it.copy(usbStatusMessage = msg) }
            }
        }
        viewModelScope.launch {
            ApkDownloadInstaller.installStatusFlow.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    _uiState.update { it.copy(updateStatusMessage = msg) }
                }
            }
        }
        syncEnvironmentAndLoad()
    }

    fun syncEnvironmentAndLoad() {
        val app = getApplication<Application>()
        val embeddedCoresReady = hasAllEmbeddedCores(app)

        _uiState.update {
            it.copy(
                hasStoragePermission = true,
                isRetroArchInstalled = embeddedCoresReady,
                controllerConfig = controllerRepo.loadConfig(),
                connectedGamepads = portManager.syncWithConnected(GamepadDetector.getConnectedGamepads(app)),
            )
        }

        if (!hasInitializedOnce) {
            hasInitializedOnce = true
            refreshRoms(extractBundledFirst = true)
        }

        if (!hasCheckedUpdateOnStartup) {
            hasCheckedUpdateOnStartup = true
            checkForUpdates(silent = true)
        }
    }

    fun selectTab(tab: ConsoleTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun openSetupDialog() {
        val embeddedCoresReady = hasAllEmbeddedCores(getApplication())
        _uiState.update {
            it.copy(
                showSetupDialog = true,
                isRetroArchInstalled = embeddedCoresReady,
            )
        }
    }

    fun dismissSetupDialog() {
        _uiState.update { it.copy(showSetupDialog = false) }
    }

    fun openWifiUploadDialog() {
        val startResult = wifiUploadServer.start()
        _uiState.update {
            it.copy(
                showSetupDialog = false,
                showWifiUploadDialog = true,
                wifiServerUrls = startResult.getOrNull()?.urls.orEmpty(),
                wifiServerError = startResult.exceptionOrNull()?.localizedMessage,
            )
        }
    }

    fun dismissWifiUploadDialog() {
        wifiUploadServer.stop()
        _uiState.update {
            it.copy(
                showWifiUploadDialog = false,
                wifiServerUrls = emptyList(),
                wifiServerError = null,
            )
        }
        refreshRoms(extractBundledFirst = false)
    }

    fun openWirelessGamepadDialog() {
        if (!WifiGamepadServer.state.value.isRunning) {
            WifiGamepadServer.start()
        }
        refreshUsbDiagnostics()
        _uiState.update {
            it.copy(
                showSetupDialog = false,
                showWirelessGamepadDialog = true,
            )
        }
    }

    fun dismissWirelessGamepadDialog() {
        // Intentionally keep WifiGamepadServer running in background so phones stay connected during gameplay
        _uiState.update { it.copy(showWirelessGamepadDialog = false) }
    }

    fun startWifiGamepadServer() {
        WifiGamepadServer.start()
    }

    fun stopWifiGamepadServer() {
        WifiGamepadServer.stop()
    }

    fun refreshUsbDiagnostics() {
        val app = getApplication<Application>()
        val usb = UsbGamepadManager.scanUsbDevices(app)
        val inputs = GamepadDetector.getInputDiagnostics(app)
        _uiState.update {
            it.copy(
                usbDevices = usb,
                inputDiagnostics = inputs,
                connectedGamepads = portManager.syncWithConnected(GamepadDetector.getConnectedGamepads(app)),
            )
        }
    }

    fun connectUsbDevice(deviceId: Int) {
        UsbGamepadManager.requestPermissionAndConnect(getApplication(), deviceId)
        refreshUsbDiagnostics()
    }

    fun disconnectUsbDevice(deviceId: Int) {
        UsbGamepadManager.disconnectDevice(deviceId)
        refreshUsbDiagnostics()
    }

    override fun onCleared() {
        wifiUploadServer.stop()
        super.onCleared()
    }

    fun openControllerDialog() {
        val app = getApplication<Application>()
        _uiState.update {
            it.copy(
                showSetupDialog = false,
                showControllerDialog = true,
                capturingButton = null,
                controllerConfig = controllerRepo.loadConfig(),
                connectedGamepads = portManager.syncWithConnected(GamepadDetector.getConnectedGamepads(app)),
            )
        }
    }

    fun dismissControllerDialog() {
        _uiState.update { it.copy(showControllerDialog = false, capturingButton = null) }
    }

    fun startKeyCapture(button: RetroButton) {
        _uiState.update { it.copy(capturingButton = button) }
    }

    fun cancelKeyCapture() {
        _uiState.update { it.copy(capturingButton = null) }
    }

    fun saveKeyMapping(button: RetroButton, physicalKeyCode: Int) {
        val updated = controllerRepo.saveKeyMapping(button, physicalKeyCode)
        _uiState.update { it.copy(controllerConfig = updated, capturingButton = null) }
    }

    fun selectVirtualPadMode(mode: VirtualPadMode) {
        val updated = controllerRepo.saveVirtualPadMode(mode)
        _uiState.update { it.copy(controllerConfig = updated) }
    }

    fun resetControllerDefaults() {
        val updated = controllerRepo.resetDefaults()
        _uiState.update { it.copy(controllerConfig = updated, capturingButton = null) }
    }

    fun refreshRoms(extractBundledFirst: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                if (extractBundledFirst) {
                    extractor.ensureDirectoriesAndExtractBundledRoms()
                }
                val games = scanner.scanAllRoms()
                val embeddedCoresReady = hasAllEmbeddedCores(getApplication())
                _uiState.update {
                    it.copy(
                        allGames = games,
                        isRetroArchInstalled = embeddedCoresReady,
                        isLoading = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorDialog = ErrorDialogState(
                            title = "롬 폴더 스캔 오류",
                            message = "저장소에서 롬 목록을 불러오는 중 문제가 발생했습니다.",
                            detail = e.localizedMessage,
                        ),
                    )
                }
            }
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_uiState.value.isCheckingUpdate) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCheckingUpdate = true,
                    updateStatusMessage = if (!silent) "GitHub에서 최신 버전을 확인하는 중..." else it.updateStatusMessage,
                )
            }

            when (val result = releaseUpdater.checkLatestRelease()) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = result.release,
                            updateStatusMessage = "새 버전 ${result.release.versionTag}을 설치할 수 있습니다.",
                        )
                    }
                }

                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = null,
                            updateStatusMessage = if (!silent) {
                                "현재 최신 버전(v${result.currentVersion})을 사용 중입니다."
                            } else {
                                null
                            },
                        )
                    }
                }

                is UpdateCheckResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateStatusMessage = if (!silent) result.message else null,
                        )
                    }
                }
            }
        }
    }

    fun installAppUpdate() {
        val release = _uiState.value.availableUpdate ?: return
        _uiState.update { it.copy(showSetupDialog = true) }
        downloadAndInstallApk(
            label = "Sealion Retro Hub ${release.versionTag} 다운로드 중...",
            url = release.apkDownloadUrl,
            fileName = release.apkFileName,
        )
    }

    fun openUpdateInBrowser() {
        val release = _uiState.value.availableUpdate ?: return
        val opened = apkInstaller.openUrlInBrowser(release.apkDownloadUrl)
        _uiState.update {
            it.copy(
                updateStatusMessage = if (opened) {
                    "브라우저에서 ${release.versionTag} APK 다운로드를 열었습니다."
                } else {
                    "브라우저를 열 수 없습니다. GitHub Releases에서 직접 다운로드해 주세요."
                }
            )
        }
    }

    fun installRetroArch() {
        _uiState.update { it.copy(errorDialog = null, showSetupDialog = true) }
        downloadAndInstallApk(
            label = "RetroArch 64비트 공식 APK 다운로드 중...",
            url = RetroArchSetupHelper.RETROARCH_AARCH64_APK_URL,
            fileName = RetroArchSetupHelper.RETROARCH_APK_FILENAME,
        )
    }

    fun openRetroArchApp() {
        val opened = RetroArchSetupHelper.openRetroArchApp(getApplication())
        if (!opened) {
            _uiState.update {
                it.copy(
                    isRetroArchInstalled = false,
                    updateStatusMessage = "RetroArch 앱을 열 수 없습니다. 먼저 설치해 주세요.",
                )
            }
        }
    }

    private fun downloadAndInstallApk(
        label: String,
        url: String,
        fileName: String,
    ) {
        if (_uiState.value.downloadTask != null) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadTask = DownloadTaskState(label = label, progress = 0f),
                    updateStatusMessage = null,
                )
            }

            val result = apkInstaller.downloadAndInstall(
                downloadUrl = url,
                fileName = fileName,
                onProgress = { progress ->
                    _uiState.update { state ->
                        state.copy(
                            downloadTask = state.downloadTask?.copy(progress = progress)
                        )
                    }
                },
            )

            _uiState.update { it.copy(downloadTask = null) }

            when (result) {
                ApkInstallResult.InstallerLaunched -> {
                    _uiState.update {
                        it.copy(updateStatusMessage = "설치 화면을 열었습니다. 화면의 [설치] 버튼을 눌러주세요.")
                    }
                }

                ApkInstallResult.UnknownSourcesPermissionNeeded -> {
                    val app = getApplication<Application>()
                    val openedSettings = runCatching {
                        app.startActivity(apkInstaller.buildUnknownSourcesSettingsIntent())
                        true
                    }.getOrDefault(false)
                    _uiState.update {
                        it.copy(
                            updateStatusMessage = if (openedSettings) {
                                "먼저 '이 출처의 앱 허용' 스위치를 켠 뒤 다시 업데이트를 눌러주세요. (차량 정책으로 막히면 '브라우저로 받기'를 이용하세요)"
                            } else {
                                "차량에서 '알 수 없는 앱 설치' 설정 화면을 열 수 없습니다. 아래 [브라우저로 받기] 버튼을 눌러 설치해 주세요."
                            }
                        )
                    }
                }

                is ApkInstallResult.Failed -> {
                    _uiState.update {
                        it.copy(updateStatusMessage = "설치 실패: ${result.message}")
                    }
                }
            }
        }
    }

    fun launchGame(game: RomGame) {
        val app = getApplication<Application>()
        val romFile = java.io.File(game.romPath)
        if (!romFile.exists()) {
            _uiState.update {
                it.copy(
                    errorDialog = ErrorDialogState(
                        title = "롬 파일을 찾을 수 없습니다",
                        message = "선택한 롬 파일이 이동되었거나 삭제되었습니다. 새로고침을 눌러 목록을 갱신해 주세요.",
                        detail = game.romPath,
                    )
                )
            }
            return
        }

        val embeddedCore = java.io.File(app.applicationInfo.nativeLibraryDir, "lib${game.consoleType.coreFileName}")
        if (embeddedCore.exists()) {
            runCatching {
                app.startActivity(GamePlayActivity.createIntent(app, game))
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        errorDialog = ErrorDialogState(
                            title = "내장 에뮬레이터 실행 오류",
                            message = e.localizedMessage ?: "게임을 실행하는 중 오류가 발생했습니다.",
                            detail = "코어: ${embeddedCore.name}",
                        )
                    )
                }
            }
            return
        }

        // Fallback to external RetroArch if embedded core is not present
        when (val result = launcher.launch(game)) {
            LaunchResult.Success -> Unit
            is LaunchResult.RetroArchNotInstalled -> {
                _uiState.update {
                    it.copy(
                        errorDialog = ErrorDialogState(
                            title = "에뮬레이터 코어를 찾을 수 없습니다",
                            message = "내장 코어가 없으며 RetroArch 64비트도 설치되어 있지 않습니다.",
                            detail = "필요 코어: ${game.consoleType.coreFileName}",
                            showInstallRetroArchAction = true,
                        )
                    )
                }
            }

            is LaunchResult.RomMissing -> {
                _uiState.update {
                    it.copy(
                        errorDialog = ErrorDialogState(
                            title = "롬 파일을 찾을 수 없습니다",
                            message = "선택한 롬 파일이 이동되었거나 삭제되었습니다.",
                            detail = result.romPath,
                        )
                    )
                }
            }

            is LaunchResult.LaunchError -> {
                _uiState.update {
                    it.copy(
                        errorDialog = ErrorDialogState(
                            title = "게임 실행 실패",
                            message = result.message,
                        )
                    )
                }
            }
        }
    }

    private fun hasAllEmbeddedCores(app: Application): Boolean {
        val nativeDir = app.applicationInfo.nativeLibraryDir ?: return false
        return com.sealion.retrohub.data.model.ConsoleType.entries.all { console ->
            java.io.File(nativeDir, "lib${console.coreFileName}").exists()
        }
    }

    fun dismissErrorDialog() {
        _uiState.update { it.copy(errorDialog = null) }
    }
}
