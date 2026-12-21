package com.example.ui.employee

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.signals.PermissionHelper
import com.example.ui.theme.TrustGreen
import com.example.ui.theme.TrustRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsWizardScreen(
    viewModel: EmployeeViewModel,
    isFirstSetup: Boolean,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val snapshot by viewModel.permissionSnapshot.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val singlePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissions() }

    val multiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshPermissions() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("معالج صلاحيات الجوال") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "لتسجيل دوامك تلقائياً واستلام رسائل الإدارة دون توقف، يجب تفعيل كل البنود التالية:",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                WizardStepCard(
                    icon = Icons.Default.LocationOn,
                    title = "1. الموقع أثناء الاستخدام",
                    description = "يُستخدم فقط للتعرّف على دخولك أو خروجك من نطاق المحل وبصمة الواي فاي.",
                    granted = snapshot.fineLocation,
                    buttonLabel = "منح صلاحية الموقع",
                    testTag = "wizard_fine_location",
                    onAction = {
                        multiPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                )

                WizardStepCard(
                    icon = Icons.Default.LocationOn,
                    title = "2. الموقع \"طوال الوقت\"",
                    description = "يسمح للنظام بإيقاظ التطبيق عند دخول المحل حتى لو كان مغلقاً.",
                    granted = snapshot.backgroundLocation,
                    buttonLabel = "اختيار السماح طوال الوقت",
                    testTag = "wizard_bg_location",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            singlePermLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    }
                )

                WizardStepCard(
                    icon = Icons.Default.BluetoothConnected,
                    title = "3. الأجهزة القريبة (Nearby)",
                    description = "للتوثيق المتبادل بين جوالات الزملاء داخل المحل لرفع درجة الثقة.",
                    granted = snapshot.nearbyDevices,
                    buttonLabel = "تفعيل الأجهزة القريبة",
                    testTag = "wizard_nearby",
                    onAction = {
                        val perms = buildList {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                add(Manifest.permission.BLUETOOTH_SCAN)
                                add(Manifest.permission.BLUETOOTH_ADVERTISE)
                                add(Manifest.permission.BLUETOOTH_CONNECT)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                            }
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                                add(Manifest.permission.ACCESS_FINE_LOCATION)
                            }
                        }.toTypedArray()
                        multiPermLauncher.launch(perms)
                    }
                )

                WizardStepCard(
                    icon = Icons.Default.DirectionsWalk,
                    title = "4. النشاط البدني",
                    description = "يميز بين بقاء الجوال ثابتاً على الشاحن وبين حملك له أثناء العمل.",
                    granted = snapshot.activityRecognition,
                    buttonLabel = "منح صلاحية النشاط",
                    testTag = "wizard_activity",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            singlePermLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                        }
                    }
                )

                WizardStepCard(
                    icon = Icons.Default.NotificationsActive,
                    title = "5. الإشعارات",
                    description = "تُبقي خدمة المراقبة نشطة وتُظهر تنبيهات رسائل الإدارة الفورية.",
                    granted = snapshot.notifications,
                    buttonLabel = "تفعيل الإشعارات",
                    testTag = "wizard_notifications",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            singlePermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )

                WizardStepCard(
                    icon = Icons.Default.Layers,
                    title = "6. العرض فوق التطبيقات الأخرى",
                    description = "لإظهار رسائل الإدارة الإلزامية فوراً فوق أي تطبيق مفتوح.",
                    granted = snapshot.overlay,
                    buttonLabel = "فتح إعدادات الظهور",
                    testTag = "wizard_overlay",
                    onAction = { PermissionHelper.openOverlaySettings(context) }
                )

                WizardStepCard(
                    icon = Icons.Default.Fullscreen,
                    title = "7. الإشعارات بملء الشاشة",
                    description = "تتيح عرض الرسائل العاجلة حتى عندما تكون شاشة الجوال مقفلة.",
                    granted = snapshot.fullScreenIntent,
                    buttonLabel = "تفعيل ملء الشاشة",
                    testTag = "wizard_fullscreen",
                    onAction = { PermissionHelper.openFullScreenIntentSettings(context) }
                )

                WizardStepCard(
                    icon = Icons.Default.BatteryChargingFull,
                    title = "8. استثناء توفير البطارية",
                    description = "يمنع النظام من إغلاق التطبيق في الخلفية ويوفر بطارية مستقرة.",
                    granted = snapshot.batteryOptimizationIgnored,
                    buttonLabel = "استثناء من توفير البطارية",
                    testTag = "wizard_battery",
                    onAction = { PermissionHelper.openBatteryOptimizationSettings(context) }
                )

                WizardStepCard(
                    icon = Icons.Default.RocketLaunch,
                    title = "9. التشغيل التلقائي للشركة المصنّعة",
                    description = "افتح صفحة التشغيل التلقائي (Xiaomi / Oppo / Vivo / Huawei / Samsung) وفعّل التطبيق.",
                    granted = snapshot.autostartConfirmed,
                    buttonLabel = "فتح إعدادات التشغيل التلقائي",
                    testTag = "wizard_autostart",
                    onAction = {
                        PermissionHelper.openManufacturerAutostart(context)
                        viewModel.markAutostartVisited()
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        viewModel.completeWizardAndStartServices()
                        onDone()
                    },
                    enabled = snapshot.allMandatoryGranted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("wizard_finish_button")
                ) {
                    Text(
                        text = if (snapshot.allMandatoryGranted) {
                            "تم اكتمال كل الصلاحيات — متابعة"
                        } else {
                            "أكمل جميع البنود أعلاه للمتابعة"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!isFirstSetup && !snapshot.allMandatoryGranted) {
                    Text(
                        text = "لا يمكن إغلاق المعالج حتى تكتمل كل الصلاحيات الإلزامية.",
                        color = TrustRed,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun WizardStepCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    buttonLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (granted) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (granted) TrustGreen else MaterialTheme.colorScheme.primary
                    )
                    Text(title, style = MaterialTheme.typography.titleMedium)
                }
                Icon(
                    imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = if (granted) "مفعّل" else "غير مفعّل",
                    tint = if (granted) TrustGreen else TrustRed,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!granted) {
                OutlinedButton(
                    onClick = onAction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(testTag)
                ) {
                    Text(buttonLabel)
                }
            }
        }
    }
}
