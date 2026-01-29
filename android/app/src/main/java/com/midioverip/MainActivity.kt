package com.midioverip

import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.midioverip.midi.MidiDeviceManager
import com.midioverip.midi.UsbMidiHandler
import com.midioverip.network.MdnsAdvertiser
import com.midioverip.network.RtpMidiServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    private lateinit var deviceSpinner: Spinner
    private lateinit var statusText: TextView
    private lateinit var startStopButton: Button
    private lateinit var logText: TextView
    
    private lateinit var midiDeviceManager: MidiDeviceManager
    private var usbMidiHandler: UsbMidiHandler? = null
    private lateinit var rtpMidiServer: RtpMidiServer
    private lateinit var mdnsAdvertiser: MdnsAdvertiser
    
    private var currentDevice: MidiDevice? = null
    private var selectedDeviceInfo: MidiDeviceInfo? = null
    private var isServerRunning = false
    
    private val deviceList = mutableListOf<MidiDeviceInfo>()
    private lateinit var deviceAdapter: ArrayAdapter<String>
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        
        // Initialize views
        deviceSpinner = findViewById(R.id.deviceSpinner)
        statusText = findViewById(R.id.statusText)
        startStopButton = findViewById(R.id.startStopButton)
        logText = findViewById(R.id.logText)
        
        // Initialize components
        midiDeviceManager = MidiDeviceManager(this)
        rtpMidiServer = RtpMidiServer(5004)
        mdnsAdvertiser = MdnsAdvertiser(this)
        
        // Setup device spinner
        deviceAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, mutableListOf<String>())
        deviceAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        deviceSpinner.adapter = deviceAdapter
        
        deviceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position < deviceList.size) {
                    selectedDeviceInfo = deviceList[position]
                    log("Selected device: ${midiDeviceManager.getDeviceName(selectedDeviceInfo!!)}")
                }
            }
            
            override fun onNothingSelected(parent: AdapterView<*>?) {
                selectedDeviceInfo = null
            }
        }
        
        // Setup button
        startStopButton.setOnClickListener {
            if (isServerRunning) {
                stopServer()
            } else {
                startServer()
            }
        }
        
        // Setup MIDI device listener
        midiDeviceManager.setListener(object : MidiDeviceManager.DeviceListener {
            override fun onDevicesChanged(devices: List<MidiDeviceInfo>) {
                updateDeviceList(devices)
            }
        })
        
        // Setup RTP-MIDI listener
        rtpMidiServer.setListener(object : RtpMidiServer.MidiMessageListener {
            override fun onMidiReceived(data: ByteArray) {
                // Handle MIDI from network (if bidirectional)
                usbMidiHandler?.sendMidiMessage(data, 0, data.size)
                log("Received MIDI from network: ${data.size} bytes")
            }
        })
        
        // Start listening for devices
        midiDeviceManager.startListening()
        
        log("MIDI over IP initialized")
    }
    
    override fun onDestroy() {
        super.onDestroy()
        stopServer()
        midiDeviceManager.stopListening()
    }
    
    private fun updateDeviceList(devices: List<MidiDeviceInfo>) {
        deviceList.clear()
        deviceList.addAll(devices)
        
        deviceAdapter.clear()
        
        if (devices.isEmpty()) {
            deviceAdapter.add(getString(R.string.no_devices))
        } else {
            devices.forEach { device ->
                deviceAdapter.add(midiDeviceManager.getDeviceName(device))
            }
        }
        
        deviceAdapter.notifyDataSetChanged()
    }
    
    private fun startServer() {
        if (selectedDeviceInfo == null) {
            log("Error: No device selected")
            Toast.makeText(this, "Please select a MIDI device", Toast.LENGTH_SHORT).show()
            return
        }
        
        log("Starting server...")
        
        lifecycleScope.launch {
            try {
                // Open MIDI device
                withContext(Dispatchers.Main) {
                    midiDeviceManager.openDevice(selectedDeviceInfo!!) { device ->
                        if (device != null) {
                            currentDevice = device
                            
                            // Setup MIDI handler
                            usbMidiHandler = UsbMidiHandler(device)
                            usbMidiHandler?.setListener(object : UsbMidiHandler.MidiMessageListener {
                                override fun onMidiMessage(data: ByteArray, offset: Int, count: Int, timestamp: Long) {
                                    // Forward MIDI to network
                                    rtpMidiServer.sendMidiMessage(data.copyOfRange(offset, offset + count), timestamp)
                                    log("Sent MIDI to network: $count bytes")
                                }
                            })
                            usbMidiHandler?.startReceiving()
                            
                            // Start RTP-MIDI server
                            val deviceName = midiDeviceManager.getDeviceName(selectedDeviceInfo!!)
                            rtpMidiServer.start(deviceName)
                            
                            // Start mDNS advertising
                            mdnsAdvertiser.startAdvertising(deviceName, rtpMidiServer.getPort())
                            
                            isServerRunning = true
                            updateUI()
                            
                            log("Server started successfully")
                            log("Advertising as: $deviceName")
                        } else {
                            log("Error: Failed to open MIDI device")
                            Toast.makeText(this@MainActivity, "Failed to open device", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } catch (e: Exception) {
                log("Error starting server: ${e.message}")
                e.printStackTrace()
            }
        }
    }
    
    private fun stopServer() {
        log("Stopping server...")
        
        isServerRunning = false
        
        // Stop mDNS advertising
        mdnsAdvertiser.stopAdvertising()
        
        // Stop RTP-MIDI server
        rtpMidiServer.stop()
        
        // Stop MIDI handler
        usbMidiHandler?.close()
        usbMidiHandler = null
        
        // Close device
        currentDevice?.close()
        currentDevice = null
        
        updateUI()
        
        log("Server stopped")
    }
    
    private fun updateUI() {
        runOnUiThread {
            if (isServerRunning && rtpMidiServer.isRunning()) {
                statusText.text = getString(R.string.connected)
                statusText.setTextColor(getColor(android.R.color.holo_green_dark))
                startStopButton.text = getString(R.string.stop_server)
                deviceSpinner.isEnabled = false
            } else if (isServerRunning) {
                statusText.text = getString(R.string.advertising)
                statusText.setTextColor(getColor(android.R.color.holo_orange_dark))
                startStopButton.text = getString(R.string.stop_server)
                deviceSpinner.isEnabled = false
            } else {
                statusText.text = getString(R.string.disconnected)
                statusText.setTextColor(getColor(android.R.color.darker_gray))
                startStopButton.text = getString(R.string.start_server)
                deviceSpinner.isEnabled = true
            }
        }
    }
    
    private fun log(message: String) {
        runOnUiThread {
            val timestamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date())
            logText.append("[$timestamp] $message\n")
            
            // Auto-scroll to bottom
            val scrollView = logText.parent as? ScrollView
            scrollView?.post {
                scrollView.fullScroll(View.FOCUS_DOWN)
            }
        }
    }
}
