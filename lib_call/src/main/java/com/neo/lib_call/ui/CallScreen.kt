package com.neo.lib_call.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import cc.neo.sdkcall.ui.DialPad
import coil.compose.AsyncImage
import com.neo.lib_call.R
import com.neo.lib_call.model.CallState
import com.neo.lib_call.model.RegisterState
import com.neo.lib_call.model.SpeakerOut
import com.neo.lib_call.util.Colors

/**
 * Created by Kharozim
 * 30/04/26 - kharozim.wrk@gmail.com
 * Copyright (c) 2026. My Application
 * All Rights Reserved
 */
@Composable
internal fun CallScreen(
  isMicMuted: Boolean,
  speakerOutput: SpeakerOut?,
  state: CallUiState,
  onMuteClick: () -> Unit,
  onSpeakerOutputSelected: (SpeakerOut) -> Unit,
  onNumpadClick: (number: String) -> Unit,
  onEndCallClick: () -> Unit,
  onError: () -> Unit,
) {
  val context = LocalContext.current
  var showDialPad by rememberSaveable { mutableStateOf(false) }
  var showSpeakerDialog by rememberSaveable { mutableStateOf(false) }
  val backPressDelay = 1500L
  var lastBackTimePress by remember { mutableLongStateOf(0L) }

  BackHandler {
    when {
      showSpeakerDialog -> {
        showSpeakerDialog = false
      }

      showDialPad -> {
        showDialPad = false
      }

      else -> {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastBackTimePress < backPressDelay) {
          onEndCallClick()
        } else {
          lastBackTimePress = currentTime
          Toast.makeText(
            context,
            "Press again to end call",
            Toast.LENGTH_SHORT
          ).show()
        }
      }
    }
  }

  if (!state.fatalError.isNullOrEmpty()) {
    ErrorDialog(state.fatalError.filterErrorMessage()) {
      onError()
    }
  }

  Scaffold(
    modifier = Modifier
      .fillMaxSize()
      .navigationBarsPadding(),
    containerColor = Color.White
  ) { padding ->
    Box {
//      MultiLayerGradientBackground()
      Column(
        modifier = Modifier
          .padding(padding)
          .fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp)
        ) {
          Text(
            text = state.metadata["call_title"] ?: "Telepon Customer",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
          )
//          Text(
//            text = "SIP: ${state.registerState.name}",
//            color = state.registerState.statusColor(),
//            style = MaterialTheme.typography.bodySmall,
//            modifier = Modifier.padding(top = 6.dp)
//          )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          AsyncImage(
            model = state.contactImage,
            contentDescription = null,
            placeholder = painterResource(R.drawable.ic_placeholder_person),
            error = painterResource(R.drawable.ic_placeholder_person),
            contentScale = ContentScale.Crop,
            modifier = Modifier
              .size(125.dp)
              .clip(RoundedCornerShape(32.dp))
          )

          Spacer(modifier = Modifier.height(24.dp))
          Text(
            text = state.destinationName.orEmpty().ifEmpty { "Unknown Name" },
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color.DarkGray
          )
          Spacer(modifier = Modifier.height(8.dp))
          val destination = if (state.redactedPhone) state.destinationNumber.toRedacted() else state.destinationNumber

          Text(
            text = destination.ifEmpty { "Unknown Number" },
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = Color.Gray,
            modifier = Modifier
              .background(
                Color(0xFFF0F1F3),
                CircleShape
              )
              .border(
                1.dp,
                Color(0xFFE1E1E1),
                CircleShape
              )
              .padding(vertical = 4.dp, horizontal = 12.dp)
          )
          Spacer(modifier = Modifier.height(24.dp))
          Text(
            text = state.timeCall,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = Color.DarkGray
          )
          if (state.callStateMessage.isNotEmpty()) {
            Text(
              text = state.callStateMessage,
              color = Color(0xFFFF5722),
              style = MaterialTheme.typography.bodyMedium
            )
          }
        }

        Row(
          horizontalArrangement = Arrangement.SpaceBetween,
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 15.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          RoundIconButton(
            icon = when (speakerOutput) {
              SpeakerOut.Bluethooth -> SpeakerBluetooth
              SpeakerOut.Headphone -> SpeakerHeadphone
              else -> Icons.AutoMirrored.Outlined.VolumeUp
            },
            label = state.metadata["call_btn_speaker"] ?: "Speaker",
            onClick = { showSpeakerDialog = true },
            backgroundColor = if (speakerOutput == SpeakerOut.LoadSpeaker) Colors.Orange500 else
              Colors.Orange10,
            iconTint = if (speakerOutput == SpeakerOut.LoadSpeaker) Color.White else
              Colors.Orange500,
            enabled = state.callState !in listOf(
              CallState.Ended,
              CallState.Failed
            ) && state.registerState != RegisterState.Failed
          )

          RoundIconButton(
            icon = Icons.Filled.Dialpad,
            label = state.metadata["call_numpad"] ?: "Numpad",
            onClick = { showDialPad = true },
            enabled = state.callState == CallState.Connected
          )

          RoundIconButton(
            icon = Icons.Default.MicOff,
            label = state.metadata["call_btn_mute"] ?: "Mute",
            onClick = onMuteClick,
            backgroundColor = if (isMicMuted) Colors.Orange500 else Colors.Orange10,
            iconTint = if (isMicMuted) Color.White else Colors.Orange500,
            enabled = state.callState == CallState.Connected
          )
        }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 55.dp),
          horizontalArrangement = Arrangement.Center
        ) {
          RoundIconButton(
            icon = Icons.Filled.Close,
            label = "",
            onClick = onEndCallClick,
            backgroundColor = Colors.Red500,
            iconTint = Color.White
          )
//          if (callStatus == "incoming") {
//            Spacer(modifier = Modifier.width(60.dp))
//            RoundIconButton(
//              icon = Icons.Default.Phone,
//              label = "",
//              onClick = onAnswerCallClick,
//              backgroundColor = Color.Green,
//              iconTint = Color.White
//            )
//          }
        }
      }

      AnimatedVisibility(
        visible = showDialPad,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = Modifier
          .fillMaxWidth()
          .zIndex(2f)
          .align(Alignment.BottomCenter)
      ) {
        Surface(tonalElevation = 8.dp) {
          DialPad(onKeyPress = { if (it == "close") showDialPad = false else onNumpadClick(it) })
        }
      }

      if (showSpeakerDialog) {
        SpeakerOutputDialog(
          currentOutput = speakerOutput,
          availableOutputs = state.availableSpeakerOutputs,
          onDismiss = { showSpeakerDialog = false },
          onSelect = { output ->
            showSpeakerDialog = false
            onSpeakerOutputSelected(output)
          }
        )
      }
    }
  }
}

