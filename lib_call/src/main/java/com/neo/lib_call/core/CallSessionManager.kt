package com.neo.lib_call.core

import com.neo.lib_call.model.CallAudioState
import com.neo.lib_call.model.CallRequest
import com.neo.lib_call.model.CallState
import com.neo.lib_call.model.RegisterState
import com.neo.lib_call.model.ReleaseExtensionState
import com.neo.lib_call.model.SpeakerOut
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object CallSessionManager {
  @Volatile
  var isIncoming: Boolean = true

  @Volatile
  var activeCallId: String? = null

  @Volatile
  var wasCallConnected: Boolean = false

  @Volatile
  var connectedAtMillis: Long = 0L

  @Volatile
  var isCallActivityAlive: Boolean = false

  val timerManager = TimerManager()

  private val _callState = MutableStateFlow(CallState.Idle)
  private val _callStatusMessage = MutableStateFlow("Idle")
  private val _registerState = MutableStateFlow(RegisterState.None)
  private val _registerStatusMessage = MutableStateFlow("Not registered")
  private val _audioState = MutableStateFlow(CallAudioState())
  private val _activeCallRequest = MutableStateFlow<CallRequest?>(null)
  private val _activeCallDetailResult = MutableStateFlow("")
  private val _fatalError = MutableStateFlow<String?>(null)
  private val _releaseExtensionState = MutableStateFlow(ReleaseExtensionState.None)

  val callState: StateFlow<CallState> = _callState.asStateFlow()
  val callStatusMessage: StateFlow<String> = _callStatusMessage.asStateFlow()
  val registerState: StateFlow<RegisterState> = _registerState.asStateFlow()
  val registerStatusMessage: StateFlow<String> = _registerStatusMessage.asStateFlow()
  val audioState: StateFlow<CallAudioState> = _audioState.asStateFlow()
  val activeCallRequest: StateFlow<CallRequest?> = _activeCallRequest.asStateFlow()
  val activeCallDetailResult: StateFlow<String> = _activeCallDetailResult.asStateFlow()
  val fatalError: StateFlow<String?> = _fatalError.asStateFlow()
  val releaseExtensionState: StateFlow<ReleaseExtensionState> = _releaseExtensionState.asStateFlow()

  fun updateCallState(state: CallState, message: String) {
    _callState.value = state
    _callStatusMessage.value = message
    when (state) {
      CallState.Connected -> {
        if (!wasCallConnected) {
          connectedAtMillis = System.currentTimeMillis()
        }
        wasCallConnected = true
        timerManager.startTimer()
      }

      CallState.Ended,
      CallState.Failed,
        -> timerManager.stopTimer()

      else -> Unit
    }
  }

  fun updateRegisterState(state: RegisterState, message: String) {
    _registerState.value = state
    _registerStatusMessage.value = message
  }

  fun updateAudioState(audioState: CallAudioState) {
    _audioState.value = audioState
  }

  fun updateMuteState(isMuted: Boolean) {
    _audioState.value = _audioState.value.copy(isMicMuted = isMuted)
  }

  fun updateSpeakerState(selected: SpeakerOut?, available: List<SpeakerOut>) {
    _audioState.value = _audioState.value.copy(
      speakerOutput = selected,
      availableSpeakerOutputs = available,
    )
  }

  fun updateActiveCallRequest(request: CallRequest?) {
    _activeCallRequest.value = request
  }

  fun updateCallDetailResult(detailResult: String) {
    _activeCallDetailResult.value = detailResult
  }

  fun updateFatalError(message: String?) {
    _fatalError.value = message
  }

  fun updateReleaseExtensionState(state: ReleaseExtensionState) {
    _releaseExtensionState.value = state
  }

  fun hasOngoingCallSession(): Boolean {
    return LinphoneManager.hasActiveCall() || _callState.value in ONGOING_STATES
  }

  fun prepareForNewSession(request: CallRequest, incoming: Boolean) {
    isIncoming = incoming
    activeCallId = null
    wasCallConnected = false
    connectedAtMillis = 0L
    _activeCallRequest.value = request
    _activeCallDetailResult.value = ""
    _fatalError.value = null
    _releaseExtensionState.value = ReleaseExtensionState.None
    timerManager.clearTimer()
  }

  fun resetCallSession() {
    updateCallState(CallState.Idle, "Idle")
    _audioState.value = CallAudioState()
    _activeCallRequest.value = null
    _activeCallDetailResult.value = ""
    _fatalError.value = null
    _releaseExtensionState.value = ReleaseExtensionState.None
    activeCallId = null
    wasCallConnected = false
    connectedAtMillis = 0L
    timerManager.clearTimer()
  }

  fun resetRegistration() {
    updateRegisterState(RegisterState.None, "Not registered")
  }

  private val ONGOING_STATES = setOf(
    CallState.Initializing,
    CallState.Dialing,
    CallState.Ringing,
    CallState.Connected,
  )
}
