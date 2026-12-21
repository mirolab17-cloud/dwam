package com.example

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.AppPreferences
import com.example.data.repository.AuthRepository
import com.example.service.AttendanceForegroundService
import com.example.ui.auth.AuthScreen
import com.example.ui.employee.EmployeeMainScreen
import com.example.ui.manager.ManagerShell
import com.example.ui.theme.DawamTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var authRepository: AuthRepository
    @Inject lateinit var prefs: AppPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            DawamTheme {
                val localState by prefs.stateFlow.collectAsStateWithLifecycle(initialValue = null)
                var verifying by remember { mutableStateOf(true) }

                LaunchedEffect(Unit) {
                    val session = authRepository.verifyActiveSession()
                    if (session != null && session.second.isNotBlank()) {
                        AttendanceForegroundService.start(this@MainActivity)
                    }
                    verifying = false
                }

                val currentUser by authRepository.observeCurrentUid()
                    .collectAsStateWithLifecycle(initialValue = authRepository.currentUid())
                val role = localState?.role.orEmpty()
                val personId = localState?.personId.orEmpty()

                when {
                    verifying || localState == null -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    currentUser == null || role.isBlank() -> {
                        AuthScreen(onAuthenticated = {})
                    }
                    role == "manager" -> {
                        LaunchedEffect(personId) {
                            if (personId.isNotBlank()) {
                                AttendanceForegroundService.start(this@MainActivity)
                            }
                        }
                        ManagerShell(onSignedOut = {})
                    }
                    else -> {
                        val uid = currentUser
                        LaunchedEffect(uid) {
                            if (!uid.isNullOrBlank()) {
                                authRepository.observeDeviceDocExists(uid).collect { exists ->
                                    if (!exists) {
                                        authRepository.signOut()
                                    }
                                }
                            }
                        }
                        LaunchedEffect(personId, localState?.wizardCompleted) {
                            if (personId.isNotBlank() && localState?.wizardCompleted == true) {
                                AttendanceForegroundService.start(this@MainActivity)
                            }
                        }
                        EmployeeMainScreen()
                    }
                }
            }
        }
    }
}
