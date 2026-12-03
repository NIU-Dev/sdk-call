package com.neo.lib_call.core

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.neo.lib_call.api.CallSdk
import com.neo.lib_call.model.CallRequest
import com.neo.lib_call.model.CallState
import com.neo.lib_call.model.RegisterState
import com.neo.lib_call.model.ReleaseExtensionState
import com.neo.lib_call.model.SipCredentials
import com.neo.lib_call.util.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates call session lifecycle, WebSocket signaling, SIP registration, and cleanup
 * independently from UI components so calls can continue in the background.
 */
internal object CallSessionController {
  private const val CALL_WEBSOCKET_URL = "wss://api-dial.neokarya.co.id"
  private const val DEFAULT_CLEANUP_TIMEOUT_MS = 3_000L

  private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val releaseMutex = Mutex()
  private val gson = Gson()

  @Volatile
  private var registeredAccount: LinphoneManager.RegisteredSipAccount? = null

  @Volatile
  private var extensionReleasedForSession = false

  fun beginOutgoingCall(context: Context, request: CallRequest) {
    if (CallSessionManager.hasOngoingCallSession()) {
      Logger.d("Ignoring beginOutgoingCall because a call session is already active")
      return
    }

    extensionReleasedForSession = false
    registeredAccount = null
    CallSessionManager.prepareForNewSession(request = request, incoming = false)
    CallSessionManager.updateCallState(CallState.Initializing, "Preparing call")
    NeoCallService.start(context)

    sessionScope.launch {
      val repo = CallApiRepository(ApiClient.api)
      val isRegistered = registerSip(repo, request)
      if (!isRegistered) {
        NeoCallService.stop(context)
        return@launch
      }

      registeredAccount = LinphoneManager.activeSipAccountOrNull()
      connectCallWebSocket()
      startOutgoingCallRequest(repo, request)
    }
  }

  fun answerIncomingCall(context: Context, request: CallRequest) {
    extensionReleasedForSession = false
    registeredAccount = LinphoneManager.activeSipAccountOrNull()
    CallSessionManager.prepareForNewSession(request = request, incoming = true)
    NeoCallService.start(context)

    try {
      LinphoneManager.answerIncomingCall()
    } catch (throwable: Throwable) {
      Logger.e("Unable to answer incoming call", throwable)
      CallSessionManager.updateCallState(
        CallState.Failed,
        throwable.message ?: "Failed to answer incoming call",
      )
      CallSessionManager.updateFatalError(
        throwable.message ?: "Failed to answer incoming call",
      )
      NeoCallService.stop(context)
    }
  }

  fun hangupActiveCall() {
    sendHangupWebSocket()
    LinphoneManager.endCall()
  }

  fun releaseExtensionAsync(request: CallRequest? = CallSessionManager.activeCallRequest.value) {
    sessionScope.launch {
      releaseExtensionInternal(request)
    }
  }

  fun endActiveCallAndCleanup(
    timeoutMs: Long = DEFAULT_CLEANUP_TIMEOUT_MS,
    onComplete: (() -> Unit)? = null,
  ) {
    hangupActiveCall()
    sessionScope.launch {
      try {
        withTimeoutOrNull(timeoutMs) {
          finishCleanupSuspend()
        }
      } finally {
        ensureTerminalReleaseAndSessionCleanup()
        onComplete?.invoke()
      }
    }
  }

  private fun ensureTerminalReleaseAndSessionCleanup() {
    if (CallSessionManager.releaseExtensionState.value == ReleaseExtensionState.Loading) {
      CallSessionManager.updateReleaseExtensionState(ReleaseExtensionState.Failed)
    }
    if (!CallSessionManager.isCallActivityAlive) {
      CallWebSocket.closeWebSocketConnection()
      CallSessionManager.isIncoming = true
      CallSessionManager.resetCallSession()
    }
    NeoCallService.stop(ContextProvider.requireContext())
  }

