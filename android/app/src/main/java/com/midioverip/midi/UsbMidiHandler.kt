package com.midioverip.midi

import android.media.midi.MidiDevice
import android.media.midi.MidiInputPort
import android.media.midi.MidiReceiver
import android.util.Log
import java.io.IOException

class UsbMidiHandler(private val device: MidiDevice) {
    private val TAG = "UsbMidiHandler"
    private var outputPort: MidiDevice.MidiConnection? = null
    private var midiReceiver: MidiReceiver? = null
    
    interface MidiMessageListener {
        fun onMidiMessage(data: ByteArray, offset: Int, count: Int, timestamp: Long)
    }
    
    private var listener: MidiMessageListener? = null
    
    fun setListener(listener: MidiMessageListener) {
        this.listener = listener
    }
    
    fun startReceiving() {
        if (device.info.outputPortCount == 0) {
            Log.e(TAG, "Device has no output ports")
            return
        }
        
        midiReceiver = object : MidiReceiver() {
            override fun onSend(data: ByteArray, offset: Int, count: Int, timestamp: Long) {
                listener?.onMidiMessage(data, offset, count, timestamp)
            }
        }
        
        outputPort = device.openOutputPort(0)
        outputPort?.connect(midiReceiver)
        Log.d(TAG, "Started receiving MIDI from device")
    }
    
    fun sendMidiMessage(data: ByteArray, offset: Int, count: Int, timestamp: Long = 0) {
        if (device.info.inputPortCount == 0) {
            Log.w(TAG, "Device has no input ports, cannot send MIDI")
            return
        }
        
        try {
            val inputPort = device.openInputPort(0)
            inputPort?.send(data, offset, count, timestamp)
            inputPort?.close()
        } catch (e: IOException) {
            Log.e(TAG, "Error sending MIDI message", e)
        }
    }
    
    fun stopReceiving() {
        try {
            outputPort?.close()
            outputPort = null
            midiReceiver = null
            Log.d(TAG, "Stopped receiving MIDI from device")
        } catch (e: IOException) {
            Log.e(TAG, "Error closing MIDI connection", e)
        }
    }
    
    fun close() {
        stopReceiving()
        try {
            device.close()
        } catch (e: IOException) {
            Log.e(TAG, "Error closing device", e)
        }
    }
}
