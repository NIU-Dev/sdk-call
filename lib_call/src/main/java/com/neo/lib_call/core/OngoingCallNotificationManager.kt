package com.neo.lib_call.core

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.neo.lib_call.R
import com.neo.lib_call.model.CallRequest
import com.neo.lib_call.model.CallState
import com.neo.lib_call.ui.CallActivity
import com.neo.lib_call.util.Logger
import com.neo.lib_call.util.toRedacted

/**
 * Builds, updates, and cancels the non-dismissible ongoing call notification shown while a call
 * session is active in [NeoCallService].
 */
internal object OngoingCallNotificationManager {
  internal const val NOTIFICATION_ID = 1002
  private const val CHANNEL_ID = "ongoing_calls"
  private const val REQUEST_CODE_OPEN_CALL = 2001
  private const val REQUEST_CODE_END_CALL = 2002

  fun build(
    context: Context,
    request: CallRequest?,
    callState: CallState,
    connectedAtMillis: Long,
  ): Notification {
    createChannel(context)

    val callerLabel = resolveCallerLabel(request)
    val contentText = resolveContentText(request, callState)
    val callerPerson = Person.Builder()
      .setName(callerLabel)
      .setImportant(true)
      .build()

    val openCallPendingIntent = createOpenCallPendingIntent(context, request)
    val endCallPendingIntent = createEndCallPendingIntent(context)

    val builder = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_lib_call_ongoing)
      .setContentTitle(callerLabel)
      .setContentText(contentText)
      .setCategory(NotificationCompat.CATEGORY_CALL)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setOngoing(true)
      .setAutoCancel(false)
      .setOnlyAlertOnce(true)
      .setSilent(true)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(openCallPendingIntent)
      .setStyle(
        NotificationCompat.CallStyle.forOngoingCall(callerPerson, endCallPendingIntent)
          .setIsVideo(false)
      )

    if (callState == CallState.Connected && connectedAtMillis > 0L) {
      builder
        .setWhen(connectedAtMillis)
        .setShowWhen(true)
        .setUsesChronometer(true)
    } else {
      builder
        .setShowWhen(false)
        .setUsesChronometer(false)
    }

    return builder.build().apply {
      flags = flags or Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR
    }
  }

  fun update(
    context: Context,
    request: CallRequest?,
    callState: CallState,
    connectedAtMillis: Long,
  ) {
    if (!canPostNotifications(context)) return

    val notification = build(
      context = context,
      request = request,
      callState = callState,
      connectedAtMillis = connectedAtMillis,
    )
    try {
      NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    } catch (securityException: SecurityException) {
      Logger.e("Unable to update ongoing call notification", securityException)
    }
  }

  fun dismiss(context: Context) {
    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
  }

  private fun createOpenCallPendingIntent(
    context: Context,
    request: CallRequest?,
  ): PendingIntent {
    val intent = CallActivity.createResumeIntent(context, request)
    return PendingIntent.getActivity(
      context,
      REQUEST_CODE_OPEN_CALL,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  private fun createEndCallPendingIntent(context: Context): PendingIntent {
    val intent = NeoCallService.createEndCallIntent(context)
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      PendingIntent.getForegroundService(context, REQUEST_CODE_END_CALL, intent, flags)
    } else {
      PendingIntent.getService(context, REQUEST_CODE_END_CALL, intent, flags)
    }
  }

  private fun resolveCallerLabel(request: CallRequest?): String {
    if (request == null) return "Ongoing Call"
    val name = request.destinationName?.trim().orEmpty()
    if (name.isNotEmpty()) return name

    val number = request.destinationNumber.trim()
    if (number.isEmpty()) return "Ongoing Call"
    return if (request.redactedPhone) number.toRedacted() else number
  }

  private fun resolveContentText(request: CallRequest?, callState: CallState): String {
    val statusLabel = when (callState) {
      CallState.Initializing -> "Connecting..."
      CallState.Dialing -> "Dialing..."
      CallState.Ringing -> "Ringing..."
      CallState.Connected -> "Ongoing call"
      CallState.Ended -> "Call ended"
      CallState.Failed -> "Call failed"
      CallState.Idle -> "Ongoing call"
    }

    val hasName = !request?.destinationName.isNullOrBlank()
    val rawNumber = request?.destinationNumber?.trim().orEmpty()
    if (!hasName || rawNumber.isEmpty()) return statusLabel

    val displayNumber = if (request?.redactedPhone == true) rawNumber.toRedacted() else rawNumber
    return "$displayNumber • $statusLabel"
  }

  private fun canPostNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
  }

  private fun createChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val channel = NotificationChannel(
      CHANNEL_ID,
      "Ongoing calls",
      NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
      description = "Notifications for active SIP calls"
      setSound(null, null)
      enableVibration(false)
      setShowBadge(false)
    }
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
  }
}
