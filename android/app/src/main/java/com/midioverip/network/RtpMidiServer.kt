package com.midioverip.network

import android.util.Log
import kotlinx.coroutines.*
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RtpMidiServer(private val port: Int = 5004) {
    private val TAG = "RtpMidiServer"
    private var socket: DatagramSocket? = null
    private var controlSocket: DatagramSocket? = null
    private var job: Job? = null
    private var isRunning = false
    private var sequenceNumber: Int = 0
    private var ssrc: Int = (Math.random() * Int.MAX_VALUE).toInt()
    
    private var session: AppleMidiSession? = null
    
    interface MidiMessageListener {
        fun onMidiReceived(data: ByteArray)
    }
    
    private var listener: MidiMessageListener? = null
    
    fun setListener(listener: MidiMessageListener) {
        this.listener = listener
    }
    
    fun start(sessionName: String = "Android MIDI Server") {
        if (isRunning) {
            Log.w(TAG, "Server already running")
            return
        }
        
        try {
            socket = DatagramSocket(port)
            controlSocket = DatagramSocket(port + 1)
            
            session = AppleMidiSession(socket!!, controlSocket!!, ssrc, sessionName)
            session?.start()
            
            isRunning = true
            
            job = CoroutineScope(Dispatchers.IO).launch {
                receiveLoop()
            }
            
            Log.i(TAG, "RTP-MIDI Server started on port $port")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start server", e)
            stop()
        }
    }
    
    fun stop() {
        isRunning = false
        job?.cancel()
        session?.stop()
        
        socket?.close()
        controlSocket?.close()
        
        socket = null
        controlSocket = null
        session = null
        
        Log.i(TAG, "RTP-MIDI Server stopped")
    }
    
    private suspend fun receiveLoop() {
        val buffer = ByteArray(1500)
        
        while (isRunning) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                socket?.receive(packet)
                
                val data = packet.data.copyOfRange(0, packet.length)
                processRtpPacket(data, packet.address, packet.port)
            } catch (e: Exception) {
                if (isRunning) {
                    Log.e(TAG, "Error receiving packet", e)
                }
            }
        }
    }
    
    private fun processRtpPacket(data: ByteArray, address: InetAddress, port: Int) {
        if (data.size < 12) return
        
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        
        // Parse RTP header
        val vpxcc = buffer.get().toInt() and 0xFF
        val version = (vpxcc shr 6) and 0x03
        val padding = (vpxcc shr 5) and 0x01
        val extension = (vpxcc shr 4) and 0x01
        val csrcCount = vpxcc and 0x0F
        
        val mpt = buffer.get().toInt() and 0xFF
        val marker = (mpt shr 7) and 0x01
        val payloadType = mpt and 0x7F
        
        if (version != 2 || payloadType != 97) {
            // Not RTP-MIDI
            return
        }
        
        val seq = buffer.short.toInt() and 0xFFFF
        val timestamp = buffer.int
        val ssrcReceived = buffer.int
        
        // Skip CSRC if present
        buffer.position(buffer.position() + csrcCount * 4)
        
        // Extract MIDI payload
        val payloadLength = data.size - buffer.position()
        val payload = ByteArray(payloadLength)
        buffer.get(payload)
        
        // Process MIDI commands from payload
        processMidiPayload(payload)
        
        // Update session with received packet info
        session?.handleDataPacket(address, port)
    }
    
    private fun processMidiPayload(payload: ByteArray) {
        if (payload.isEmpty()) return
        
        // RTP-MIDI payload format: command section + journal section
        // For simplicity, we'll extract MIDI commands from the command section
        var offset = 0
        
        // Check if there's a command section
        if (offset < payload.size) {
            val flags = payload[offset].toInt() and 0xFF
            val hasJournal = (flags and 0x80) != 0
            val hasFirstBit = (flags and 0x40) != 0
            val hasPBit = (flags and 0x20) != 0
            val len = flags and 0x0F
            
            offset++
            
            // Extract MIDI commands
            val midiData = mutableListOf<Byte>()
            while (offset < payload.size && !hasJournal) {
                midiData.add(payload[offset])
                offset++
            }
            
            if (midiData.isNotEmpty()) {
                listener?.onMidiReceived(midiData.toByteArray())
            }
        }
    }
    
    fun sendMidiMessage(midiData: ByteArray, timestamp: Long = System.currentTimeMillis()) {
        if (!isRunning || session?.isConnected() != true) {
            return
        }
        
        try {
            val clientAddress = session?.getClientAddress() ?: return
            val clientPort = session?.getClientPort() ?: return
            
            // Build RTP-MIDI packet
            val packet = buildRtpMidiPacket(midiData, timestamp)
            
            val datagramPacket = DatagramPacket(packet, packet.size, clientAddress, clientPort)
            socket?.send(datagramPacket)
            
            sequenceNumber++
        } catch (e: Exception) {
            Log.e(TAG, "Error sending MIDI message", e)
        }
    }
    
    private fun buildRtpMidiPacket(midiData: ByteArray, timestamp: Long): ByteArray {
        // RTP header (12 bytes) + MIDI payload
        val headerSize = 12
        val payloadSize = 1 + midiData.size // 1 byte for command section header
        val buffer = ByteBuffer.allocate(headerSize + payloadSize).order(ByteOrder.BIG_ENDIAN)
        
        // RTP Header
        buffer.put((0x80).toByte()) // V=2, P=0, X=0, CC=0
        buffer.put((0x61).toByte()) // M=0, PT=97 (RTP-MIDI)
        buffer.putShort((sequenceNumber and 0xFFFF).toShort())
        buffer.putInt((timestamp and 0xFFFFFFFF).toInt())
        buffer.putInt(ssrc)
        
        // MIDI Command Section
        buffer.put((0x80 or midiData.size).toByte()) // B=1, J=0, Z=0, P=0, LEN
        buffer.put(midiData)
        
        return buffer.array()
    }
    
    fun getPort(): Int = port
    
    fun isRunning(): Boolean = isRunning && session?.isConnected() == true
}
