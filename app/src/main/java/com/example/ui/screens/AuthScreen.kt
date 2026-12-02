package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.core.security.BiometricHelper
import kotlinx.coroutines.delay

@Composable
fun FirstTimeSetupScreen(
    onCompleteSetup: (
        shopName: String,
        ownerName: String,
        shopPhone: String,
        pin: String,
        recoveryQuestion: String,
        recoveryAnswer: String,
        backupPassphrase: String
    ) -> Unit
) {
    var shopName by remember { mutableStateOf("") }
    var ownerName by remember { mutableStateOf("") }
    var shopPhone by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var recoveryQuestion by remember { mutableStateOf("What is your birth city?") }
    var recoveryAnswer by remember { mutableStateOf("") }
    var backupPassphrase by remember { mutableStateOf("") }
    var showPin by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column {
                    Image(
                        painter = painterResource(id = R.drawable.img_shop_welcome),
                        contentDescription = "Shop Manager retail illustration",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp),
                        contentScale = ContentScale.Crop
                    )
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Welcome to Shop Manager",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "100% offline-first retail ledger, inventory & billing protected by AES-256 SQLCipher encryption.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            Text("1. Shop & Owner Details", style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(
                value = shopName,
                onValueChange = { shopName = it },
                label = { Text("Shop Name *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("setup_shop_name")
            )
            OutlinedTextField(
                value = ownerName,
                onValueChange = { ownerName = it },
                label = { Text("Owner Name *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("setup_owner_name")
            )
            OutlinedTextField(
                value = shopPhone,
                onValueChange = { shopPhone = it },
                label = { Text("Shop Mobile Number") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("setup_shop_phone")
            )

            Text("2. Security PIN & Recovery", style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(
                value = pin,
                onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pin = it },
                label = { Text("Create Owner PIN (4–8 digits) *") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPin = !showPin }) {
                        Icon(if (showPin) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = "Toggle PIN visibility")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("setup_pin")
            )
            OutlinedTextField(
                value = confirmPin,
                onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) confirmPin = it },
                label = { Text("Confirm Owner PIN *") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("setup_confirm_pin")
            )
            OutlinedTextField(
                value = recoveryQuestion,
                onValueChange = { recoveryQuestion = it },
                label = { Text("PIN Recovery Question *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("setup_recovery_question")
            )
            OutlinedTextField(
                value = recoveryAnswer,
                onValueChange = { recoveryAnswer = it },
                label = { Text("Recovery Answer *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("setup_recovery_answer")
            )
            OutlinedTextField(
                value = backupPassphrase,
                onValueChange = { backupPassphrase = it },
                label = { Text("Encrypted Backup Secret (min 6 chars) *") },
                supportingText = { Text("Keep this secret safe. Losing it makes encrypted backups unrecoverable.") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("setup_backup_secret")
            )

            if (errorMsg != null) {
                Text(
                    text = errorMsg!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Button(
                onClick = {
                    when {
                        shopName.isBlank() || ownerName.isBlank() ->
                            errorMsg = "Shop name and owner name are required"
                        pin.length !in 4..8 ->
                            errorMsg = "Owner PIN must be 4 to 8 digits"
                        pin != confirmPin ->
                            errorMsg = "PIN confirmation does not match"
                        recoveryAnswer.isBlank() ->
                            errorMsg = "Recovery answer is required"
                        backupPassphrase.length < 6 ->
                            errorMsg = "Backup passphrase must be at least 6 characters"
                        else -> {
                            errorMsg = null
                            onCompleteSetup(
                                shopName,
                                ownerName,
                                shopPhone,
                                pin,
                                recoveryQuestion,
                                recoveryAnswer,
                                backupPassphrase
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("complete_setup_button")
            ) {
                Icon(Icons.Filled.Shield, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Initialize Encrypted Shop")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun PinLoginScreen(
    shopName: String,
    biometricEnabled: Boolean,
    lockoutUntilUtc: Long,
    recoveryQuestion: String?,
    onSubmitPin: (String) -> Unit,
    onBiometricSuccess: () -> Unit,
    onRecoverPin: (answer: String, newPin: String) -> Unit
) {
    val context = LocalContext.current
    var enteredPin by remember { mutableStateOf("") }
    var showRecoveryDialog by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(lockoutUntilUtc) {
        while (lockoutUntilUtc > System.currentTimeMillis()) {
            nowMs = System.currentTimeMillis()
            delay(500)
        }
        nowMs = System.currentTimeMillis()
    }

    val remainingLockSeconds = ((lockoutUntilUtc - nowMs) / 1000L).coerceAtLeast(0L)
    val isLockedOut = remainingLockSeconds > 0L

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = "App locked",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(shopName.ifBlank { "Shop Manager" }, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (isLockedOut) "Locked for ${remainingLockSeconds}s due to failed attempts"
                    else "App Locked · Enter Owner PIN (Offline Ready)",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isLockedOut) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            // PIN dot display
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                val displaySlots = maxOf(4, enteredPin.length)
                repeat(displaySlots) { idx ->
                    val filled = idx < enteredPin.length
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(
                                if (filled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    )
                }
            }

            // Numeric Keypad
            val keys = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("CLR", "0", "DEL")
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                keys.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        row.forEach { key ->
                            Surface(
                                onClick = {
                                    if (!isLockedOut) {
                                        when (key) {
                                            "CLR" -> enteredPin = ""
                                            "DEL" -> if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                                            else -> if (enteredPin.length < 8) enteredPin += key
                                        }
                                    }
                                },
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .testTag("pin_key_$key")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (key == "DEL") {
                                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace")
                                    } else {
                                        Text(
                                            text = key,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val pinToTry = enteredPin
                    enteredPin = ""
                    onSubmitPin(pinToTry)
                },
                enabled = !isLockedOut && enteredPin.length >= 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("unlock_pin_button")
            ) {
                Text("Unlock")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { showRecoveryDialog = true },
                    modifier = Modifier.testTag("forgot_pin_button")
                ) {
                    Text("Forgot PIN?")
                }
                val activity = context as? FragmentActivity
                if (biometricEnabled && activity != null && BiometricHelper.isBiometricAvailable(context)) {
                    FilledTonalButton(
                        onClick = {
                            BiometricHelper.authenticate(
                                activity = activity,
                                onSuccess = onBiometricSuccess,
                                onError = {}
                            )
                        },
                        modifier = Modifier.testTag("biometric_unlock_button")
                    ) {
                        Icon(Icons.Filled.Fingerprint, contentDescription = "Biometric unlock")
                        Spacer(Modifier.width(6.dp))
                        Text("Biometric")
                    }
                }
            }
        }
    }

    if (showRecoveryDialog) {
        var answer by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRecoveryDialog = false },
            title = { Text("Recover Owner PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        recoveryQuestion ?: "Answer your configured security recovery question:",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { answer = it },
                        label = { Text("Recovery Answer") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) newPin = it },
                        label = { Text("New PIN (4–8 digits)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRecoverPin(answer, newPin)
                        showRecoveryDialog = false
                    },
                    enabled = answer.isNotBlank() && newPin.length in 4..8
                ) {
                    Text("Reset PIN")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showRecoveryDialog = false }) { Text("Cancel") }
            }
        )
    }
}
