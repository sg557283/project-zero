package com.zero.assistant.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zero.assistant.core.PasswordAssessment
import com.zero.assistant.core.PasswordStrength
import com.zero.assistant.core.VaultSecurity
import com.zero.assistant.data.VaultManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CardTop = Color(0xFF25252B)
private val CardBottom = Color(0xFF19191D)
private val FieldBackground = Color(0xFF141417)
private val FieldBorder = Color(0xFF34343B)
private val VaultAccent = Color(0xFF5B5CF0)
private val WeakColor = Color(0xFFF87171)
private val FairColor = Color(0xFFFBBF24)
private val StrongColor = Color(0xFF4ADE80)
private val SecuredColor = Color(0xFF22C55E)

@Composable
internal fun VaultPasswordSetupCard(
    manager: VaultManager,
    changeExisting: Boolean,
    modifier: Modifier = Modifier,
    onPasswordSet: () -> Unit,
    onCancel: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var currentPassword by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var showCurrent by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmation by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var secured by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorFlash by remember { mutableStateOf(false) }
    val assessment = remember(password) { VaultSecurity.assessPassword(password) }
    val animatedTint = animateColorAsState(
        targetValue = if (secured) SecuredColor else strengthColor(assessment.strength),
        animationSpec = tween(350),
        label = "vault password strength color",
    )
    val surfaceShape = RoundedCornerShape(30.dp)

    LaunchedEffect(errorFlash) {
        if (errorFlash) {
            delay(550)
            errorFlash = false
        }
    }

    fun submitPassword() {
        val passwordValidation = VaultSecurity.validateNewPassword(password)
        val validation = when {
            changeExisting && currentPassword.isBlank() -> "Enter your current Vault password."
            passwordValidation != null -> passwordValidation
            password != confirmation -> "The passwords do not match."
            else -> null
        }
        if (validation != null) {
            error = validation
            errorFlash = true
            return
        }
        scope.launch {
            saving = true
            error = null
            try {
                val result = withContext(Dispatchers.IO) {
                    if (changeExisting) {
                        manager.changePassword(currentPassword, password, System.currentTimeMillis())
                    } else {
                        manager.initialize(password)
                    }
                }
                result.getOrThrow()
                secured = true
                currentPassword = ""
                password = ""
                confirmation = ""
                delay(700)
                onPasswordSet()
            } catch (failure: Exception) {
                error = failure.message ?: "The Vault password could not be saved."
                errorFlash = true
            } finally {
                saving = false
            }
        }
    }

    Column(
        modifier
            .fillMaxWidth()
            .shadow(18.dp, surfaceShape, ambientColor = animatedTint.value.copy(alpha = 0.18f), spotColor = animatedTint.value.copy(alpha = 0.2f))
            .clip(surfaceShape)
            .background(Brush.verticalGradient(listOf(CardTop, CardBottom)))
            .border(1.dp, Color.White.copy(alpha = 0.07f), surfaceShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        VaultEmblem(tint = animatedTint.value, modifier = Modifier.align(Alignment.CenterHorizontally))
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            AnimatedContent(
                targetState = if (secured) "Vault secured" else strengthTitle(assessment.strength),
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()).togetherWith(
                        slideOutVertically { -it / 2 } + fadeOut(),
                    )
                },
                label = "vault strength title",
            ) { title ->
                Text(title, color = animatedTint.value, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            }
            AnimatedContent(
                targetState = if (secured) "Your Vault password is saved securely." else "Estimated offline crack time: ${assessment.estimatedCrackTime}",
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()).togetherWith(
                        slideOutVertically { -it / 2 } + fadeOut(),
                    )
                },
                label = "vault crack time",
            ) { text ->
                Text(text, color = Color(0xFFB7B7C2), style = MaterialTheme.typography.bodySmall)
            }
        }

        if (changeExisting) {
            PasswordEntryField(
                value = currentPassword,
                onValueChange = { currentPassword = it; error = null },
                label = "Current Vault password",
                visible = showCurrent,
                onToggleVisibility = { showCurrent = !showCurrent },
                accent = animatedTint.value,
                errorFlash = errorFlash,
            )
        }
        PasswordEntryField(
            value = password,
            onValueChange = { password = it; error = null },
            label = "New Vault password",
            visible = showPassword,
            onToggleVisibility = { showPassword = !showPassword },
            accent = animatedTint.value,
            errorFlash = errorFlash,
        )
        PasswordEntryField(
            value = confirmation,
            onValueChange = { confirmation = it; error = null },
            label = "Confirm password",
            visible = showConfirmation,
            onToggleVisibility = { showConfirmation = !showConfirmation },
            accent = animatedTint.value,
            errorFlash = errorFlash,
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StrengthTube(progress = (assessmentScore(assessment) / 5f), color = animatedTint.value)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("0", color = Color(0xFF777780), fontSize = 10.sp)
                Text("Length", color = Color(0xFF777780), fontSize = 10.sp)
                Text("Upper", color = Color(0xFF777780), fontSize = 10.sp)
                Text("Lower", color = Color(0xFF777780), fontSize = 10.sp)
                Text("Number", color = Color(0xFF777780), fontSize = 10.sp)
                Text("Symbol", color = Color(0xFF777780), fontSize = 10.sp)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            RuleRow("At least ${VaultSecurity.MIN_NEW_PASSWORD_LENGTH} characters", assessment.hasLength, animatedTint.value)
            RuleRow("One uppercase letter", assessment.hasUppercase, animatedTint.value)
            RuleRow("One lowercase letter", assessment.hasLowercase, animatedTint.value)
            RuleRow("One number", assessment.hasNumber, animatedTint.value)
            RuleRow("One symbol", assessment.hasSymbol, animatedTint.value)
        }

        TextButton(
            onClick = {
                password = VaultSecurity.suggestStrongPassword()
                confirmation = password
                showPassword = true
                showConfirmation = true
                error = null
            },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text("Suggest strong password", color = Color(0xFF9B9CFF))
        }

        error?.let { Text(it, color = WeakColor, style = MaterialTheme.typography.bodySmall) }

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = saving,
                transitionSpec = { fadeIn(tween(140)).togetherWith(fadeOut(tween(140))) },
                label = "vault password button morph",
            ) { loading ->
                Button(
                    onClick = ::submitPassword,
                    enabled = !saving && !secured,
                    modifier = if (loading) Modifier.size(54.dp) else Modifier.fillMaxWidth().height(54.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (secured) SecuredColor else VaultAccent,
                        contentColor = Color.White,
                        disabledContainerColor = if (secured) SecuredColor else VaultAccent.copy(alpha = 0.72f),
                    ),
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text(
                            if (secured) "Vault secured" else if (changeExisting) "Change Vault Password" else "Set Vault Password",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        if (onCancel != null) {
            TextButton(
                onClick = onCancel,
                enabled = !saving && !secured,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Cancel", color = Color(0xFFB7B7C2))
            }
        }
    }
}

@Composable
private fun PasswordEntryField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    accent: Color,
    errorFlash: Boolean,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = when {
            errorFlash -> WeakColor
            focused -> accent
            else -> FieldBorder
        },
        animationSpec = tween(160),
        label = "vault input border",
    )
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        label = { Text(label) },
        leadingIcon = {
            Box(
                Modifier.size(30.dp)
                    .background(Brush.linearGradient(listOf(VaultAccent, Color(0xFF8A5CF6))), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text("KEY", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
        },
        trailingIcon = {
            TextButton(onClick = onToggleVisibility) {
                Text(if (visible) "◉" else "◎", color = Color(0xFFB7B7C2), fontSize = 18.sp)
            }
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions.Default.copy(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedContainerColor = FieldBackground,
            unfocusedContainerColor = FieldBackground,
            focusedBorderColor = borderColor,
            unfocusedBorderColor = borderColor,
            focusedLabelColor = accent,
            unfocusedLabelColor = Color(0xFF92929D),
            cursorColor = accent,
        ),
    )
}

@Composable
private fun VaultEmblem(tint: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "vault emblem pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1_800), RepeatMode.Reverse),
        label = "vault emblem scale",
    )
    Canvas(modifier.size(88.dp)) {
        val center = this.center
        val baseRadius = size.minDimension * 0.44f
        drawCircle(tint.copy(alpha = 0.10f), radius = baseRadius * pulse, center = center)
        drawCircle(tint.copy(alpha = 0.18f), radius = baseRadius * 0.78f, center = center, style = Stroke(width = 1.5.dp.toPx()))
        drawCircle(tint.copy(alpha = 0.34f), radius = baseRadius * 0.60f, center = center, style = Stroke(width = 1.dp.toPx()))
        val lockWidth = baseRadius * 0.65f
        val lockHeight = baseRadius * 0.48f
        drawRoundRect(
            color = tint,
            topLeft = androidx.compose.ui.geometry.Offset(center.x - lockWidth / 2f, center.y - lockHeight / 3f),
            size = androidx.compose.ui.geometry.Size(lockWidth, lockHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()),
        )
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(center.x - lockWidth * 0.29f, center.y - lockHeight * 0.94f),
            size = androidx.compose.ui.geometry.Size(lockWidth * 0.58f, lockHeight * 0.9f),
            style = Stroke(width = 3.dp.toPx()),
        )
        drawCircle(Color(0xFF19191D), radius = 2.dp.toPx(), center = androidx.compose.ui.geometry.Offset(center.x, center.y + 2.dp.toPx()))
    }
}

