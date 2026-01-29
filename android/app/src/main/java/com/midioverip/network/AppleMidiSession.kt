package com.midioverip.network

import android.util.Log
import kotlinx.coroutines.*
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AppleMidiSession(
    private val dataSocket: DatagramSocket,
    private val controlSocket: DatagramSocket,
    private val ssrc: Int,
    private val sessionName: String
) {
    private val TAG = "AppleMidiSession"
    private var isConnected = false
    private var clientAddress: InetAddress? = null
    private var clientDataPort: Int = 0
    private var clientControlPort: Int = 0
    private var job: Job? = null
    private var keepAliveJob: Job? = null
    
    companion object {
        const val APPLE_MIDI_SIGNATURE = 0xFFFF
        const val CMD_INVITATION = 0x494E // "IN"
        const val CMD_INVITATION_ACCEPTED = 0x4F4B // "OK"
        const val CMD_INVITATION_REJECTED = 0x4E4F // "NO"
        const val CMD_END_SESSION = 0x4259 // "BY"
        const val CMD_SYNCHRONIZATION = 0x434B // "CK"
        const val CMD_RECEIVER_FEEDBACK = 0x5253 // "RS"
    }
    
    fun start() {
        job = CoroutineScope(Dispatchers.IO).launch {
            receiveControlLoop()
        }
        
        keepAliveJob = CoroutineScope(Dispatchers.IO).launch {
            keepAliveLoop()
        }
        
        Log.i(TAG, "AppleMIDI session started")
    }
    
    fun stop() {
        if (isConnected) {
            sendEndSession()
        }
        
        isConnected = false
        job?.cancel()
        keepAliveJob?.cancel()
        
        Log.i(TAG, "AppleMIDI session stopped")
    }
    
    private suspend fun receiveControlLoop() {
        val buffer = ByteArray(1500)
        
        while (true) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                controlSocket.receive(packet)
                
                val data = packet.data.copyOfRange(0, packet.length)
                processControlPacket(data, packet.address, packet.port)
            } catch (e: Exception) {
                Log.e(TAG, "Error receiving control packet", e)
                break
            }
        }
    }
    
    private fun processControlPacket(data: ByteArray, address: InetAddress, port: Int) {
        if (data.size < 8) return
        
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        
        val signature = buffer.short.toInt() and 0xFFFF
        if (signature != APPLE_MIDI_SIGNATURE) return
        
        val command = buffer.short.toInt() and 0xFFFF
        
        when (command) {
            CMD_INVITATION -> {
                handleInvitation(buffer, address, port)
            }
            CMD_SYNCHRONIZATION -> {
                handleSynchronization(buffer, address, port)
            }
            CMD_END_SESSION -> {
                handleEndSession()
            }
        }
    }
    
    private fun handleInvitation(buffer: ByteBuffer, address: InetAddress, port: Int) {
        val protocolVersion = buffer.int
        val initiatorToken = buffer.int
        val initiatorSSRC = buffer.int
        
        // Read session name
        val nameBytes = mutableListOf<Byte>()
        while (buffer.hasRemaining()) {
            val byte = buffer.get()
            if (byte == 0.toByte()) break
            nameBytes.add(byte)
        }
        val clientName = String(nameBytes.toByteArray())
        
        Log.i(TAG, "Received invitation from $clientName at $address:$port")
        
        // Send invitation accepted
        clientAddress = address
        clientControlPort = port
        clientDataPort = port - 1 // Assumption: data port is control port - 1
        
        sendInvitationAccepted(initiatorToken, initiatorSSRC)
        
        isConnected = true
        Log.i(TAG, "Session established with $clientName")
    }
    
    private fun sendInvitationAccepted(initiatorToken: Int, initiatorSSRC: Int) {
        val nameBytes = sessionName.toByteArray()
        val buffer = ByteBuffer.allocate(16 + nameBytes.size + 1).order(ByteOrder.BIG_ENDIAN)
        
        buffer.putShort(APPLE_MIDI_SIGNATURE.toShort())
        buffer.putShort(CMD_INVITATION_ACCEPTED.toShort())
        buffer.putInt(2) // Protocol version
        buffer.putInt(initiatorToken)
        buffer.putInt(ssrc)
        buffer.put(nameBytes)
        buffer.put(0) // Null terminator
        
        val packet = DatagramPacket(
            buffer.array(),
            buffer.position(),
            clientAddress,
            clientControlPort
        )
        
        controlSocket.send(packet)
        Log.d(TAG, "Sent invitation accepted")
    }
    
    private fun handleSynchronization(buffer: ByteBuffer, address: InetAddress, port: Int) {
        val ssrc = buffer.int
        val count = buffer.get().toInt() and 0xFF
        val padding = buffer.get()
        val padding2 = buffer.short
        val timestamp1 = buffer.long
        val timestamp2 = buffer.long
        val timestamp3 = buffer.long
        
        // Send synchronization response
        sendSynchronizationResponse(ssrc, timestamp1, timestamp2)
    }
    
    private fun sendSynchronizationResponse(clientSSRC: Int, timestamp1: Long, timestamp2: Long) {
        val buffer = ByteBuffer.allocate(36).order(ByteOrder.BIG_ENDIAN)
        
        val now = System.currentTimeMillis()
        
        buffer.putShort(APPLE_MIDI_SIGNATURE.toShort())
        buffer.putShort(CMD_SYNCHRONIZATION.toShort())
        buffer.putInt(ssrc)
        buffer.put(1) // Count
        buffer.put(0) // Padding
        buffer.putShort(0) // Padding
        buffer.putLong(timestamp1)
        buffer.putLong(timestamp2)
        buffer.putLong(now)
        
        val packet = DatagramPacket(
            buffer.array(),
            buffer.position(),
            clientAddress,
            clientControlPort
        )
        
        try {
            controlSocket.send(packet)
        } catch (e: Exception) {
            Log.e(TAG, "Error sending synchronization response", e)
        }
    }
    
    private fun handleEndSession() {
        Log.i(TAG, "Session ended by client")
        isConnected = false
    }
    
    private fun sendEndSession() {
        if (clientAddress == null) return
        
        val buffer = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        
        buffer.putShort(APPLE_MIDI_SIGNATURE.toShort())
        buffer.putShort(CMD_END_SESSION.toShort())
        buffer.putInt(2) // Protocol version
        buffer.putInt(0) // Initiator token
        buffer.putInt(ssrc)
        
        val packet = DatagramPacket(
            buffer.array(),
            buffer.position(),
            clientAddress,
            clientControlPort
        )
        
        try {
            controlSocket.send(packet)
            Log.d(TAG, "Sent end session")
        } catch (e: Exception) {
            Log.e(TAG, "Error sending end session", e)
        }
    }
    
    private suspend fun keepAliveLoop() {
        while (true) {
            delay(10000) // Send keep-alive every 10 seconds
            
            if (isConnected && clientAddress != null) {
                sendSynchronization()
            }
        }
    }
    
    private fun sendSynchronization() {
        val buffer = ByteBuffer.allocate(36).order(ByteOrder.BIG_ENDIAN)
        
        val now = System.currentTimeMillis()
        
        buffer.putShort(APPLE_MIDI_SIGNATURE.toShort())
        buffer.putShort(CMD_SYNCHRONIZATION.toShort())
        buffer.putInt(ssrc)
        buffer.put(0) // Count
        buffer.put(0) // Padding
        buffer.putShort(0) // Padding
        buffer.putLong(now)
        buffer.putLong(0)
        buffer.putLong(0)
        
        val packet = DatagramPacket(
            buffer.array(),
            buffer.position(),
            clientAddress,
            clientControlPort
        )
        
        try {
            controlSocket.send(packet)
        } catch (e: Exception) {
            Log.e(TAG, "Error sending synchronization", e)
        }
    }
    
    fun handleDataPacket(address: InetAddress, port: Int) {
        // Update client address/port if not set
        if (clientAddress == null) {
            clientAddress = address
            clientDataPort = port
        }
    }
    
    fun isConnected(): Boolean = isConnected
    
    fun getClientAddress(): InetAddress? = clientAddress
    
    fun getClientPort(): Int = clientDataPort
}
