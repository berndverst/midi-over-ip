# MIDI over IP

An efficient solution for streaming MIDI data from a USB MIDI device connected to an Android device to a macOS machine, making it available as a virtual MIDI device in DAWs (Digital Audio Workstations).

## Overview

This project consists of two main components:

1. **Android Server** - Captures MIDI data from USB MIDI devices and streams it over the network using RTP-MIDI
2. **macOS Client** - Receives RTP-MIDI streams and creates virtual MIDI devices that appear in DAWs

## Features

### Android Server
- ✅ Access USB MIDI devices via Android's `android.media.midi` API
- ✅ RTP-MIDI (RFC 6295) protocol implementation
- ✅ AppleMIDI session protocol for connection management
- ✅ mDNS/DNS-SD (Bonjour) advertising for auto-discovery
- ✅ Bidirectional MIDI support
- ✅ Clean UI for device selection and status monitoring
- ✅ Low-latency UDP transport

### macOS Client
- ✅ RTP-MIDI (RFC 6295) client implementation
- ✅ AppleMIDI session protocol support
- ✅ Automatic server discovery via mDNS/Bonjour
- ✅ Virtual MIDI device creation using CoreMIDI
- ✅ CLI interface for server discovery and connection management
- ✅ High-performance async implementation using Tokio
- ✅ Clock synchronization for accurate timing

## Architecture

### Protocol Stack

```
┌─────────────────────────────────────────────┐
│            DAW (Logic, Ableton, etc.)       │
└─────────────────────────────────────────────┘
                    ▲
                    │ CoreMIDI
                    │
┌─────────────────────────────────────────────┐
│         macOS Client (Rust)                 │
│  ┌────────────────────────────────────────┐ │
│  │  Virtual MIDI Device                   │ │
│  └────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────┐ │
│  │  RTP-MIDI Client                       │ │
│  └────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────┐ │
│  │  AppleMIDI Session                     │ │
│  └────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────┐ │
│  │  mDNS Discovery                        │ │
│  └────────────────────────────────────────┘ │
└─────────────────────────────────────────────┘
                    ▲
                    │ UDP/IP (RTP-MIDI)
                    │
               Network (WiFi)
                    │
                    ▼
┌─────────────────────────────────────────────┐
│         Android Server (Kotlin)             │
│  ┌────────────────────────────────────────┐ │
│  │  mDNS Advertiser                       │ │
│  └────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────┐ │
│  │  AppleMIDI Session                     │ │
│  └────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────┐ │
│  │  RTP-MIDI Server                       │ │
│  └────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────┐ │
│  │  USB MIDI Handler                      │ │
│  └────────────────────────────────────────┘ │
└─────────────────────────────────────────────┘
                    ▲
                    │ USB
                    │
┌─────────────────────────────────────────────┐
│         USB MIDI Device                     │
│    (Keyboard, Controller, etc.)             │
└─────────────────────────────────────────────┘
```

## Requirements

### Android Server
- Android 6.0 (API level 23) or higher
- USB OTG support
- USB MIDI device

### macOS Client
- macOS 10.15 (Catalina) or later
- Rust 1.70 or later for building from source

## Building from Source

### Android Server

```bash
cd android
./gradlew assembleDebug
```

The APK will be available at `android/app/build/outputs/apk/debug/app-debug.apk`

Install on your Android device:
```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

### macOS Client

```bash
cd macos-client
cargo build --release
```

The binary will be available at `target/release/midi-over-ip-client`

Optionally, install it:
```bash
cargo install --path .
```

## Usage

### Android Server

1. Connect your USB MIDI device to your Android device using a USB OTG adapter
2. Launch the "MIDI over IP" app
3. Select your MIDI device from the dropdown
4. Tap "Start Server"
5. The app will advertise itself on the network via mDNS

### macOS Client

#### Discover available servers

```bash
midi-over-ip-client discover --duration 5
```

#### Connect to a server

```bash
midi-over-ip-client connect <server-ip-or-hostname> --port 5004 --name "My MIDI Device"
```

For example:
```bash
midi-over-ip-client connect 192.168.1.100 --port 5004 --name "Android MIDI"
```

If you used discover, you can connect using the hostname shown:
```bash
midi-over-ip-client connect android-device.local --port 5004 --name "Android MIDI"
```

Once connected, open your DAW and you should see "Android MIDI" (or whatever name you specified) as an available MIDI input device.

#### List MIDI devices

```bash
midi-over-ip-client list
```

This shows all MIDI sources and destinations currently available on your Mac.

## Performance

### Target Metrics
- **Latency**: < 10ms under normal network conditions
- **Jitter**: Handled with appropriate buffering strategies
- **CPU Usage**: Minimal impact on both Android and macOS

### Network Requirements
- Both devices must be on the same local network
- WiFi 5 (802.11ac) or better recommended
- 5GHz WiFi preferred for lower latency
- Stable connection with low packet loss

## Troubleshooting

See [docs/setup.md](docs/setup.md) for detailed setup instructions and troubleshooting.

## Protocol Details

This implementation follows:
- **RFC 6295** - RTP Payload Format for MIDI
- **AppleMIDI/RTP-MIDI Session Protocol** for connection management and synchronization

See [docs/protocol.md](docs/protocol.md) for technical details.

## Project Structure

```
midi-over-ip/
├── README.md
├── android/                          # Android server app
│   ├── app/
│   │   ├── src/main/
│   │   │   ├── java/com/midioverip/
│   │   │   │   ├── MainActivity.kt           # Main UI and app logic
│   │   │   │   ├── midi/
│   │   │   │   │   ├── MidiDeviceManager.kt  # USB MIDI device discovery
│   │   │   │   │   └── UsbMidiHandler.kt     # MIDI data handling
│   │   │   │   └── network/
│   │   │   │       ├── RtpMidiServer.kt      # RTP-MIDI server
│   │   │   │       ├── AppleMidiSession.kt   # Session management
│   │   │   │       └── MdnsAdvertiser.kt     # mDNS/Bonjour advertising
│   │   │   └── AndroidManifest.xml
│   │   └── build.gradle.kts
│   ├── build.gradle.kts
│   └── settings.gradle.kts
├── macos-client/                     # macOS client
│   ├── Cargo.toml
│   └── src/
│       ├── main.rs                   # Entry point and CLI
│       ├── cli.rs                    # CLI command handlers
│       ├── rtpmidi/
│       │   ├── mod.rs
│       │   ├── protocol.rs           # RTP-MIDI packet parsing
│       │   ├── journal.rs            # Recovery journal
│       │   └── session.rs            # AppleMIDI session
│       ├── coremidi/
│       │   ├── mod.rs
│       │   └── virtual_device.rs     # CoreMIDI virtual device
│       └── discovery/
│           └── mdns.rs               # mDNS service discovery
└── docs/
    ├── protocol.md                   # Protocol specifications
    └── setup.md                      # Detailed setup guide
```

## License

This project is provided as-is for educational and development purposes.

## Contributing

Contributions are welcome! Please feel free to submit issues or pull requests.

## Acknowledgments

- RTP-MIDI specification: RFC 6295
- AppleMIDI protocol documentation
- CoreMIDI framework documentation
- Android MIDI API documentation