@Composable
private fun StrengthTube(progress: Float, color: Color) {
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val radius = size.height / 2f
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(Color(0xFF0F0F12), Color(0xFF1F1F26))),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
        )
        val fillWidth = size.width * progress.coerceIn(0f, 1f)
        if (fillWidth > 0f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(color.copy(alpha = 0.72f), color)),
                size = androidx.compose.ui.geometry.Size(fillWidth, size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
            )
        }
        for (marker in 1..5) {
            val x = size.width * marker / 6f
            drawLine(
                color = Color.White.copy(alpha = 0.26f),
                start = androidx.compose.ui.geometry.Offset(x, size.height * 0.24f),
                end = androidx.compose.ui.geometry.Offset(x, size.height * 0.76f),
                strokeWidth = 1.dp.toPx(),
            )
        }
    }
}

@Composable
private fun RuleRow(label: String, passed: Boolean, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (passed) "✓" else "○", color = if (passed) accent else Color(0xFF73737D), fontSize = 13.sp)
        Text(label, color = if (passed) Color(0xFFE7E7EF) else Color(0xFF92929D), style = MaterialTheme.typography.bodySmall)
    }
}

private fun strengthColor(strength: PasswordStrength): Color = when (strength) {
    PasswordStrength.WAITING -> Color(0xFF8A8A96)
    PasswordStrength.WEAK -> WeakColor
    PasswordStrength.FAIR -> FairColor
    PasswordStrength.STRONG -> StrongColor
}

private fun strengthTitle(strength: PasswordStrength): String = when (strength) {
    PasswordStrength.WAITING -> "Waiting for a password"
    PasswordStrength.WEAK -> "Weak"
    PasswordStrength.FAIR -> "Fair"
    PasswordStrength.STRONG -> "Strong"
}

private fun assessmentScore(assessment: PasswordAssessment): Int = listOf(
    assessment.hasLength,
    assessment.hasUppercase,
    assessment.hasLowercase,
    assessment.hasNumber,
    assessment.hasSymbol,
).count { it }
