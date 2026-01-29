# Setup and Troubleshooting Guide

This guide provides detailed instructions for setting up and troubleshooting the MIDI over IP system.

## Prerequisites

### Android Device

1. **Android Version**: Android 6.0 (Marshmallow) or higher
2. **USB OTG Support**: Your device must support USB On-The-Go
3. **Developer Options**: Enable USB debugging if building/installing from source

### macOS Computer

1. **Operating System**: macOS 10.15 (Catalina) or later
2. **Development Tools** (if building from source):
   - Xcode Command Line Tools
   - Rust 1.70 or later

### Network

1. Both devices must be on the same local network (WiFi)
2. Firewall must allow UDP traffic on ports 5004-5005
3. For best performance:
   - Use 5GHz WiFi band
   - Ensure strong signal strength on both devices
   - Minimize other network traffic

## Installation

### Android Server

#### Option 1: Build from Source

```bash
# Clone the repository
git clone https://github.com/berndverst/midi-over-ip.git
cd midi-over-ip/android

# Build the APK
./gradlew assembleDebug

# Install on connected device
adb install app/build/outputs/apk/debug/app-debug.apk
```

#### Option 2: Install Pre-built APK

```bash
# Install using adb
adb install app-debug.apk
```

### macOS Client

#### Building from Source

```bash
# Install Rust if not already installed
curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh

# Clone the repository
git clone https://github.com/berndverst/midi-over-ip.git
cd midi-over-ip/macos-client

# Build release version
cargo build --release

# The binary is now at target/release/midi-over-ip-client

# Optionally install to system
cargo install --path .
```

## Configuration

### Android Server Setup

1. **Connect USB MIDI Device**
   - Use a USB OTG adapter to connect your MIDI device
   - The device should be recognized automatically
   - Grant USB permission when prompted

2. **Launch the App**
   - Open "MIDI over IP" from your app drawer

3. **Select MIDI Device**
   - Choose your MIDI device from the dropdown menu
   - If no devices appear, check USB connection

4. **Start Server**
   - Tap "Start Server"
   - Status should change to "Advertising on network"
   - When a client connects, status changes to "Connected"

### macOS Client Setup

1. **Find the Server**
   ```bash
   midi-over-ip-client discover --duration 5
   ```
   
   This will show all available MIDI servers on your network.

2. **Connect to Server**
   ```bash
   midi-over-ip-client connect <server-ip> --port 5004 --name "My MIDI"
   ```
   
   Replace `<server-ip>` with the IP address or hostname from the discovery step.

3. **Verify in DAW**
   - Open your DAW (Logic Pro, Ableton Live, etc.)
   - Go to MIDI settings
   - You should see "My MIDI" (or whatever name you specified) as an available MIDI input
   - Enable it and start receiving MIDI!

## Troubleshooting

### Android Issues

#### No USB MIDI Devices Found

**Symptoms**: Device dropdown shows "No USB MIDI devices connected"

