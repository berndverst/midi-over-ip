package com.midioverip.midi

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.os.Handler
import android.os.Looper
import android.util.Log

class MidiDeviceManager(private val context: Context) {
    private val TAG = "MidiDeviceManager"
    private val midiManager: MidiManager = context.getSystemService(Context.MIDI_SERVICE) as MidiManager
    private var deviceCallback: MidiManager.DeviceCallback? = null
    private val handler = Handler(Looper.getMainLooper())
    
    interface DeviceListener {
        fun onDevicesChanged(devices: List<MidiDeviceInfo>)
    }
    
    private var listener: DeviceListener? = null
    
    fun setListener(listener: DeviceListener) {
        this.listener = listener
    }
    
    fun startListening() {
        deviceCallback = object : MidiManager.DeviceCallback() {
            override fun onDeviceAdded(device: MidiDeviceInfo) {
                Log.d(TAG, "Device added: ${device.properties.getString(MidiDeviceInfo.PROPERTY_NAME)}")
                notifyDevicesChanged()
            }
            
            override fun onDeviceRemoved(device: MidiDeviceInfo) {
                Log.d(TAG, "Device removed: ${device.properties.getString(MidiDeviceInfo.PROPERTY_NAME)}")
                notifyDevicesChanged()
            }
        }
        
        midiManager.registerDeviceCallback(deviceCallback!!, handler)
        notifyDevicesChanged()
    }
    
    fun stopListening() {
        deviceCallback?.let {
            midiManager.unregisterDeviceCallback(it)
        }
        deviceCallback = null
    }
    
    fun getAvailableDevices(): List<MidiDeviceInfo> {
        return midiManager.devices.filter { device ->
            // Filter for USB MIDI devices with input ports
            device.type == MidiDeviceInfo.TYPE_USB && device.outputPortCount > 0
        }
    }
    
    fun openDevice(deviceInfo: MidiDeviceInfo, callback: (MidiDevice?) -> Unit) {
        midiManager.openDevice(deviceInfo, { device ->
            callback(device)
        }, handler)
    }
    
    private fun notifyDevicesChanged() {
        listener?.onDevicesChanged(getAvailableDevices())
    }
    
    fun getDeviceName(deviceInfo: MidiDeviceInfo): String {
        return deviceInfo.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "Unknown Device"
    }
}
