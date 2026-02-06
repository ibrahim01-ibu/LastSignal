# LastSignal AI | Technical Design & Architecture Documentation

This document outlines the four levels of system representation for LastSignal AI, a passive disaster triage and survivor discovery system.

## 1. REQUIREMENTS REPRESENTATIONS

### Problem Statement: The "Silence Gap"
In high-impact disasters (earthquakes, building collapses), rescue operations are reactive. Current technology (SOS apps, GPS tracking) assumes the victim is conscious, active, and connected. However, data shows approximately 30% of victims are unconscious or trapped under debris where cellular signals fail. This is the **Silence Gap**—a period where survivors are invisible to rescuers. LastSignal AI fills this gap by turning "Silence into Data."

### User Stories
*   **As a Victim**: My device must automatically infer my distress from environmental stillness and broadcast my location even if I am unconscious.
*   **As a Rescuer**: I must see a prioritized list of "Silent Distress Signals" on my dashboard as I sweep a disaster zone, allowing me to dig where life probability is highest.
*   **As a Relay Peer**: My device must automatically cache and re-transmit distress beacons from nearby trapped users to extend the network reach beyond the rubble.

### Use Case Narrative: Building Collapse Interaction
1.  **Collapse**: A building collapses; the victim is knocked unconscious.
2.  **Detection**: The victim's phone detects zero movement and total network isolation.
3.  **Broadcasting**: The device transitions to **TRAPPED** state and begins low-power BLE flooding.
4.  **Discovery**: A rescuer walks within 10 meters of the debris. Their phone "sniffs" the beacon.
5.  **Alert**: The Rescuer Dashboard pings and displays the Victim's ID and estimated proximity.

## 2. ARCHITECTURAL & STRUCTURAL REPRESENTATIONS

### C4 Context Diagram
```mermaid
graph TD
    A[Victim Phone] -- BLE Mesh (0xFF) --> B[Peer Relay Phone]
    B -- BLE Mesh (0xFF) --> C[Rescuer Dashboard]
    A -- BLE Mesh (0xFF) --> C
    C -- Internet (Optional) --> D[Central Command Center]
```

### Class Diagram
```mermaid
classDiagram
    class LastSignalEngine {
        +float currentStdDev
        +boolean isTrapped
        +analyzeMovement()
        +triggerDistress()
    }
    class BluetoothMeshService {
        +broadcastPacket()
        +onPacketReceived()
    }
    class DistressEventBus {
        +postDistressSignal()
        +registerListener()
    }
    class DashboardActivity {
        +updateRadarUI()
        +playSonarPing()
    }

    LastSignalEngine --> BluetoothMeshService : uses
    BluetoothMeshService --> DistressEventBus : notifies
    DistressEventBus --> DashboardActivity : updates
```

### Deployment Diagram
*   **Phase 1 (Current)**: Android Edge Deployment. Logic resides within a Foreground Service on consumer smartphones.
*   **Phase 2 (Future)**: Dedicated IoT Node. The same logic ported to low-cost (₹300) ESP32/LoRa nodes installed in high-risk infrastructure.

## 3. BEHAVIORAL & PROCESS REPRESENTATIONS

### Sequence Diagram: From Stillness to Discovery
```mermaid
sequenceDiagram
    participant S as Accelerometer
    participant E as LastSignalEngine
    participant M as MeshService
    participant P as Peer/Relay
    participant D as Dashboard UI

    S->>E: Raw Acceleration Data
    E->>E: Calculate SWSD (StdDev)
    Note over E: If StdDev < 0.05 for 60s
    E->>M: triggerDistress()
    M->>P: BLE Broadcast (0xFF + ID)
    P->>D: Relay Packet
    D->>D: playSonarPing()
    D->>D: Show Victim ID
```

### Activity Diagram: SWSD Logic
```mermaid
graph TD
    Start((Start Sensor Loop)) --> Collect[Collect 100 Samples]
    Collect --> Calc[Calculate Standard Deviation]
    Calc --> Check{StdDev < 0.05?}
    Check -- No --> Reset[Reset Timer]
    Reset --> Collect
    Check -- Yes --> Timer{Time > 60s?}
    Timer -- No --> Collect
    Timer -- Yes --> Trigger[Broadcast 0xFF Beacon]
    Trigger --> Collect
```

## 4. DATA & INTERFACE REPRESENTATIONS

### Data Flow Diagram (DFD)
*   **Level 0**: Hardware Sensors $\rightarrow$ LastSignalEngine (Scoring)
*   **Level 1**: Scored Risk $\rightarrow$ Mesh Protocol (Packetization)
*   **Level 2**: Mesh Packet $\rightarrow$ BLE Radio (Transmission)
*   **Level 3**: Received Bytes $\rightarrow$ Dashboard UI (Visualization)

### Packet Structure (24-byte Binary)
| Byte Offset | Field | Description |
| :--- | :--- | :--- |
| 0 | **Flag** | `0xFF` (Hardcoded Distress Indicator) |
| 1-8 | **DeviceID** | Unique 8-byte Hardware/Mesh ID |
| 9 | **RiskScore** | Confidence Level (0-100) |
| 10-17 | **LastLat** | IEEE 754 Double (Encoded) |
| 18-23 | **Metadata** | TTL, Battery Status, Timestamp |

## 5. ALGORITHM SPECIFICATION

### Sliding Window Standard Deviation (SWSD)
To distinguish between "Normal Use" and "Disaster Stillness," the system calculates the standard deviation of acceleration magnitude over a rolling 10-second window.

$$\sigma = \sqrt{\frac{1}{N} \sum_{i=1}^{N} (x_i - \mu)^2}$$

Where $x_i$ is the sensor magnitude and $\mu$ is the window mean. A $\sigma < 0.05$ indicates a lack of micro-movements associated with human handling.

### Heuristic Anomaly Detection (HAD)
The final distress state is a weighted sum:
$Risk = (W_m \cdot Stillness) + (W_b \cdot BatteryDrain) + (W_c \cdot PeerLoss)$

*   $W_m$: Motion weight (0.5)
*   $W_b$: Battery hunt weight (0.2)
*   $W_c$: Connectivity loss weight (0.3)

If $Risk > 0.75$, the device enters **TRAPPED** mode.