**Solutions**:
1. Check USB OTG adapter connection
2. Try a different USB OTG adapter (some don't support MIDI)
3. Ensure MIDI device is powered on
4. Try disconnecting and reconnecting the device
5. Grant USB permissions when prompted
6. Check if device works with other MIDI apps

#### Server Won't Start

**Symptoms**: Error when tapping "Start Server"

**Solutions**:
1. Check that a device is selected
2. Restart the app
3. Check Android logs: `adb logcat | grep MidiOverIP`
4. Ensure WiFi is connected
5. Grant all requested permissions

#### No Network Connection

**Symptoms**: Server starts but clients can't discover/connect

**Solutions**:
1. Ensure both devices are on the same WiFi network
2. Check if WiFi network allows device-to-device communication (some public/guest networks block this)
3. Disable VPN on either device
4. Check firewall settings
5. Try disabling and re-enabling WiFi on Android

### macOS Issues

#### Build Errors

**Symptoms**: Compilation fails

**Solutions**:
1. Update Rust: `rustup update`
2. Ensure Xcode Command Line Tools are installed: `xcode-select --install`
3. Clean build directory: `cargo clean`
4. Check you're on macOS 10.15 or later

#### Can't Discover Servers

**Symptoms**: `discover` command finds no servers

**Solutions**:
1. Ensure Android server is running and showing "Advertising"
2. Check both devices are on same network
3. Try increasing discovery duration: `--duration 10`
4. Check macOS firewall settings
5. Try connecting directly with IP address instead

#### Connection Timeouts

**Symptoms**: "Timeout waiting for invitation accepted"

**Solutions**:
1. Verify server IP address and port
2. Check network connectivity: `ping <server-ip>`
3. Ensure ports 5004-5005 are not blocked by firewall
4. Try restarting Android server
5. Check for network congestion

#### No MIDI Data in DAW

**Symptoms**: Client connects but DAW receives no MIDI

**Solutions**:
1. Check MIDI device is sending data (test with Android app logs)
2. Verify DAW has selected the virtual MIDI input
3. Enable MIDI input in DAW track
4. Check DAW MIDI monitor for incoming messages
5. Try disconnecting and reconnecting
6. Restart DAW

### Network Performance Issues

#### High Latency

**Symptoms**: Noticeable delay between playing and hearing sound

**Solutions**:
1. Move devices closer to WiFi router
2. Switch to 5GHz WiFi band
3. Reduce other network traffic
4. Check WiFi signal strength
5. Consider using wired Ethernet for Mac (with adapter)
6. Close background apps on Android

#### Dropped Notes/Glitches

**Symptoms**: MIDI notes occasionally don't play or are cut off

**Solutions**:
1. Check for network packet loss
2. Reduce WiFi interference (move away from microwave, etc.)
3. Use a dedicated WiFi network if possible
4. Update router firmware
5. Try different WiFi channel
6. Reduce MIDI traffic (avoid dense passages during testing)

## Advanced Configuration

### Custom Ports

To use different ports, modify the server and client code:

**Android**: Change `port` parameter in `RtpMidiServer` constructor
**macOS**: Specify `--port` option when connecting

### Multiple MIDI Devices

To stream multiple MIDI devices:
1. Run multiple instances of the Android server app on different devices
2. Connect each macOS client instance to a different server
3. Each will appear as a separate virtual MIDI device

### Performance Tuning

For lowest possible latency:

1. **Network**
   - Use 5GHz WiFi
   - Position devices close to router
   - Minimize other WiFi clients

2. **Android**
   - Close background apps
   - Disable battery optimization for the app
   - Use developer options to force GPU rendering

3. **macOS**
   - Close unnecessary applications
   - Adjust audio buffer size in DAW (smaller = lower latency but higher CPU)

## Testing

### Verify MIDI Flow

1. **Android Side**
   - Play notes on MIDI device
   - Check app logs for "Sent MIDI to network"

2. **macOS Side**
   - Check terminal output for "Forwarded MIDI command"
   - Use MIDI monitor app to verify data

3. **DAW Side**
   - Enable MIDI input monitoring
   - Check MIDI activity indicator

### Network Diagnostics

```bash
# Test connectivity
ping <android-ip>

# Check for packet loss
ping -c 100 <android-ip>

# Test UDP connectivity (on macOS)
nc -u <android-ip> 5004

# Monitor network traffic (requires Wireshark)
# Filter: udp.port == 5004 or udp.port == 5005
```

## Logging and Debugging

### Android Logs

```bash
# View all app logs
adb logcat | grep MidiOverIP

# Filter by component
adb logcat | grep RtpMidiServer
adb logcat | grep AppleMidiSession
adb logcat | grep MdnsAdvertiser
```

### macOS Logs

The client outputs logs to stdout by default. Increase verbosity:

```bash
RUST_LOG=debug midi-over-ip-client connect <server-ip>
```

## FAQ

**Q: Can I use this over the internet?**
A: Not recommended. The protocol is designed for local networks. Internet latency would be too high for real-time MIDI.

**Q: Does this work with all DAWs?**
A: Yes, any DAW that supports CoreMIDI on macOS should work (Logic Pro, Ableton Live, FL Studio, Reaper, etc.).

**Q: Can I use this with iOS instead of macOS?**
A: Not currently. The client is specifically written for macOS. An iOS version would require different implementation.

**Q: What's the expected latency?**
A: Under optimal conditions (good WiFi, close to router), latency is typically 5-10ms, which is imperceptible for most musical applications.

**Q: Can I use Bluetooth instead of WiFi?**
A: No. Bluetooth has much higher latency and isn't suitable for real-time MIDI. WiFi (especially 5GHz) is required.

**Q: Can multiple clients connect to one server?**
A: Currently, the implementation supports one client at a time. Multi-client support would require protocol extensions.

## Getting Help

If you encounter issues not covered in this guide:

1. Check the GitHub issues page
2. Enable debug logging and capture logs
3. Note your exact Android version, macOS version, and network setup
4. Open an issue with detailed information

## References

- [Android MIDI API Documentation](https://developer.android.com/reference/android/media/midi/package-summary)
- [CoreMIDI Documentation](https://developer.apple.com/documentation/coremidi)
- [RFC 6295 - RTP-MIDI](https://tools.ietf.org/html/rfc6295)
