package com.example.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.crypto.ProjectCryptoManager
import com.example.core.i18n.LocalAppStrings

@Composable
fun AppLockGate(
    pinHash: String,
    onUnlocked: () -> Unit
) {
    val strings = LocalAppStrings.current
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Card(
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.widthIn(max = 380.dp).padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(strings.appName, style = MaterialTheme.typography.titleLarge)
                    Text(strings.appLock, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it; wrong = false },
                        label = { Text("PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        isError = wrong,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (wrong) {
                        Text(strings.wrongPassword, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = {
                            if (ProjectCryptoManager.verifyPin(pin, pinHash)) {
                                onUnlocked()
                            } else {
                                wrong = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(strings.confirm)
                    }
                }
            }
        }
    }
}