private fun String.toRedacted(): String {
  val length = this.length
  return when {
    // Jika terlalu pendek (0 - 2 karakter), tidak ada bagian tengah yang bisa disensor
    (length <= 2) -> this

    // Jika 6 karakter atau kurang (3 - 6 karakter): 1 awal + (*) + 1 akhir
    (length <= 6) -> {
      val start = this.take(1)
      val end = this.takeLast(1)
      val masked = "*".repeat(length - 2)
      "$start$masked$end"
    }

    // Jika lebih dari 6 karakter: 3 awal + (*) + 3 akhir
    else -> {
      val start = this.take(3)
      val end = this.takeLast(3)
      val masked = "*".repeat(length - 6)
      "$start$masked$end"
    }
  }
}

private fun String.filterErrorMessage(): String {
  return when {
    this.contains("Unable to resolve host", ignoreCase = true) -> "Failed connect to server"
    else -> this
  }
}

@Composable
private fun SpeakerOutputDialog(
  currentOutput: SpeakerOut?,
  availableOutputs: List<SpeakerOut>,
  onDismiss: () -> Unit,
  onSelect: (SpeakerOut) -> Unit,
) {
  val orderedOutputs = remember(availableOutputs) {
    listOf(
      SpeakerOut.Earpiece,
      SpeakerOut.LoadSpeaker,
      SpeakerOut.Bluethooth,
      SpeakerOut.Headphone,
    ).filter { availableOutputs.contains(it) }
  }

  Dialog(onDismissRequest = onDismiss) {
    Surface(shape = RoundedCornerShape(16.dp)) {
      Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Text(
          text = "Audio output",
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )

        if (orderedOutputs.isEmpty()) {
          Text(
            text = "No audio output available",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
          )
        } else {
          orderedOutputs.forEach { output ->
            SpeakerOutputRow(
              output = output,
              selected = output == currentOutput,
              onClick = { onSelect(output) }
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SpeakerOutputRow(
  output: SpeakerOut,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 20.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = output.icon(),
        contentDescription = null,
        tint = if (selected) Color(0xFF00BABD) else Color(0xFF17666A)
      )
      Text(
        text = output.label(),
        modifier = Modifier.padding(start = 12.dp),
        style = MaterialTheme.typography.bodyLarge
      )
    }
    if (selected) {
      Icon(
        imageVector = Icons.Default.Check,
        contentDescription = null,
        tint = Color(0xFF00BABD)
      )
    }
  }
}

private fun SpeakerOut.label(): String {
  return when (this) {
    SpeakerOut.Earpiece -> "Earpiece"
    SpeakerOut.LoadSpeaker -> "Load speaker"
    SpeakerOut.Bluethooth -> "Bluetooth"
    SpeakerOut.Headphone -> "Headphone"
  }
}

private fun SpeakerOut.icon() = when (this) {
  SpeakerOut.Earpiece -> Icons.AutoMirrored.Outlined.VolumeUp
  SpeakerOut.LoadSpeaker -> Icons.AutoMirrored.Outlined.VolumeUp
  SpeakerOut.Bluethooth -> SpeakerBluetooth
  SpeakerOut.Headphone -> SpeakerHeadphone
}

private fun RegisterState.statusColor(): Color {
  return when (this) {
    RegisterState.Ok -> Color(0xFF008A6A)
    RegisterState.Failed -> Color.Red
    RegisterState.Progress,
    RegisterState.Refreshing,
      -> Color(0xFF17666A)

    RegisterState.None,
    RegisterState.Cleared,
      -> Color.Gray
  }
}

@Composable
private fun MultiLayerGradientBackground() {
  Box(modifier = Modifier.fillMaxSize()) {
    Box(
      modifier = Modifier
        .matchParentSize()
        .background(
          Brush.horizontalGradient(
            listOf(
              Color(0xFFFFF4DF),
              Color(0xFFFFFFFF),
              Color(0xFFDAFFFF)
            )
          )
        )
    )
    Box(
      modifier = Modifier
        .matchParentSize()
        .background(Brush.verticalGradient(listOf(Color(0x00F6F6F6), Color(0xFFF6F6F6))))
    )
  }
}

@Composable
fun RoundIconButton(
  icon: ImageVector,
  label: String,
  onClick: () -> Unit,
  backgroundColor: Color = Colors.Orange10,
  iconTint: Color = Colors.Orange500,
  enabled: Boolean = true,
) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
      modifier = Modifier
        .size(72.dp)
        .clip(CircleShape)
        .background(if (enabled) backgroundColor else backgroundColor.copy(0.4f))
        .clickable(enabled = enabled, onClick = onClick),
      contentAlignment = Alignment.Center
    ) {
      Icon(icon, contentDescription = label, tint = if (enabled) iconTint else iconTint.copy(0.4f))
    }
    if (label.isNotBlank()) {
      Spacer(Modifier.height(8.dp))
      Text(
        text = label,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = if (enabled) Colors.Gray600 else Colors.Gray600.copy(0.4f)
      )
    }
  }
}

