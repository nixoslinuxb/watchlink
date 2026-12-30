package com.yhcramo.watchlink.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val DialInk = Color(0xFF0A0E14)
private val DialInkElevated = Color(0xFF121821)
private val DialAccent = Color(0xFF7BF1D0)
private val DialMuted = Color(0xFF8A93A3)
private val DialCall = Color(0xFF2FBF71)
private val DialHangup = Color(0xFFE5484D)

private val KeyLabel = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium)
private val DialNumberStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
private val DialLabelStyle = TextStyle(fontSize = 8.sp, fontWeight = FontWeight.Medium)

@Composable
fun DialerScreen(
    call: CallUi,
    hfpReady: Boolean,
    notice: String?,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangUp: () -> Unit,
    onDial: (String) -> Unit,
    onBack: () -> Unit,
    onDismissNotice: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(DialInkElevated, DialInk),
                    center = Offset.Unspecified,
                ),
            ),
    ) {
        when (call) {
            is CallUi.Incoming -> CallScreen(
                label = "INCOMING CALL",
                number = call.number,
                primaryText = "Answer",
                primaryColor = DialCall,
                secondaryText = "Decline",
                secondaryColor = DialHangup,
                onPrimary = onAnswer,
                onSecondary = onDecline,
            )

            is CallUi.Outgoing -> CallScreen(
                label = "CALLING",
                number = call.number,
                primaryText = "Hang up",
                primaryColor = DialHangup,
                secondaryText = null,
                secondaryColor = DialHangup,
                onPrimary = onHangUp,
                onSecondary = {},
            )

            is CallUi.Active -> CallScreen(
                label = "IN CALL",
                number = call.number,
                primaryText = "Hang up",
                primaryColor = DialHangup,
                secondaryText = null,
                secondaryColor = DialHangup,
                onPrimary = onHangUp,
                onSecondary = {},
            )

            CallUi.Idle -> KeypadScreen(
                hfpReady = hfpReady,
                notice = notice,
                onDial = onDial,
                onBack = onBack,
                onDismissNotice = onDismissNotice,
            )
        }
    }
}

/* ------------------------------------------------------------------ keypad */

@Composable
private fun KeypadScreen(
    hfpReady: Boolean,
    notice: String?,
    onDial: (String) -> Unit,
    onBack: () -> Unit,
    onDismissNotice: () -> Unit,
) {
    var number by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹",
                style = TextStyle(fontSize = 16.sp),
                color = DialAccent,
                modifier = Modifier
                    .clickable { onBack() }
                    .background(Color(0x1F7BF1D0), CircleShape)
                    .padding(horizontal = 7.dp, vertical = 0.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "DIALER",
                style = DialLabelStyle,
                color = DialMuted,
                letterSpacing = 2.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (hfpReady) "phone ready" else "no phone",
                style = DialLabelStyle,
                color = if (hfpReady) DialAccent else DialMuted,
            )
        }

        Text(
            text = number.ifEmpty { "Enter number" },
            style = DialNumberStyle,
            color = if (number.isEmpty()) DialMuted else Color(0xFFF6F9FC),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )

        if (notice != null) {
            Text(
                text = notice,
                style = DialLabelStyle,
                color = Color(0xFFFFC9C9),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("*", "0", "#"),
            ).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    row.forEach { key ->
                        KeyButton(key) {
                            if (notice != null) onDismissNotice()
                            if (number.length < 18) number += key
                        }
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Backspace / exit row
            CircleButton(
                text = if (number.isEmpty()) "✕" else "⌫",
                color = Color(0xFF1B2430),
                textColor = DialMuted,
                size = 38,
            ) {
                if (number.isEmpty()) onBack() else number = number.dropLast(1)
            }

            CircleButton(
                text = "Call",
                color = DialCall,
                textColor = Color(0xFF04140B),
                size = 44,
            ) {
                if (number.isNotBlank()) onDial(number)
            }
        }
    }
}

@Composable
private fun KeyButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(28.dp),
        shape = CircleShape,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0xFF1B2430),
            contentColor = Color(0xFFF6F9FC),
        ),
    ) {
        Text(label, style = KeyLabel)
    }
}

@Composable
private fun CircleButton(
    text: String,
    color: Color,
    textColor: Color,
    size: Int,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(size.dp),
        shape = CircleShape,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = textColor),
    ) {
        Text(text, style = if (text.length > 2) DialLabelStyle else KeyLabel)
    }
}

/* --------------------------------------------------------------- call view */

@Composable
private fun CallScreen(
    label: String,
    number: String,
    primaryText: String,
    primaryColor: Color,
    secondaryText: String?,
    secondaryColor: Color,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = DialLabelStyle,
            color = DialMuted,
            letterSpacing = 2.sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = number,
            style = DialNumberStyle,
            color = Color(0xFFF6F9FC),
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (secondaryText != null) {
                CircleButton(
                    text = secondaryText,
                    color = secondaryColor,
                    textColor = Color.White,
                    size = 52,
                ) { onSecondary() }
            }
            CircleButton(
                text = primaryText,
                color = primaryColor,
                textColor = if (primaryColor == DialCall) Color(0xFF04140B) else Color.White,
                size = 52,
            ) { onPrimary() }
        }
    }
}
