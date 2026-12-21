package com.example.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.example.data.local.DawamDao
import com.example.data.local.DawamDatabase
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.firestore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

data class FirebaseClients(
    val auth: FirebaseAuth?,
    val firestore: FirebaseFirestore?
) {
    val isConfigured: Boolean get() = auth != null && firestore != null
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideFirebaseClients(@ApplicationContext context: Context): FirebaseClients {
        val app = try {
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                FirebaseApp.getInstance()
            } else {
                FirebaseApp.initializeApp(context)
            }
        } catch (_: Exception) {
            null
        }
        if (app == null) {
            return FirebaseClients(auth = null, firestore = null)
        }
        val auth = Firebase.auth
        val db = Firebase.firestore
        val settings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(
                PersistentCacheSettings.newBuilder()
                    .setSizeBytes(FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED)
                    .build()
            )
            .build()
        try {
            db.firestoreSettings = settings
        } catch (_: IllegalStateException) {
            // Firestore already initialized
        }
        return FirebaseClients(auth = auth, firestore = db)
    }

    @Provides
    @Singleton
    fun provideDawamDatabase(@ApplicationContext context: Context): DawamDatabase {
        return Room.databaseBuilder(
            context,
            DawamDatabase::class.java,
            "dawam_offline.db"
        ).fallbackToDestructiveMigration(true).build()
    }

    @Provides
    fun provideDawamDao(db: DawamDatabase): DawamDao = db.dawamDao()

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager {
        return WorkManager.getInstance(context)
    }
}
