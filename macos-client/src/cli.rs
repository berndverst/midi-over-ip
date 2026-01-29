use anyhow::Result;
use tokio::signal;
use tracing::{info, error};

use crate::discovery;
use crate::rtpmidi::AppleMidiClient;

#[cfg(target_os = "macos")]
use crate::coremidi::{VirtualMidiDevice, list_midi_devices};

pub async fn discover_servers(duration: u64) -> Result<()> {
    discovery::discover_servers(duration).await
}

pub async fn connect_to_server(host: &str, port: u16, device_name: &str) -> Result<()> {
    #[cfg(not(target_os = "macos"))]
    {
        anyhow::bail!("Virtual MIDI devices are only supported on macOS");
    }
    
    #[cfg(target_os = "macos")]
    {
        info!("Creating virtual MIDI device...");
        let virtual_device = VirtualMidiDevice::new(device_name)?;
        
        info!("Connecting to MIDI server at {}:{}...", host, port);
        let mut client = AppleMidiClient::connect(host, port, device_name).await?;
        
        info!("Connected! Virtual MIDI device '{}' is now available to DAWs", device_name);
        info!("Press Ctrl+C to disconnect and exit");
        
        // Spawn synchronization task
        let mut sync_client = AppleMidiClient::connect(host, port, device_name).await?;
        tokio::spawn(async move {
            loop {
                tokio::time::sleep(tokio::time::Duration::from_secs(10)).await;
                if let Err(e) = sync_client.send_synchronization().await {
                    error!("Error sending synchronization: {}", e);
                    break;
                }
            }
        });
        
        // Main loop: receive MIDI and forward to virtual device
        let ctrl_c = signal::ctrl_c();
        tokio::pin!(ctrl_c);
        
        loop {
            tokio::select! {
                _ = &mut ctrl_c => {
                    info!("Shutting down...");
                    break;
                }
                result = client.receive_midi_packet() => {
                    match result {
                        Ok(Some(packet)) => {
                            // Forward MIDI commands to virtual device
                            for cmd in packet.payload.commands {
                                if let Err(e) = virtual_device.send_midi(&cmd.data) {
                                    error!("Error sending MIDI to virtual device: {}", e);
                                } else {
                                    info!("Forwarded MIDI command: {} bytes", cmd.data.len());
                                }
                            }
                        }
                        Ok(None) => {
                            // No packet or control packet
                        }
                        Err(e) => {
                            error!("Error receiving MIDI packet: {}", e);
                        }
                    }
                }
            }
        }
        
        client.disconnect().await?;
        
        Ok(())
    }
}

pub fn list_devices() -> Result<()> {
    #[cfg(target_os = "macos")]
    {
        list_midi_devices()
    }
    
    #[cfg(not(target_os = "macos"))]
    {
        info!("MIDI device listing is only supported on macOS");
        Ok(())
    }
}