  suspend fun finishCleanupSuspend() {
    releaseExtensionInternal(CallSessionManager.activeCallRequest.value)
    ensureTerminalReleaseAndSessionCleanup()
  }

  fun cleanupWhenCallEndedWithoutUi() {
    sessionScope.launch {
      try {
        withTimeoutOrNull(DEFAULT_CLEANUP_TIMEOUT_MS, {
          finishCleanupSuspend()
        })
      } finally {
        ensureTerminalReleaseAndSessionCleanup()
      }
    }
  }

  private suspend fun registerSip(repo: CallApiRepository, request: CallRequest): Boolean {
    CallSessionManager.updateCallState(CallState.Initializing, "Preparing call")
    val registerRequest = RegisterRequest(
      callerMobile = request.metadata["customer_id"] ?: "",
      name = request.metadata["customer_name"] ?: "",
    )
    val result = repo.register(request = registerRequest)
    if (result.isFailure) {
      val throwable = result.exceptionOrNull()
      val message = throwable?.message ?: "Failed register api"
      CallSessionManager.updateCallState(CallState.Failed, message)
      CallSessionManager.updateFatalError(message)
      return false
    }

    val data = result.getOrNull()
    return try {
      val credential = SipCredentials(
        username = data?.extension.orEmpty(),
        password = data?.password.orEmpty(),
        domain = data?.domain.orEmpty(),
      )
      val registerSip = CallSdk.register(credentials = credential)
      if (registerSip.isFailure) {
        val message = registerSip.exceptionOrNull()?.message ?: "Failed register api"
        CallSessionManager.updateCallState(CallState.Failed, message)
        CallSessionManager.updateFatalError(message)
        false
      } else {
        true
      }
    } catch (exception: Exception) {
      val message = exception.message ?: "Failed register api"
      CallSessionManager.updateCallState(CallState.Failed, message)
      CallSessionManager.updateFatalError(message)
      false
    }
  }

  private suspend fun startOutgoingCallRequest(repo: CallApiRepository, request: CallRequest) {
    try {
      Logger.d("Call flow started through hitCallApi; isIncoming=false")
      check(CallSessionManager.registerState.value == RegisterState.Ok) {
        "SIP account is not registered. Call CallSdk.register(...) first."
      }
      CallSessionManager.updateCallState(CallState.Dialing, "Dialing")

      val startCall = repo.requestCall(
        CallApiRequest(
          number = request.destinationNumber,
          agenExtention = registeredAccount?.username.orEmpty(),
          device = "mobile",
          metadata = request.metadata,
        )
      )
      startCall.onFailure { throwable ->
        throw throwable
      }
      startCall.onSuccess { response ->
        CallSessionManager.activeCallId = response.callId
      }
    } catch (throwable: Throwable) {
      Logger.e("Unable to start SIP call", throwable)
      val errorMessage = throwable.message ?: "Failed to start SIP call"
      CallSessionManager.updateCallState(CallState.Failed, errorMessage)
      CallSessionManager.updateFatalError(errorMessage)
      NeoCallService.stop(ContextProvider.requireContext())
    }
  }

  private fun connectCallWebSocket() {
    CallWebSocket.connectWebSocket(
      url = CALL_WEBSOCKET_URL,
      token = "",
      onOpen = {
        val account = registeredAccount
        CallWebSocket.sendMessage(
          gson.toJson(
            WsRequest(
              type = "REGISTER_CALL",
              username = account?.username.orEmpty(),
              domain = account?.domain.orEmpty(),
              agentExtention = account?.username.orEmpty(),
            )
          )
        )
      },
      onMessage = { rawMessage ->
        handleWebSocketMessage(rawMessage)
      },
      onFailure = {
        CallSessionManager.updateCallState(CallState.Failed, "Failed connect socket")
      },
      onClosed = {},
    )
  }

