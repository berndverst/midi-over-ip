# RTP-MIDI Protocol Details

This document describes the technical implementation of the RTP-MIDI protocol used in this project.

## Overview

RTP-MIDI (RFC 6295) defines a method for transporting MIDI data over IP networks using the Real-time Transport Protocol (RTP). This implementation also includes the AppleMIDI session protocol for connection management.

## RTP-MIDI Packet Structure

### RTP Header (12 bytes)

```
 0                   1                   2                   3
 0 1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|V=2|P|X|  CC   |M|     PT      |       sequence number         |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|                           timestamp                           |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|           synchronization source (SSRC) identifier            |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
```

- **V (Version)**: Always 2 for RTP version 2
- **P (Padding)**: Indicates if packet contains padding
- **X (Extension)**: Indicates if header extension is present
- **CC (CSRC Count)**: Number of CSRC identifiers following the header
- **M (Marker)**: Application-specific marker bit
- **PT (Payload Type)**: 97 for RTP-MIDI
- **Sequence Number**: Increments by 1 for each packet sent
- **Timestamp**: Sampling instant of the first octet in the RTP data packet
- **SSRC**: Synchronization source identifier (unique per stream)

### MIDI Command Section

```
 0                   1                   2                   3
 0 1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|B|J|Z|P|  LEN  |  MIDI data...                                 |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
```

- **B**: Header bit (always 1 for command section)
- **J**: Journal present flag
- **Z**: First command flag
- **P**: Phantom flag
- **LEN**: Length of MIDI commands

## AppleMIDI Session Protocol

### Session Establishment

The AppleMIDI protocol uses a handshake process:

1. **Invitation (IN)**
   ```
   0xFFFF 0x494E [protocol version] [initiator token] [SSRC] [name]
   ```

2. **Invitation Accepted (OK)**
   ```
   0xFFFF 0x4F4B [protocol version] [initiator token] [SSRC] [name]
   ```

3. **Invitation Rejected (NO)**
   ```
   0xFFFF 0x4E4F [protocol version] [initiator token] [SSRC] [name]
   ```

### Synchronization (CK)

Used for clock synchronization between peers:

```
0xFFFF 0x434B [SSRC] [count] [padding] [timestamp1] [timestamp2] [timestamp3]
```

The synchronization exchange allows peers to calculate network latency and synchronize their clocks.

### Session Termination (BY)

```
0xFFFF 0x4259 [protocol version] [initiator token] [SSRC]
```

## Port Usage

- **Data Port**: 5004 (UDP) - Used for RTP-MIDI data packets
- **Control Port**: 5005 (UDP) - Used for AppleMIDI session protocol

## Recovery Journal

The recovery journal section (when present) provides state recovery information for MIDI channels. This allows receivers to recover from packet loss.

Journal sections include:
- **System Journal**: Clock ticks, active sensing
- **Channel Journals**: Note states, controller states, program changes, etc.

## Timing and Latency

### Timestamp Calculation

The RTP timestamp field represents the sampling instant of the first MIDI command in the packet. For MIDI over IP:

- Timestamps are in milliseconds
- Clock rate is typically 10kHz or higher
- Delta times between MIDI commands are encoded within the command section

### Latency Sources

1. **Encoding**: Time to packetize MIDI data
2. **Network**: Transmission delay over WiFi/Ethernet
3. **Jitter**: Variation in packet arrival times
4. **Decoding**: Time to extract and process MIDI commands

### Optimization Strategies

- Use UDP for low latency (no retransmission delays)
- Minimize packet size to reduce transmission time
- Implement jitter buffer for smooth playback
- Use 5GHz WiFi to reduce interference
- Keep network hops to minimum

## Implementation Notes

### Android Server

- Listens on ports 5004 (data) and 5005 (control)
- Generates unique SSRC on startup
- Accepts invitation requests from clients
- Sends RTP-MIDI packets with incremental sequence numbers
- Responds to synchronization requests

### macOS Client

- Initiates connection by sending invitation
- Receives RTP-MIDI packets and parses MIDI commands
- Forwards MIDI commands to CoreMIDI virtual device
- Sends periodic synchronization requests
- Handles session termination gracefully

## MIDI Command Encoding

MIDI commands within RTP-MIDI packets are encoded using the standard MIDI format:

### Channel Voice Messages

| Command | Status | Data Bytes | Example |
|---------|--------|------------|---------|
| Note Off | 0x80-0x8F | 2 | 0x80 0x3C 0x40 |
| Note On | 0x90-0x9F | 2 | 0x90 0x3C 0x7F |
| Aftertouch | 0xA0-0xAF | 2 | 0xA0 0x3C 0x50 |
| Control Change | 0xB0-0xBF | 2 | 0xB0 0x07 0x64 |
| Program Change | 0xC0-0xCF | 1 | 0xC0 0x05 |
| Channel Pressure | 0xD0-0xDF | 1 | 0xD0 0x60 |
| Pitch Bend | 0xE0-0xEF | 2 | 0xE0 0x00 0x40 |

### System Messages

| Command | Status | Data Bytes |
|---------|--------|------------|
| System Exclusive | 0xF0 | Variable (ends with 0xF7) |
| Time Code | 0xF1 | 1 |
| Song Position | 0xF2 | 2 |
| Song Select | 0xF3 | 1 |
| Tune Request | 0xF6 | 0 |
| Clock | 0xF8 | 0 |
| Start | 0xFA | 0 |
| Continue | 0xFB | 0 |
| Stop | 0xFC | 0 |
| Active Sensing | 0xFE | 0 |
| System Reset | 0xFF | 0 |

## References

- [RFC 6295 - RTP Payload Format for MIDI](https://tools.ietf.org/html/rfc6295)
- [MIDI 1.0 Specification](https://www.midi.org/specifications)
- [AppleMIDI Protocol](https://www.tobias-erichsen.de/software/rtpmidi.html)
