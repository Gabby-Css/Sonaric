package app.sonaric.ui

import android.app.Application
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sonaric.AppGraph
import app.sonaric.audio.EnhanceOptions
import app.sonaric.audio.EnhanceResult
import app.sonaric.audio.Enhancer
import app.sonaric.audio.RecorderBus
import app.sonaric.data.Profile
import app.sonaric.data.Recording
import app.sonaric.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class InputChoice(val id: Int, val label: String)

data class EnhanceUi(
    val running: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
    val result: EnhanceResult? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val settings: StateFlow<Settings> = AppGraph.prefs.settings
    val rec = RecorderBus.state
    val music = AppGraph.music.state
    val player = AppGraph.player.state

    private val _library = MutableStateFlow<List<Recording>>(emptyList())
    val library: StateFlow<List<Recording>> = _library.asStateFlow()
    private val _libraryLoaded = MutableStateFlow(false)
    val libraryLoaded: StateFlow<Boolean> = _libraryLoaded.asStateFlow()

    private val _enhance = MutableStateFlow(EnhanceUi())
    val enhance: StateFlow<EnhanceUi> = _enhance.asStateFlow()
    private var enhanceJob: Job? = null

    /** Library changes run one at a time, so an older, slower query can never overwrite a newer list. */
    private val listLock = Mutex()

    private val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val _headphones = MutableStateFlow(headphonesNow())
    val headphones: StateFlow<Boolean> = _headphones.asStateFlow()
    private val _inputs = MutableStateFlow(inputsNow())
    val inputs: StateFlow<List<InputChoice>> = _inputs.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refreshDevices()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refreshDevices()
    }

    init {
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        refreshLibrary()
    }

    override fun onCleared() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        super.onCleared()
    }

    private fun refreshDevices() {
        _headphones.value = headphonesNow()
        _inputs.value = inputsNow()
    }

    private fun headphonesNow(): Boolean =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        }

    private fun inputsNow(): List<InputChoice> =
        audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).mapNotNull { d ->
            val label = when (d.type) {
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Phone microphone"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset mic"
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET ->
                    "USB mic" + (d.productName?.toString()?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                else -> null
            }
            if (label == null) null else InputChoice(d.id, label)
        }

    fun update(block: (Settings) -> Settings) = AppGraph.prefs.update(block)

    fun applyProfile(p: Profile) = AppGraph.prefs.update { it.withProfile(p) }

    private fun publishList(): List<Recording> {
        val list = AppGraph.store.list()
        _library.value = list
        _libraryLoaded.value = true
        return list
    }

    fun refreshLibrary() {
        viewModelScope.launch(Dispatchers.IO) {
            listLock.withLock { publishList() }
        }
    }

    fun rename(rec: Recording, name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            listLock.withLock {
                val ok = AppGraph.store.rename(rec, name)
                val list = publishList()
                if (!ok) {
                    RecorderBus.update { it.copy(message = "Could not rename. Try a different name.") }
                }
                val open = AppGraph.player.state.value.recording
                if (open != null && open.id == rec.id) {
                    val fresh = list.firstOrNull { it.id == rec.id }
                    if (fresh != null) launch(Dispatchers.Main) { AppGraph.player.refreshOpen(fresh) }
                }
            }
        }
    }

    fun delete(rec: Recording) {
        val open = AppGraph.player.state.value.recording
        if (open != null && open.id == rec.id) AppGraph.player.close()
        viewModelScope.launch(Dispatchers.IO) {
            listLock.withLock {
                val ok = AppGraph.store.delete(rec)
                publishList()
                if (!ok) {
                    RecorderBus.update { it.copy(message = "Could not delete this recording.") }
                }
            }
        }
    }

    fun startEnhance(source: Uri, baseName: String, opts: EnhanceOptions) {
        if (_enhance.value.running) return
        _enhance.value = EnhanceUi(running = true)
        enhanceJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val res = Enhancer.run(
                    context = getApplication<Application>(),
                    store = AppGraph.store,
                    meta = AppGraph.meta,
                    source = source,
                    baseName = baseName,
                    opts = opts,
                    isCancelled = { !isActive },
                    onProgress = { p -> _enhance.update { it.copy(progress = p) } },
                )
                _enhance.value = if (isActive) EnhanceUi(result = res) else EnhanceUi()
                refreshLibrary()
            } catch (e: InterruptedException) {
                _enhance.value = EnhanceUi()
            } catch (e: Throwable) {
                _enhance.value = EnhanceUi(error = e.message ?: "Could not clean this file")
            }
        }
    }

    fun cancelEnhance() {
        enhanceJob?.cancel()
    }

    fun clearEnhance() {
        if (!_enhance.value.running) _enhance.value = EnhanceUi()
    }
}
