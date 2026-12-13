package com.zero.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DismissTargetOverlay(visible: Boolean, magnetized: Boolean) {
    if (!visible) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .padding(bottom = 28.dp)
                .size(52.dp)
                .background(
                    if (magnetized) Color(0xDDF43F5E) else Color(0xA60D0F14),
                    CircleShape,
                )
                .border(
                    BorderStroke(1.5.dp, if (magnetized) Color(0xFFF43F5E) else Color(0xFF8EA7B3)),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text("×", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}
