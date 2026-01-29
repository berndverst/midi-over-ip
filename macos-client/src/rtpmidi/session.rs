use anyhow::{Result, Context};
use bytes::{Buf, BufMut, BytesMut};
use std::io::Cursor;
use std::net::SocketAddr;
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::net::UdpSocket;
use tokio::time::{sleep, Duration};
use tracing::{info, debug, warn, error};

use super::protocol::{RtpMidiPacket, ProtocolError};

const APPLE_MIDI_SIGNATURE: u16 = 0xFFFF;
const CMD_INVITATION: u16 = 0x494E; // "IN"
const CMD_INVITATION_ACCEPTED: u16 = 0x4F4B; // "OK"
const CMD_END_SESSION: u16 = 0x4259; // "BY"
const CMD_SYNCHRONIZATION: u16 = 0x434B; // "CK"

pub struct AppleMidiClient {
    data_socket: UdpSocket,
    control_socket: UdpSocket,
    ssrc: u32,
    client_name: String,
    server_addr: SocketAddr,
    is_connected: bool,
    sequence_number: u16,
}

impl AppleMidiClient {
    pub async fn connect(
        server_host: &str,
        server_port: u16,
        client_name: &str,
    ) -> Result<Self> {
        // Bind to local ports
        let data_socket = UdpSocket::bind("0.0.0.0:0").await
            .context("Failed to bind data socket")?;
        let control_socket = UdpSocket::bind("0.0.0.0:0").await
            .context("Failed to bind control socket")?;
        
        // Generate SSRC
        let ssrc = (SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_secs() as u32) & 0xFFFFFFFF;
        
        let server_addr = format!("{}:{}", server_host, server_port + 1)
            .parse::<SocketAddr>()
            .context("Invalid server address")?;
        
        let mut client = AppleMidiClient {
            data_socket,
            control_socket,
            ssrc,
            client_name: client_name.to_string(),
            server_addr,
            is_connected: false,
            sequence_number: 0,
        };
        
        // Send invitation
        client.send_invitation().await?;
        
        // Wait for invitation accepted
        client.wait_for_invitation_accepted().await?;
        
        client.is_connected = true;
        
        info!("Successfully connected to server");
        
        Ok(client)
    }
    
    async fn send_invitation(&mut self) -> Result<()> {
        let mut buf = BytesMut::with_capacity(128);
        
        buf.put_u16(APPLE_MIDI_SIGNATURE);
        buf.put_u16(CMD_INVITATION);
        buf.put_u32(2); // Protocol version
        buf.put_u32(0); // Initiator token
        buf.put_u32(self.ssrc);
        buf.put_slice(self.client_name.as_bytes());
        buf.put_u8(0); // Null terminator
        
        self.control_socket.send_to(&buf, self.server_addr).await?;
        
        info!("Sent invitation to {}", self.server_addr);
        
        Ok(())
    }
    
    async fn wait_for_invitation_accepted(&mut self) -> Result<()> {
        let mut buf = vec![0u8; 1500];
        
        // Set timeout
        tokio::select! {
            result = self.control_socket.recv_from(&mut buf) => {
                let (len, _addr) = result?;
                self.process_control_packet(&buf[..len])?;
                Ok(())
            }
            _ = sleep(Duration::from_secs(5)) => {
                anyhow::bail!("Timeout waiting for invitation accepted")
            }
        }
    }
    
    fn process_control_packet(&mut self, data: &[u8]) -> Result<()> {
        if data.len() < 4 {
            return Ok(());
        }
        
        let mut cursor = Cursor::new(data);
        
        let signature = cursor.get_u16();
        if signature != APPLE_MIDI_SIGNATURE {
            return Ok(());
        }
        
        let command = cursor.get_u16();
        
        match command {
            CMD_INVITATION_ACCEPTED => {
                info!("Invitation accepted by server");
            }
            CMD_SYNCHRONIZATION => {
                debug!("Received synchronization packet");
                // Could implement timestamp synchronization here
            }
            CMD_END_SESSION => {
                info!("Session ended by server");
                self.is_connected = false;
            }
            _ => {
                debug!("Received unknown command: 0x{:04X}", command);
            }
        }
        
        Ok(())
    }
    
    pub async fn receive_midi_packet(&mut self) -> Result<Option<RtpMidiPacket>> {
        let mut data_buf = vec![0u8; 1500];
        let mut control_buf = vec![0u8; 1500];
        
        tokio::select! {
            result = self.data_socket.recv_from(&mut data_buf) => {
                let (len, _addr) = result?;
                
                match RtpMidiPacket::parse(&data_buf[..len]) {
                    Ok(packet) => Ok(Some(packet)),
                    Err(ProtocolError::InvalidPayloadType) => {
                        // Might be a control packet on data port
                        Ok(None)
                    }
                    Err(e) => {
                        warn!("Error parsing RTP-MIDI packet: {}", e);
                        Ok(None)
                    }
                }
            }
            result = self.control_socket.recv_from(&mut control_buf) => {
                let (len, _addr) = result?;
                self.process_control_packet(&control_buf[..len])?;
                Ok(None)
            }
        }
    }
    
    pub async fn send_midi_data(&mut self, midi_data: &[u8]) -> Result<()> {
        if !self.is_connected {
            anyhow::bail!("Not connected to server");
        }
        
        // Build RTP-MIDI packet
        let mut buf = BytesMut::with_capacity(128);
        
        // RTP header
        buf.put_u8(0x80); // V=2, P=0, X=0, CC=0
        buf.put_u8(0x61); // M=0, PT=97
        buf.put_u16(self.sequence_number);
        buf.put_u32(0); // Timestamp (could be more accurate)
        buf.put_u32(self.ssrc);
        
        // MIDI payload
        buf.put_u8(0x80 | midi_data.len() as u8); // B=1, J=0
        buf.put_slice(midi_data);
        
        self.sequence_number = self.sequence_number.wrapping_add(1);
        
        // Calculate data port (control port - 1)
        let data_port = self.server_addr.port() - 1;
        let data_addr = SocketAddr::new(self.server_addr.ip(), data_port);
        
        self.data_socket.send_to(&buf, data_addr).await?;
        
        Ok(())
    }
    
    pub async fn send_synchronization(&mut self) -> Result<()> {
        let mut buf = BytesMut::with_capacity(36);
        
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_millis() as u64;
        
        buf.put_u16(APPLE_MIDI_SIGNATURE);
        buf.put_u16(CMD_SYNCHRONIZATION);
        buf.put_u32(self.ssrc);
        buf.put_u8(0); // Count
        buf.put_u8(0); // Padding
        buf.put_u16(0); // Padding
        buf.put_u64(now);
        buf.put_u64(0);
        buf.put_u64(0);
        
        self.control_socket.send_to(&buf, self.server_addr).await?;
        
        Ok(())
    }
    
    pub async fn disconnect(&mut self) -> Result<()> {
        if !self.is_connected {
            return Ok(());
        }
        
        let mut buf = BytesMut::with_capacity(16);
        
        buf.put_u16(APPLE_MIDI_SIGNATURE);
        buf.put_u16(CMD_END_SESSION);
        buf.put_u32(2); // Protocol version
        buf.put_u32(0); // Initiator token
        buf.put_u32(self.ssrc);
        
        self.control_socket.send_to(&buf, self.server_addr).await?;
        self.is_connected = false;
        
        info!("Disconnected from server");
        
        Ok(())
    }
    
    pub fn is_connected(&self) -> bool {
        self.is_connected
    }
}
