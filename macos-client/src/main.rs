use anyhow::Result;
use clap::{Parser, Subcommand};
use tracing::{info, Level};
use tracing_subscriber;

mod cli;
mod discovery;
mod rtpmidi;

#[cfg(target_os = "macos")]
mod coremidi;

#[derive(Parser)]
#[command(name = "midi-over-ip-client")]
#[command(about = "macOS client for MIDI over IP", long_about = None)]
struct Cli {
    #[command(subcommand)]
    command: Commands,
}

#[derive(Subcommand)]
enum Commands {
    /// Discover available MIDI servers on the network
    Discover {
        /// Duration to search for servers (in seconds)
        #[arg(short, long, default_value_t = 5)]
        duration: u64,
    },
    /// Connect to a MIDI server and create virtual MIDI device
    Connect {
        /// Server hostname or IP address
        host: String,
        
        /// Server port
        #[arg(short, long, default_value_t = 5004)]
        port: u16,
        
        /// Name for the virtual MIDI device
        #[arg(short, long, default_value = "MIDI over IP")]
        name: String,
    },
    /// List available virtual MIDI devices
    List,
}

#[tokio::main]
async fn main() -> Result<()> {
    // Initialize tracing
    tracing_subscriber::fmt()
        .with_max_level(Level::INFO)
        .init();

    let cli = Cli::parse();

    match cli.command {
        Commands::Discover { duration } => {
            info!("Discovering MIDI servers for {} seconds...", duration);
            cli::discover_servers(duration).await?;
        }
        Commands::Connect { host, port, name } => {
            info!("Connecting to {}:{} as '{}'", host, port, name);
            cli::connect_to_server(&host, port, &name).await?;
        }
        Commands::List => {
            cli::list_devices()?;
        }
    }

    Ok(())
}
