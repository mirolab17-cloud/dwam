package com.example.engine.nearby

import android.content.Context
import android.util.Log
import com.example.domain.crypto.HmacSigner
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class VerifiedPeerWitness(
    val personId: String,
    val deviceId: String,
    val atMillis: Long
)

@Singleton
class NearbyWitnessManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val client by lazy { Nearby.getConnectionsClient(context) }

    /**
     * Runs a 10-second Nearby P2P_CLUSTER advertise+discover pulse, exchanges HMAC-signed
     * 2-minute window tokens, rejects invalid tokens, and returns verified peer witnesses.
     */
    suspend fun runWitnessPulse(
        serviceId: String,
        nearbySecret: String,
        myPersonId: String,
        myDeviceId: String,
        pulseDurationMs: Long = 10_000L
    ): List<VerifiedPeerWitness> {
        if (serviceId.isBlank() || nearbySecret.isBlank() || myPersonId.isBlank()) {
            return emptyList()
        }

        val verified = mutableMapOf<String, VerifiedPeerWitness>()

        val payloadCallback = object : PayloadCallback() {
            override fun onPayloadReceived(endpointId: String, payload: Payload) {
                val bytes = payload.asBytes() ?: return
                try {
                    val json = JSONObject(String(bytes, Charsets.UTF_8))
                    val pid = json.getString("pid")
                    val did = json.getString("did")
                    val token = json.getString("token")
                    if (pid == myPersonId) return

                    if (HmacSigner.verifyNearbyToken(nearbySecret, token)) {
                        synchronized(verified) {
                            verified[pid] = VerifiedPeerWitness(
                                personId = pid,
                                deviceId = did,
                                atMillis = System.currentTimeMillis()
                            )
                        }
                    } else {
                        Log.w("DawamNearby", "Rejected invalid Nearby token from $endpointId")
                        client.disconnectFromEndpoint(endpointId)
                    }
                } catch (_: Exception) {
                    client.disconnectFromEndpoint(endpointId)
                }
            }

            override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
        }

        val connectionCallback = object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
                client.acceptConnection(endpointId, payloadCallback)
            }

            override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
                if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                    val window = HmacSigner.computeNearbyWindow(System.currentTimeMillis())
                    val token = HmacSigner.signNearbyToken(nearbySecret, window)
                    val msg = JSONObject().apply {
                        put("pid", myPersonId)
                        put("did", myDeviceId)
                        put("token", token)
                    }.toString().toByteArray(Charsets.UTF_8)
                    client.sendPayload(endpointId, Payload.fromBytes(msg))
                }
            }

            override fun onDisconnected(endpointId: String) {}
        }

        val discoveryCallback = object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
                if (info.endpointName != myPersonId) {
                    client.requestConnection(myPersonId, endpointId, connectionCallback)
                }
            }

            override fun onEndpointLost(endpointId: String) {}
        }

        try {
            client.startAdvertising(
                myPersonId,
                serviceId,
                connectionCallback,
                AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
            )
            client.startDiscovery(
                serviceId,
                discoveryCallback,
                DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
            )
            delay(pulseDurationMs)
        } catch (e: Exception) {
            Log.w("DawamNearby", "Nearby pulse error", e)
        } finally {
            try {
                client.stopAdvertising()
                client.stopDiscovery()
                client.stopAllEndpoints()
            } catch (_: Exception) {
            }
        }

        return synchronized(verified) { verified.values.toList() }
    }
}
