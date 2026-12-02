package com.example.myapplication

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * Created by Kharozim
 * 23/10/26 - kharozim.wrk@gmail.com
 * Copyright (c) 2026. Neo Call Sdk
 * All Rights Reserved
 */
enum class SCREEN {
  HOME, NEW
}

@Composable
fun Nav(onClose: () -> Unit) {
  var currentPage: SCREEN by remember { mutableStateOf(SCREEN.HOME) }

  AnimatedContent(
    targetState = currentPage,
    transitionSpec = {
      fadeIn() togetherWith fadeOut()
    },
    label = "AnimatedScreen"
  ) { screen ->
    when (screen) {
      SCREEN.HOME -> CallScreen(
        navBack = onClose,
        openNewPage = {
          currentPage = SCREEN.NEW
        })

      SCREEN.NEW -> {
        Scaffold() {
          Column(Modifier.padding(it)) {
            Text("New Page")
          }
        }
      }
    }
  }
}