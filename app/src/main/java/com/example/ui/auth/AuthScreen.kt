package com.example.ui.auth

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonPin
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.theme.TrustRed
import com.example.ui.theme.TrustRedBg
import com.example.ui.theme.TrustYellow
import com.example.ui.theme.TrustYellowBg
import com.example.util.CrashLogger

@Composable
fun AuthScreen(
    onAuthenticated: () -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = employee claim, 1 = manager login

    var claimCode by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var localBiometricError by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        CrashLogger.currentScreen = "auth"
    }

    if (!uiState.privacyAccepted) {
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(Icons.Default.PrivacyTip, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("خصوصيتك في دوام") },
            text = {
                Text(
                    "يسجّل التطبيق أحداث الدخول والخروج من المحل فقط ولا يتتبّع موقعك باستمرار ولا يسجّل مسار تحركك خارج العمل. " +
                        "كل البيانات تُستخدم لتوثيق ساعات العمل بدقة وبشكل تلقائي بالكامل.",
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.acceptPrivacy() },
                    modifier = Modifier.testTag("accept_privacy_button")
                ) {
                    Text("فهمت، متابعة")
                }
            }
        )
    }

    Scaffold { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Hero Banner
                Image(
                    painter = painterResource(id = R.drawable.img_dawam_hero),
                    contentDescription = "شعار دوام",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(MaterialTheme.shapes.large),
                    contentScale = ContentScale.Crop
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "مرحباً بك في دوام",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "نظام حضور تلقائي 100% بدون أزرار يومية",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = selectedTab == 0,
                        onClick = {
                            selectedTab = 0
                            viewModel.clearError()
                            localBiometricError = null
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        icon = { Icon(Icons.Default.Badge, contentDescription = null) },
                        modifier = Modifier.testTag("tab_employee_claim")
                    ) {
                        Text("ربط جوال موظف")
                    }
                    SegmentedButton(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            viewModel.clearError()
                            localBiometricError = null
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        icon = { Icon(Icons.Default.AdminPanelSettings, contentDescription = null) },
                        modifier = Modifier.testTag("tab_manager_login")
                    ) {
                        Text("دخول الإدارة")
                    }
                }

                if (!uiState.isFirebaseConfigured) {
                    Surface(
                        color = TrustYellowBg,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("firebase_missing_banner")
                    ) {
                        Text(
                            text = "ملف google-services.json غير مضاف في مجلد app/ بعد. أضفه من لوحة Firebase وأعد البناء لتفعيل تسجيل الدخول والمزامنة.",
                            color = TrustYellow,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                val err = localBiometricError ?: uiState.errorMessage
                if (!err.isNullOrBlank()) {
                    Surface(
                        color = TrustRedBg,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            color = TrustRed,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (selectedTab == 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("الربط لمرة واحدة فقط", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                "أدخل كود الربط المكوّن من 8 أحرف الذي أعطاك إياه المدير. سيُطلب تأكيد بصمة الجوال مرة واحدة الآن فقط.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = claimCode,
                                onValueChange = { claimCode = it.uppercase().take(8) },
                                label = { Text("كود الربط (8 أحرف)") },
                                singleLine = true,
                                leadingIcon = { Icon(Icons.Default.PersonPin, contentDescription = null) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("claim_code_input")
                            )
                            Button(
                                onClick = {
                                    localBiometricError = null
                                    val clean = claimCode.trim().uppercase()
                                    if (clean.length != 8) {
                                        localBiometricError = "أدخل كود ربط صحيح من 8 أحرف"
                                        return@Button
                                    }
                                    promptOneTimeBiometricOrProceed(
                                        activity = context as? FragmentActivity,
                                        onVerified = { viewModel.claimEmployeeDevice(clean, onAuthenticated) },
                                        onError = { msg -> localBiometricError = msg }
                                    )
                                },
                                enabled = !uiState.isLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("claim_device_button")
                            ) {
                                if (uiState.isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("تأكيد البصمة وربط الجوال", fontWeight = FontWeight.Bold)
                                }
                            }
                        } else {
                            Text("دخول لوحة الإدارة", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text("البريد الإلكتروني") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manager_email_input")
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("كلمة المرور") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manager_password_input")
                            )
                            Button(
                                onClick = { viewModel.signInManager(email, password, onAuthenticated) },
                                enabled = !uiState.isLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("manager_login_button")
                            ) {
                                if (uiState.isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("دخول الإدارة", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

private fun promptOneTimeBiometricOrProceed(
    activity: FragmentActivity?,
    onVerified: () -> Unit,
    onError: (String) -> Unit
) {
    if (activity == null) {
        onVerified()
        return
    }
    val bm = BiometricManager.from(activity)
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    val canAuth = bm.canAuthenticate(authenticators)
    if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
        // Device has no lock screen / biometric enrolled: proceed gracefully
        onVerified()
        return
    }
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onVerified()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError("لم يتم تأكيد البصمة: $errString")
            }

            override fun onAuthenticationFailed() {
                onError("فشل التحقق من البصمة، حاول مرة أخرى")
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("تأكيد ربط الجوال")
        .setSubtitle("تُطلب البصمة مرة واحدة فقط لربط جوالك بحساب دوام")
        .setAllowedAuthenticators(authenticators)
        .build()
    try {
        prompt.authenticate(info)
    } catch (_: Exception) {
        onError("تعذر تشغيل التحقق بالبصمة على هذا الجهاز")
    }
}