@Composable
private fun ErrorDialog(message: String, onDismiss: () -> Unit) {
  SetSystemBarAppearance(false)
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = true,
    ),
  ) {
    Box(
      contentAlignment = Alignment.Center,
      modifier = Modifier
        .fillMaxSize()
        .clickable(
          indication = null,
          interactionSource = remember { MutableInteractionSource() }) { onDismiss() }
        .background(Color.Black.copy(alpha = 0.15f))
        .padding(horizontal = 24.dp)
    ) {
      Text(
        message, Modifier
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
          ) {}
          .background(Color.White, RoundedCornerShape(12.dp))
          .padding(vertical = 12.dp, horizontal = 18.dp)
      )
    }
  }
}

@Preview
@Composable
private fun Prev() {
  MaterialTheme {
    CallScreen(
      isMicMuted = false,
      speakerOutput = SpeakerOut.LoadSpeaker,
      state = CallUiState(
        destinationNumber = "08123123",
        destinationName = "Ira Adi",
        contactImage = "cumi",
        metadata = mapOf(),
        callState = CallState.Connected,
        callStateMessage = "call end",
        fatalError = "",
        timeCall = "12:12"
      ),
      onMuteClick = {},
      onSpeakerOutputSelected = {},
      onNumpadClick = {},
      onEndCallClick = {},
      onError = {}
    )
  }
}
