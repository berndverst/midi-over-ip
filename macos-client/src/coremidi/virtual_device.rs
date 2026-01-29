use anyhow::Result;
use tracing::info;

#[cfg(target_os = "macos")]
use coremidi::{Client, Sources, Destinations, PacketBuffer};

#[cfg(target_os = "macos")]
pub struct VirtualMidiDevice {
    _client: Client,
    source: coremidi::Source,
    destination: coremidi::Destination,
}

#[cfg(target_os = "macos")]
impl VirtualMidiDevice {
    pub fn new(name: &str) -> Result<Self> {
        // Create MIDI client
        let client = Client::new(name)?;
        
        // Create virtual source (output from our app, appears as input to DAW)
        let source = client.virtual_source(name, |_packet_list| {
            // This callback is for when someone sends TO our destination
            // We don't need to handle this for the source
        })?;
        
        // Create virtual destination (input to our app, appears as output from DAW)
        let destination = client.virtual_destination(name, |packet_list| {
            // Handle MIDI data sent TO our virtual destination
            // For now, just log it
            for packet in packet_list.iter() {
                let data = packet.data();
                info!("Received MIDI from DAW: {} bytes", data.len());
            }
        })?;
        
        info!("Created virtual MIDI device: {}", name);
        info!("DAWs should now see '{}' as an available MIDI device", name);
        
        Ok(VirtualMidiDevice {
            _client: client,
            source,
            destination,
        })
    }
    
    pub fn send_midi(&self, data: &[u8]) -> Result<()> {
        // Send MIDI data through the virtual source
        // This will appear as input to any DAW connected to our source
        
        let packet_buf = PacketBuffer::new(0, data);
        self.source.received(&packet_buf)?;
        
        Ok(())
    }
}

#[cfg(not(target_os = "macos"))]
pub struct VirtualMidiDevice;

#[cfg(not(target_os = "macos"))]
impl VirtualMidiDevice {
    pub fn new(_name: &str) -> Result<Self> {
        anyhow::bail!("Virtual MIDI devices are only supported on macOS");
    }
    
    pub fn send_midi(&self, _data: &[u8]) -> Result<()> {
        Ok(())
    }
}

pub fn list_midi_devices() -> Result<()> {
    #[cfg(target_os = "macos")]
    {
        info!("MIDI Sources (Inputs):");
        let sources = Sources {};
        for (i, source) in sources.into_iter().enumerate() {
            if let Ok(display_name) = source.display_name() {
                info!("  {}: {}", i, display_name);
            }
        }
        
        info!("\nMIDI Destinations (Outputs):");
        let destinations = Destinations {};
        for (i, dest) in destinations.into_iter().enumerate() {
            if let Ok(display_name) = dest.display_name() {
                info!("  {}: {}", i, display_name);
            }
        }
    }
    
    #[cfg(not(target_os = "macos"))]
    {
        info!("MIDI device listing is only supported on macOS");
    }
    
    Ok(())
}
