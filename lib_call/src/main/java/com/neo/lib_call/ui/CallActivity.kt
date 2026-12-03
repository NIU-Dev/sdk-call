package com.neo.lib_call.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neo.lib_call.api.CallSdk
import com.neo.lib_call.core.CallSessionManager
import com.neo.lib_call.core.NeoCallService
import com.neo.lib_call.model.CallRequest
import com.neo.lib_call.model.CallState
import com.neo.lib_call.model.ReleaseExtensionState
import com.neo.lib_call.util.Colors
import com.neo.lib_call.util.IntentKeys
import com.neo.lib_call.util.Logger
import com.neo.lib_call.util.MetadataConverter
import java.io.Serializable

internal class CallActivity : ComponentActivity() {
  private val viewModel: CallViewModel by viewModels {
    CallViewModel.Factory(
      request = parseRequest(intent),
      isIncomingCall = intent.getBooleanExtra(
        IntentKeys.EXTRA_INCOMING_CALL,
        CallSessionManager.isIncoming,
      ),
    )
  }

  private var callIsConnected = CallSessionManager.wasCallConnected

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    CallSessionManager.isCallActivityAlive = true
    if (!isResumingLaunch(intent)) {
      CallSessionManager.updateReleaseExtensionState(ReleaseExtensionState.None)
      CallSessionManager.updateFatalError(null)
    }

