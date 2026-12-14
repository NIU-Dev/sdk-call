package com.neo.lib_call.core

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.neo.lib_call.model.CallRequest
import com.neo.lib_call.model.CallState
import com.neo.lib_call.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service keeping the active SIP call alive when the app moves to the background or its
 * task is removed from Recents.
 */
internal class NeoCallService : Service() {
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var observerJob: Job? = null
  private var hasSeenActiveState = false

  @Volatile
  private var isEndingFromNotification = false

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_END_CALL -> {
        isEndingFromNotification = true
        ensureForegroundStartedIfNeeded()
        Logger.d("NeoCallService received ACTION_END_CALL")
        CallSessionController.endActiveCallAndCleanup {
          serviceScope.launch {
            stopForegroundAndSelf()
          }
        }
      }

      ACTION_STOP -> {
        ensureForegroundStartedIfNeeded()
        Logger.d("NeoCallService received ACTION_STOP")
        stopForegroundAndSelf()
      }

      else -> {
        if (!hasAudioRecordPermission()) {
          Logger.e("Cannot start NeoCallService without RECORD_AUDIO permission")
          stopSelf()
          return START_NOT_STICKY
        }

        isEndingFromNotification = false
        val currentState = CallSessionManager.callState.value
        if (currentState in ACTIVE_STATES || LinphoneManager.hasActiveCall()) {
          hasSeenActiveState = true
        }

        ensureForegroundStartedIfNeeded()
        IncomingCallNotificationManager.dismiss()
        startObservingSession()

        if (!CallSessionManager.hasOngoingCallSession()) {
          Logger.d("No active call session when NeoCallService started; stopping")
          stopForegroundAndSelf()
        }
      }
    }
    return START_NOT_STICKY
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    super.onTaskRemoved(rootIntent)
    if (CallSessionManager.hasOngoingCallSession()) {
      Logger.d("Task removed while call is active; keeping NeoCallService running")
      return
    }
    Logger.d("Task removed with no active call; stopping NeoCallService")
    stopForegroundAndSelf()
  }

  override fun onDestroy() {
    isEndingFromNotification = false
    isForegroundActive = false
    observerJob?.cancel()
    serviceScope.cancel()
    OngoingCallNotificationManager.dismiss(applicationContext)
    Logger.d("NeoCallService destroyed")
    super.onDestroy()
  }

  // class bantuan untuk observe combine dibawah
  private data class CombineResult(
    val callState: CallState,
    val callRequest: CallRequest?,
  )

  private fun startObservingSession() {
    if (observerJob?.isActive == true) return

    observerJob = serviceScope.launch {
      combine(
        CallSessionManager.callState,
        CallSessionManager.activeCallRequest,
      ) { state, request ->
        CombineResult(state, request)
      }.collect { result ->
        val state = result.callState
        val request = result.callRequest

        // update timer call
        if (state in ACTIVE_STATES || LinphoneManager.hasActiveCall()) {
          hasSeenActiveState = true
          OngoingCallNotificationManager.update(
            context = applicationContext,
            request = request,
            callState = state,
            connectedAtMillis = CallSessionManager.connectedAtMillis,
          )
        }
        // matikan call saat sesi call ada namun linphone tidak ada active call
        else if (hasSeenActiveState && !LinphoneManager.hasActiveCall()) {
          if (isEndingFromNotification) {
            Logger.d("Skipping observer stop while ACTION_END_CALL cleanup is running")
            return@collect
          }

          Logger.d("Call session finished state=$state; stopping NeoCallService")
          if (!CallSessionManager.isCallActivityAlive &&
            state in setOf(CallState.Ended, CallState.Failed)
          ) {
            CallSessionController.cleanupWhenCallEndedWithoutUi()
          }
          stopForegroundAndSelf()
        }
      }
    }
  }

  private fun ensureForegroundStartedIfNeeded() {
    if (isForegroundActive || !hasAudioRecordPermission()) return

    val notification = OngoingCallNotificationManager.build(
      context = applicationContext,
      request = CallSessionManager.activeCallRequest.value,
      callState = CallSessionManager.callState.value,
      connectedAtMillis = CallSessionManager.connectedAtMillis,
    )
    val foregroundServiceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    } else {
      0
    }
    ServiceCompat.startForeground(
      this,
      OngoingCallNotificationManager.NOTIFICATION_ID,
      notification,
      foregroundServiceType,
    )
    isForegroundActive = true
    Logger.d("NeoCallService entered foreground")
  }

  private fun stopForegroundAndSelf() {
    isEndingFromNotification = false
    isForegroundActive = false
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    OngoingCallNotificationManager.dismiss(applicationContext)
    stopSelf()
  }

  private fun hasAudioRecordPermission(): Boolean {
    return ContextCompat.checkSelfPermission(
      applicationContext,
      Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED
  }

  companion object {
    private const val ACTION_START_OR_UPDATE = "com.neo.lib_call.action.START_OR_UPDATE_CALL"
    private const val ACTION_END_CALL = "com.neo.lib_call.action.END_ONGOING_CALL"
    private const val ACTION_STOP = "com.neo.lib_call.action.STOP_CALL_SERVICE"

    @Volatile
    private var isForegroundActive = false

    fun start(context: Context) {
      val appContext = context.applicationContext
      val intent = Intent(appContext, NeoCallService::class.java).apply {
        action = ACTION_START_OR_UPDATE
      }
      ContextCompat.startForegroundService(appContext, intent)
    }

    fun stop(context: Context) {
      val appContext = context.applicationContext
      if (!isForegroundActive) return
      appContext.stopService(Intent(appContext, NeoCallService::class.java))
    }

    fun createEndCallIntent(context: Context): Intent {
      return Intent(context.applicationContext, NeoCallService::class.java).apply {
        action = ACTION_END_CALL
      }
    }

    private val ACTIVE_STATES = setOf(
      CallState.Initializing,
      CallState.Dialing,
      CallState.Ringing,
      CallState.Connected,
    )
  }
}
