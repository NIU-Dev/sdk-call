package com.neo.lib_call.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.neo.lib_call.core.CallSessionController
import com.neo.lib_call.core.CallSessionManager
import com.neo.lib_call.core.CallWebSocket
import com.neo.lib_call.core.ContextProvider
import com.neo.lib_call.core.LinphoneManager
import com.neo.lib_call.model.CallRequest
import com.neo.lib_call.model.CallState
import com.neo.lib_call.model.RegisterState
import com.neo.lib_call.model.ReleaseExtensionState
import com.neo.lib_call.model.SpeakerOut
import com.neo.lib_call.util.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class CallUiState(
  val destinationNumber: String = "",
  val destinationName: String? = null,
  val contactImage: String? = null,
  val metadata: Map<String, String> = emptyMap(),
  val callState: CallState = CallState.Idle,
  val callStateMessage: String = "Idle",
  val registerState: RegisterState = RegisterState.None,
  val registerStateMessage: String = "Not registered",
  val isMicMuted: Boolean = false,
  val speakerOutput: SpeakerOut? = null,
  val availableSpeakerOutputs: List<SpeakerOut> = emptyList(),
  val fatalError: String? = null,
  val timeCall: String = "",
  val callDetailResult: String = "",
  val releaseExtensionState: ReleaseExtensionState = ReleaseExtensionState.None,
  val redactedPhone: Boolean = false,
)

internal class CallViewModel(
  private val request: CallRequest,
  val isIncomingCall: Boolean = false,
) : ViewModel() {
  private val _uiState = MutableStateFlow(
    CallUiState(
      destinationNumber = request.destinationNumber,
      destinationName = request.destinationName,
      contactImage = request.contactImage,
      metadata = request.metadata,
      callState = CallSessionManager.callState.value,
      callStateMessage = CallSessionManager.callStatusMessage.value,
      registerState = CallSessionManager.registerState.value,
      registerStateMessage = CallSessionManager.registerStatusMessage.value,
      isMicMuted = CallSessionManager.audioState.value.isMicMuted,
      speakerOutput = CallSessionManager.audioState.value.speakerOutput,
      availableSpeakerOutputs = CallSessionManager.audioState.value.availableSpeakerOutputs,
      fatalError = CallSessionManager.fatalError.value,
      timeCall = CallSessionManager.timerManager.formattedTime.value,
      callDetailResult = CallSessionManager.activeCallDetailResult.value,
      releaseExtensionState = CallSessionManager.releaseExtensionState.value,
      redactedPhone = request.redactedPhone,
    )
  )
  val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

  init {
    observeCallSession()
    observeTimerSession()
  }

  private fun observeTimerSession() {
    viewModelScope.launch {
      CallSessionManager.timerManager.formattedTime.collect { timeCall ->
        _uiState.update { it.copy(timeCall = timeCall) }
      }
    }
  }

  private fun observeCallSession() {
    viewModelScope.launch {
      CallSessionManager.callState.collect { state ->
        _uiState.update { current -> current.copy(callState = state) }
      }
    }
    viewModelScope.launch {
      CallSessionManager.callStatusMessage.collect { message ->
        _uiState.update { current -> current.copy(callStateMessage = message) }
      }
    }
    viewModelScope.launch {
      CallSessionManager.registerState.collect { state ->
        _uiState.update { current -> current.copy(registerState = state) }
      }
    }
    viewModelScope.launch {
      CallSessionManager.registerStatusMessage.collect { message ->
        _uiState.update { current -> current.copy(registerStateMessage = message) }
      }
    }
    viewModelScope.launch {
      CallSessionManager.audioState.collect { audioState ->
        _uiState.update { current ->
          current.copy(
            isMicMuted = audioState.isMicMuted,
            speakerOutput = audioState.speakerOutput,
            availableSpeakerOutputs = audioState.availableSpeakerOutputs,
          )
        }
      }
    }
    viewModelScope.launch {
      CallSessionManager.activeCallDetailResult.collect { detailResult ->
        _uiState.update { current -> current.copy(callDetailResult = detailResult) }
      }
    }
    viewModelScope.launch {
      CallSessionManager.fatalError.collect { fatalError ->
        _uiState.update { current -> current.copy(fatalError = fatalError) }
      }
    }
    viewModelScope.launch {
      CallSessionManager.releaseExtensionState.collect { releaseState ->
        _uiState.update { current -> current.copy(releaseExtensionState = releaseState) }
      }
    }
  }

  fun beginCall() {
    if (isIncomingCall) return
    CallSessionController.beginOutgoingCall(ContextProvider.requireContext(), request)
  }

  fun answerIncomingCall() {
    if (!isIncomingCall) return
    CallSessionController.answerIncomingCall(ContextProvider.requireContext(), request)
  }

  fun resumeActiveCallSession() {
    val activeRequest = CallSessionManager.activeCallRequest.value ?: request
    LinphoneManager.refreshAudioState()
    _uiState.update { current ->
      current.copy(
        destinationNumber = activeRequest.destinationNumber,
        destinationName = activeRequest.destinationName,
        contactImage = activeRequest.contactImage,
        metadata = activeRequest.metadata,
        redactedPhone = activeRequest.redactedPhone,
        callState = CallSessionManager.callState.value,
        callStateMessage = CallSessionManager.callStatusMessage.value,
        registerState = CallSessionManager.registerState.value,
        registerStateMessage = CallSessionManager.registerStatusMessage.value,
        timeCall = CallSessionManager.timerManager.formattedTime.value,
        callDetailResult = CallSessionManager.activeCallDetailResult.value,
        fatalError = CallSessionManager.fatalError.value,
        releaseExtensionState = CallSessionManager.releaseExtensionState.value,
      )
    }
  }

  fun setFatalError(message: String) {
    if (message.isBlank()) {
      CallSessionManager.updateFatalError(null)
    } else {
      CallSessionManager.updateCallState(CallState.Failed, message)
      CallSessionManager.updateFatalError(message)
    }
    _uiState.update { current -> current.copy(fatalError = message.ifBlank { null }) }
  }

  fun endCall() {
    CallSessionController.hangupActiveCall()
  }

  fun toggleMute() {
    viewModelScope.launch {
      LinphoneManager.toggleMute()
    }
  }

  fun cycleSpeakerOutput() {
    viewModelScope.launch {
      LinphoneManager.cycleSpeakerOutput()
    }
  }

  fun sendDtmf(value: String) {
    viewModelScope.launch {
      val sent = LinphoneManager.sendDtmf(value)
      if (!sent) {
        Logger.d("DTMF ignored value=$value state=${_uiState.value.callState}")
      }
    }
  }

  fun selectSpeakerOutput(output: SpeakerOut) {
    viewModelScope.launch {
      LinphoneManager.selectSpeakerOutput(output)
    }
  }

  override fun onCleared() {
    super.onCleared()
    if (CallSessionManager.hasOngoingCallSession()) {
      Logger.d("Call page closed while call is active; preserving background session")
      return
    }
    CallSessionManager.isIncoming = true
    Logger.d("Call page closed; isIncoming=true")
    CallSessionManager.resetCallSession()
    CallWebSocket.closeWebSocketConnection()
  }

  fun releaseExtention() {
    CallSessionController.releaseExtensionAsync(request)
  }

  class Factory(
    private val request: CallRequest,
    private val isIncomingCall: Boolean = false,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      if (modelClass.isAssignableFrom(CallViewModel::class.java)) {
        return CallViewModel(
          request = request,
          isIncomingCall = isIncomingCall,
        ) as T
      }
      throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
  }
}