    enableEdgeToEdge()
    setContent {
      val state by viewModel.uiState.collectAsStateWithLifecycle()
      val showLoading = state.callState == CallState.Initializing ||
        state.releaseExtensionState == ReleaseExtensionState.Loading
      val isResuming = remember { isResumingLaunch(intent) }
      val permissions = remember { requiredPermissions() }
      val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
      ) { grantResults ->
        val audioGranted = grantResults[Manifest.permission.RECORD_AUDIO] == true ||
          hasRecordAudioPermission()
        if (audioGranted) {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            grantResults[Manifest.permission.POST_NOTIFICATIONS] == false
          ) {
            Logger.d("POST_NOTIFICATIONS denied; continuing call without visible notification")
          }
          startOrAnswerCall()
        } else {
          viewModel.setFatalError("Permission audio tidak lengkap. Aplikasi akan ditutup.")
          viewModel.releaseExtention()
        }
      }

      LaunchedEffect(Unit) {
        if (isResuming) {
          viewModel.resumeActiveCallSession()
          return@LaunchedEffect
        }

        val allGranted = permissions.all { permission ->
          ContextCompat.checkSelfPermission(
            this@CallActivity,
            permission
          ) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
          startOrAnswerCall()
        } else {
          permissionLauncher.launch(permissions)
        }
      }

      if (state.callState == CallState.Connected || CallSessionManager.wasCallConnected) {
        callIsConnected = true
      }

      LaunchedEffect(state.releaseExtensionState) {
        if (state.releaseExtensionState in listOf(
            ReleaseExtensionState.Success,
            ReleaseExtensionState.Failed
          )
        ) {
          setResult(RESULT_OK, buildResultIntent(state.callDetailResult))
          NeoCallService.stop(this@CallActivity)
          finish()
        }
      }

      if (showLoading) {
        Loading("Loading..") { }
      }

      KeepScreenOn()
      SetSystemBarAppearance(true)

      MaterialTheme {
        CallScreen(
          state = state,
          onEndCallClick = {
            if (showLoading) {
              Logger.e("can't end call when loading")
              return@CallScreen
            }
            viewModel.endCall()
            setResult(RESULT_OK, buildResultIntent(state.callDetailResult))
            viewModel.releaseExtention()
          },
          isMicMuted = state.isMicMuted,
          speakerOutput = state.speakerOutput,
          onMuteClick = { viewModel.toggleMute() },
          onSpeakerOutputSelected = { output -> viewModel.selectSpeakerOutput(output) },
          onNumpadClick = { digit -> viewModel.sendDtmf(digit) },
          onError = {
            viewModel.setFatalError("")
            viewModel.releaseExtention()
          }
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (isResumingLaunch(intent)) {
      viewModel.resumeActiveCallSession()
    }
  }

  override fun onDestroy() {
    if (!isChangingConfigurations) {
      CallSessionManager.isCallActivityAlive = false
    }
    super.onDestroy()
  }

  private fun startOrAnswerCall() {
    if (viewModel.isIncomingCall) {
      viewModel.answerIncomingCall()
    } else {
      viewModel.beginCall()
    }
  }

  private fun hasRecordAudioPermission(): Boolean {
    return ContextCompat.checkSelfPermission(
      this,
      Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED
  }

  private fun buildResultIntent(callDetailResult: String): Intent {
    return Intent().apply {
      putExtra(CallSdk.IS_CALL_CONNECT, callIsConnected or CallSessionManager.wasCallConnected)
      if (callDetailResult.isNotBlank()) {
        putExtra(CallSdk.CALL_DETAIL_RESULT, callDetailResult)
      }
    }
  }

  companion object {
    fun createIntent(context: Context, request: CallRequest): Intent {
      return Intent(context, CallActivity::class.java).apply {
        putExtra(IntentKeys.EXTRA_DESTINATION_NUMBER, request.destinationNumber)
        putExtra(IntentKeys.EXTRA_DESTINATION_NAME, request.destinationName)
        putExtra(IntentKeys.EXTRA_CONTACT_IMAGE, request.contactImage)
        putExtra(IntentKeys.EXTRA_METADATA, MetadataConverter.toHashMap(request.metadata))
        putExtra(IntentKeys.EXTRA_INCOMING_CALL, false)
        putExtra(IntentKeys.EXTRA_REDACTED_PHONE, request.redactedPhone)
      }
    }

    fun createIncomingIntent(context: Context, request: CallRequest): Intent {
      return createIntent(context, request).apply {
        putExtra(IntentKeys.EXTRA_INCOMING_CALL, true)
      }
    }

    fun createResumeIntent(context: Context, request: CallRequest?): Intent {
      val intent = if (request != null) {
        createIntent(context, request).apply {
          putExtra(IntentKeys.EXTRA_INCOMING_CALL, CallSessionManager.isIncoming)
        }
      } else {
        Intent(context, CallActivity::class.java)
      }
      return intent.apply {
        putExtra(IntentKeys.EXTRA_RESUME_CALL, true)
        addFlags(
          Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        )
      }
    }

    private fun isResumingLaunch(intent: Intent): Boolean {
      if (intent.getBooleanExtra(IntentKeys.EXTRA_RESUME_CALL, false)) {
        return true
      }
      val isIncomingLaunch = intent.getBooleanExtra(IntentKeys.EXTRA_INCOMING_CALL, false)
      return if (isIncomingLaunch) {
        CallSessionManager.wasCallConnected && CallSessionManager.hasOngoingCallSession()
      } else {
        CallSessionManager.hasOngoingCallSession()
      }
    }

    private fun parseRequest(intent: Intent): CallRequest {
      val destinationNumber = intent.getStringExtra(IntentKeys.EXTRA_DESTINATION_NUMBER)
      if (destinationNumber == null) {
        val activeRequest = CallSessionManager.activeCallRequest.value
        if (activeRequest != null) return activeRequest
        throw IllegalArgumentException("Missing destination number for CallActivity.")
      }

      val destinationName = intent.getStringExtra(IntentKeys.EXTRA_DESTINATION_NAME)
      val contactImage = intent.getStringExtra(IntentKeys.EXTRA_CONTACT_IMAGE)
      val redactedPhone = intent.getBooleanExtra(IntentKeys.EXTRA_REDACTED_PHONE, false)

      return CallRequest(
        destinationNumber = destinationNumber,
        destinationName = destinationName,
        contactImage = contactImage,
        redactedPhone = redactedPhone,
        metadata = MetadataConverter.fromSerializable(
          serializableExtra(
            intent,
            IntentKeys.EXTRA_METADATA
          )
        ),
      )
    }

    private fun serializableExtra(intent: Intent, key: String): Serializable? {
      return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getSerializableExtra(key, HashMap::class.java)
      } else {
        @Suppress("DEPRECATION")
        intent.getSerializableExtra(key)
      }
    }

    private fun requiredPermissions(): Array<String> {
      return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
          Manifest.permission.RECORD_AUDIO,
          Manifest.permission.POST_NOTIFICATIONS,
        )
      } else {
        arrayOf(
          Manifest.permission.RECORD_AUDIO,
        )
      }
    }
  }
}


@Composable
private fun Loading(message: String, onDismissRequest: () -> Unit) {
  Dialog(
    onDismissRequest = onDismissRequest,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false
    )
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.15f)),
      contentAlignment = Alignment.Center
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
          .padding(24.dp)
          .background(Color.White, RoundedCornerShape(12.dp))
          .padding(24.dp)
      ) {
        CircularProgressIndicator(modifier = Modifier.size(32.dp), color = Colors.Orange500)
        Text(message, Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
      }
    }
  }
}


@Composable
fun KeepScreenOn() {
  val context = LocalContext.current
  DisposableEffect(Unit) {
    val window = context.findActivity()?.window
    window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    onDispose {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }
}

// Helper untuk mengekstrak Activity dari Context (menangani ContextWrapper)
private fun Context.findActivity(): Activity? {
  var currentContext = this
  while (currentContext is ContextWrapper) {
    if (currentContext is Activity) return currentContext
    currentContext = currentContext.baseContext
  }
  return null
}
