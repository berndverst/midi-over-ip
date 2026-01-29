use bytes::{Buf, BufMut, BytesMut};
use std::io::{self, Cursor};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum ProtocolError {
    #[error("Invalid RTP version")]
    InvalidVersion,
    
    #[error("Invalid payload type")]
    InvalidPayloadType,
    
    #[error("Packet too short")]
    PacketTooShort,
    
    #[error("IO error: {0}")]
    Io(#[from] io::Error),
}

pub type Result<T> = std::result::Result<T, ProtocolError>;

/// RTP-MIDI packet header
#[derive(Debug, Clone)]
pub struct RtpHeader {
    pub version: u8,
    pub padding: bool,
    pub extension: bool,
    pub csrc_count: u8,
    pub marker: bool,
    pub payload_type: u8,
    pub sequence_number: u16,
    pub timestamp: u32,
    pub ssrc: u32,
}

impl RtpHeader {
    pub fn parse(data: &[u8]) -> Result<Self> {
        if data.len() < 12 {
            return Err(ProtocolError::PacketTooShort);
        }
        
        let mut cursor = Cursor::new(data);
        
        let vpxcc = cursor.get_u8();
        let version = (vpxcc >> 6) & 0x03;
        let padding = (vpxcc & 0x20) != 0;
        let extension = (vpxcc & 0x10) != 0;
        let csrc_count = vpxcc & 0x0F;
        
        if version != 2 {
            return Err(ProtocolError::InvalidVersion);
        }
        
        let mpt = cursor.get_u8();
        let marker = (mpt & 0x80) != 0;
        let payload_type = mpt & 0x7F;
        
        if payload_type != 97 {
            return Err(ProtocolError::InvalidPayloadType);
        }
        
        let sequence_number = cursor.get_u16();
        let timestamp = cursor.get_u32();
        let ssrc = cursor.get_u32();
        
        Ok(RtpHeader {
            version,
            padding,
            extension,
            csrc_count,
            marker,
            payload_type,
            sequence_number,
            timestamp,
            ssrc,
        })
    }
    
    pub fn serialize(&self, buf: &mut BytesMut) {
        let vpxcc = (self.version << 6) 
            | (if self.padding { 0x20 } else { 0 })
            | (if self.extension { 0x10 } else { 0 })
            | self.csrc_count;
        
        let mpt = (if self.marker { 0x80 } else { 0 }) | self.payload_type;
        
        buf.put_u8(vpxcc);
        buf.put_u8(mpt);
        buf.put_u16(self.sequence_number);
        buf.put_u32(self.timestamp);
        buf.put_u32(self.ssrc);
    }
    
    pub const HEADER_SIZE: usize = 12;
}

/// RTP-MIDI payload
#[derive(Debug, Clone)]
pub struct RtpMidiPayload {
    pub commands: Vec<MidiCommand>,
    pub journal: Option<Vec<u8>>,
}

#[derive(Debug, Clone)]
pub struct MidiCommand {
    pub data: Vec<u8>,
    pub delta_time: Option<u32>,
}

impl RtpMidiPayload {
    pub fn parse(data: &[u8]) -> Result<Self> {
        if data.is_empty() {
            return Ok(RtpMidiPayload {
                commands: Vec::new(),
                journal: None,
            });
        }
        
        let mut cursor = Cursor::new(data);
        let flags = cursor.get_u8();
        
        let has_journal = (flags & 0x80) != 0;
        let has_first = (flags & 0x40) != 0;
        let has_p = (flags & 0x20) != 0;
        let len = (flags & 0x0F) as usize;
        
        let mut commands = Vec::new();
        
        // Parse MIDI commands
        let mut offset = 1;
        while offset < data.len() && !has_journal {
            if offset >= data.len() {
                break;
            }
            
            let status = data[offset];
            
            // Determine command length based on status byte
            let cmd_len = if status >= 0xF0 {
                // System messages
                match status {
                    0xF0 => {
                        // SysEx - find end
                        let mut end = offset + 1;
                        while end < data.len() && data[end] != 0xF7 {
                            end += 1;
                        }
                        end - offset + 1
                    }
                    0xF1 | 0xF3 => 2,
                    0xF2 => 3,
                    _ => 1,
                }
            } else if status >= 0x80 {
                // Channel messages
                match status & 0xF0 {
                    0x80 | 0x90 | 0xA0 | 0xB0 | 0xE0 => 3,
                    0xC0 | 0xD0 => 2,
                    _ => 1,
                }
            } else {
                // Running status or data byte
                1
            };
            
            if offset + cmd_len <= data.len() {
                let cmd_data = data[offset..offset + cmd_len].to_vec();
                commands.push(MidiCommand {
                    data: cmd_data,
                    delta_time: None,
                });
                offset += cmd_len;
            } else {
                break;
            }
        }
        
        let journal = if has_journal && offset < data.len() {
            Some(data[offset..].to_vec())
        } else {
            None
        };
        
        Ok(RtpMidiPayload { commands, journal })
    }
    
    pub fn serialize(&self, buf: &mut BytesMut) {
        let has_journal = self.journal.is_some();
        let flags = if has_journal { 0x80 } else { 0x00 };
        
        buf.put_u8(flags);
        
        // Serialize MIDI commands
        for cmd in &self.commands {
            buf.put_slice(&cmd.data);
        }
        
        // Serialize journal if present
        if let Some(journal) = &self.journal {
            buf.put_slice(journal);
        }
    }
}

/// Complete RTP-MIDI packet
#[derive(Debug, Clone)]
pub struct RtpMidiPacket {
    pub header: RtpHeader,
    pub payload: RtpMidiPayload,
}

impl RtpMidiPacket {
    pub fn parse(data: &[u8]) -> Result<Self> {
        let header = RtpHeader::parse(data)?;
        
        let payload_offset = RtpHeader::HEADER_SIZE + (header.csrc_count as usize * 4);
        
        if payload_offset >= data.len() {
            return Ok(RtpMidiPacket {
                header,
                payload: RtpMidiPayload {
                    commands: Vec::new(),
                    journal: None,
                },
            });
        }
        
        let payload = RtpMidiPayload::parse(&data[payload_offset..])?;
        
        Ok(RtpMidiPacket { header, payload })
    }
    
    pub fn serialize(&self) -> BytesMut {
        let mut buf = BytesMut::with_capacity(1500);
        
        self.header.serialize(&mut buf);
        self.payload.serialize(&mut buf);
        
        buf
    }
}
