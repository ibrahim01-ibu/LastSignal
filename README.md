# LastSignal AI
## Offline Disaster Triage & Survivor Discovery

### Problem Statement (The Silence Gap)
During critical "Golden Hour" rescue operations (earthquakes, building collapses), first responders rely on audible cries for help. This creates a dangerous bias: survivors who can scream are found, while those who are unconscious, hypoxic, or deeply trapped remain silent and undetected until it is too late. This is the **Silence Gap**.

### Core Innovation (Passive Anomaly Detection)
LastSignal AI turns every survivor's smartphone into an automated distress beacon. 
- **Passive Monitoring**: It uses the device's accelerometer to detect "absolute stillness" (indicative of unconsciousness or entrapment) distinguishable from ambient environmental vibrations.
- **Auto-Beacon**: Upon detecting the "Silence Signature" (e.g., no movement for 60 seconds), it automatically broadcasts a high-priority distress signal (`0xFF` payload).
- **No Interaction Required**: Works even if the victim cannot touch their screen.

### Tech Stack (Android, BLE Mesh, Sensor Fusion)
- **Language**: Kotlin (Native Android)
- **Transport**: Custom Bluetooth Low Energy (BLE) Mesh Protocol (Flood Routing / 24-byte Payload)
- **Sensor Fusion**: Linear Acceleration Sensor + Variance Analysis (Standard Deviation thresholding) for silence detection.
- **Architecture**: Zero-dependency, offline-first mesh. No internet or SIM card required.

### How to Demo (The 15-second Silence Test)
1. **Launch**: Open **LastSignal** on two devices.
2. **Victim Simulation**: 
   - Place "Device A" on a stable surface (table/floor).
   - *Wait*. Do not touch it.
   - Watch the Green "MONITORING" pulse.
3. **The Trigger**: 
   - After 15 seconds (Demo Mode), the screen will flash **Vibrant Orange** ("TRAPPED").
   - It is now broadcasting the Distress Beacon.
4. **Rescue Radar**:
   - Look at "Device B" (The Rescuer).
   - The **Victim Radar** at the bottom will light up with "🚨 DEVICE: [ID]".
   - A sonar ping will sound, guiding the rescuer to the silent victim.
