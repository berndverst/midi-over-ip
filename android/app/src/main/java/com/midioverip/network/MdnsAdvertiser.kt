package com.midioverip.network

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.*
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo

class MdnsAdvertiser(private val context: Context) {
    private val TAG = "MdnsAdvertiser"
    private var jmdns: JmDNS? = null
    private var serviceInfo: ServiceInfo? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var job: Job? = null
    
    fun startAdvertising(serviceName: String, port: Int) {
        job = CoroutineScope(Dispatchers.IO).launch {
            try {
                // Acquire multicast lock
                val wifiManager = context.getSystemService(Context.WIFI_SERVICE) as WifiManager
                multicastLock = wifiManager.createMulticastLock("MidiOverIP")
                multicastLock?.acquire()
                
                // Get local IP address
                val wifiInfo = wifiManager.connectionInfo
                val ipInt = wifiInfo.ipAddress
                val ipBytes = ByteArray(4)
                ipBytes[0] = (ipInt and 0xff).toByte()
                ipBytes[1] = (ipInt shr 8 and 0xff).toByte()
                ipBytes[2] = (ipInt shr 16 and 0xff).toByte()
                ipBytes[3] = (ipInt shr 24 and 0xff).toByte()
                val address = InetAddress.getByAddress(ipBytes)
                
                // Create JmDNS instance
                jmdns = JmDNS.create(address, "MidiOverIP")
                
                // Create service info for RTP-MIDI (Apple MIDI)
                // Service type: _apple-midi._udp.local.
                serviceInfo = ServiceInfo.create(
                    "_apple-midi._udp.local.",
                    serviceName,
                    port,
                    "RTP-MIDI Service"
                )
                
                // Register the service
                jmdns?.registerService(serviceInfo)
                
                Log.i(TAG, "mDNS service advertised: $serviceName on port $port at $address")
            } catch (e: Exception) {
                Log.e(TAG, "Error starting mDNS advertisement", e)
            }
        }
    }
    
    fun stopAdvertising() {
        job?.cancel()
        
        try {
            serviceInfo?.let {
                jmdns?.unregisterService(it)
            }
            
            jmdns?.close()
            jmdns = null
            serviceInfo = null
            
            multicastLock?.release()
            multicastLock = null
            
            Log.i(TAG, "mDNS service stopped")
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping mDNS advertisement", e)
        }
    }
}
