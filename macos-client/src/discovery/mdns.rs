use anyhow::Result;
use mdns_sd::{ServiceDaemon, ServiceEvent};
use std::time::Duration;
use tokio::time::sleep;
use tracing::{info, error};

pub async fn discover_servers(duration_secs: u64) -> Result<()> {
    let mdns = ServiceDaemon::new()?;
    
    // Browse for _apple-midi._udp.local. services
    let service_type = "_apple-midi._udp.local.";
    let receiver = mdns.browse(service_type)?;
    
    info!("Searching for MIDI servers...");
    
    let mut servers_found = Vec::new();
    
    // Listen for events for the specified duration
    let start = std::time::Instant::now();
    
    while start.elapsed().as_secs() < duration_secs {
        // Poll for events with timeout
        if let Ok(event) = tokio::time::timeout(Duration::from_millis(100), async {
            receiver.recv_async().await
        }).await {
            match event {
                Ok(ServiceEvent::ServiceResolved(info)) => {
                    let server_info = ServerInfo {
                        name: info.get_fullname().to_string(),
                        hostname: info.get_hostname().to_string(),
                        addresses: info.get_addresses().iter().map(|a| a.to_string()).collect(),
                        port: info.get_port(),
                    };
                    
                    if !servers_found.iter().any(|s: &ServerInfo| s.name == server_info.name) {
                        info!("Found server: {}", server_info.name);
                        info!("  Hostname: {}", server_info.hostname);
                        info!("  Addresses: {:?}", server_info.addresses);
                        info!("  Port: {}", server_info.port);
                        info!("");
                        
                        servers_found.push(server_info);
                    }
                }
                Ok(ServiceEvent::ServiceRemoved(_, fullname)) => {
                    info!("Server removed: {}", fullname);
                }
                Ok(_) => {}
                Err(e) => {
                    error!("Error receiving mDNS event: {}", e);
                }
            }
        }
        
        sleep(Duration::from_millis(50)).await;
    }
    
    mdns.shutdown()?;
    
    if servers_found.is_empty() {
        info!("No MIDI servers found");
    } else {
        info!("Found {} server(s)", servers_found.len());
    }
    
    Ok(())
}

#[derive(Debug, Clone)]
struct ServerInfo {
    name: String,
    hostname: String,
    addresses: Vec<String>,
    port: u16,
}