  private fun handleWebSocketMessage(rawMessage: String) {
    try {
      val data = gson.fromJson(rawMessage, WsResponse::class.java) ?: return
      val activeCallId = CallSessionManager.activeCallId
      val agentUsername = registeredAccount?.username
      val matchesActiveCall = activeCallId != null && data.callId == activeCallId

      if (matchesActiveCall &&
        data.agentExtension == agentUsername &&
        data.billsec == null
      ) {
        when (data.event) {
          "RINGING" -> {
            if (data.purpose == "customer") {
              CallSessionManager.updateCallState(CallState.Ringing, "Ringing..")
            }
          }

          "ANSWERED" -> {
            if (data.purpose == "customer") {
              CallSessionManager.updateCallState(CallState.Connected, CallState.Connected.name)
            }
          }

          "FAILED" -> {
            CallSessionManager.updateCallState(CallState.Ended, CallState.Ended.name)
          }

          "CALL_FAILED",
          "NO_ANSWER",
            -> {
            CallSessionManager.updateCallState(CallState.Failed, data.reason.orEmpty())
          }

          "BUSY" -> {
            CallSessionManager.updateCallState(CallState.Ended, "Busy")
          }
        }
      }

      if (matchesActiveCall &&
        data.purpose == "agent" &&
        data.agentExtension == agentUsername &&
        data.billsec != null
      ) {
        CallSessionManager.updateCallDetailResult(rawMessage)
      }
    } catch (exception: Exception) {
      Logger.e("Unable to process call event", exception)
    }
  }

  private fun sendHangupWebSocket() {
    CallWebSocket.sendMessage(
      gson.toJson(
        SessionHangupWsRequest(
          type = "HANGUP",
          agentExtension = registeredAccount?.username.orEmpty(),
        )
      )
    )
  }

  private suspend fun releaseExtensionInternal(request: CallRequest?) {
    val account = registeredAccount ?: LinphoneManager.activeSipAccountOrNull()
    releaseExtensionWith(
      request = request,
      accountUsername = account?.username,
      repositoryProvider = {
        CallApiRepository(ApiClient.api)
      },
      unregisterAccount = {
        CallSdk.unregister()
      }
    )
  }

  internal suspend fun releaseExtensionWith(
    request: CallRequest?,
    accountUsername: String?,
    repositoryProvider: () -> CallApiRepository,
    unregisterAccount: suspend () -> Result<Unit>,
  ) {
    releaseMutex.withLock {
      if (extensionReleasedForSession) {
        return
      }

      CallSessionManager.updateReleaseExtensionState(ReleaseExtensionState.Loading)
      var finalState: ReleaseExtensionState = ReleaseExtensionState.Failed
      try {
        if (accountUsername.isNullOrBlank()) {
          finalState = ReleaseExtensionState.Success
          return
        }

        val result = repositoryProvider().release(
          ReleaseRequest(
            extension = accountUsername,
            callerMobile = request?.metadata?.getOrDefault("customer_id", "").orEmpty()
          )
        )

        unregisterAccount()

        if (result.isSuccess) {
          finalState = ReleaseExtensionState.Success
        } else {
          Logger.e("Release extension API failed", result.exceptionOrNull())
          finalState = ReleaseExtensionState.Failed
        }
      } catch (cancelled: CancellationException) {
        Logger.e("Release extension cancelled or timed out", cancelled)
        throw cancelled
      } catch (throwable: Throwable) {
        Logger.e("Unexpected error releasing extension", throwable)
        finalState = ReleaseExtensionState.Failed
      } finally {
        registeredAccount = null
        extensionReleasedForSession = true
        if (CallSessionManager.releaseExtensionState.value == ReleaseExtensionState.Loading) {
          CallSessionManager.updateReleaseExtensionState(finalState)
        }
      }
    }
  }
}

private data class SessionHangupWsRequest(
  @SerializedName("type")
  val type: String,
  @SerializedName("agentExtension")
  val agentExtension: String,
)
