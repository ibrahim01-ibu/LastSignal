# LastSignal AI - Agent Guide

This document provides context, architectural insights, and development standards for AI agents working on the LastSignal AI Android codebase.

## 1. Project Overview
**LastSignal AI** is an emergency triage and distress beacon system designed for disaster scenarios (e.g., building collapses). It utilizes a specialized BLE Mesh protocol to broadcast "Silence Signatures" from trapped victims to rescuers.

**Key Technologies:**
- **Language:** Kotlin (JVM Target 1.8)
- **UI Framework:** Programmatic Android Views (No Compose, No XML Layouts)
- **Asynchronous:** Kotlin Coroutines & Flow
- **Networking:** Bluetooth Low Energy (BLE) - Custom Flood Protocol
- **Architecture:** Service-Oriented (MeshForegroundService + LastSignalEngine)
- **Build System:** Gradle (Kotlin DSL)

## 2. Architecture & Directory Structure
The application is a "Lite" version of a previous mesh messenger, stripped down to bare-metal reliability components.

**Root Package:** `com.bitchat.android` (Refactor pending to `com.lastsignal.android`)

| Directory | Purpose |
|-----------|---------|
| `ui/` | **Deleted**: UI is handled directly in `DashboardActivity.kt` |
| `service/` | **Core Service**: `MeshForegroundService` and `LastSignalEngine` (Sensor Logic). |
| `mesh/` | **Mesh Networking**: `BluetoothMeshService`, `PacketRelayManager`, `MessageHandler`. |
| `protocol/` | **Wire Protocol**: `BitchatPacket` (Legacy Name) / `LastSignalPacket`. |
| `crypto/` | **Identity**: Simple peer fingerprinting. |

## 3. Key Components

### Logic Layer
- **LastSignalEngine**: The heart of the system. Monitors Accelerometer for "Absolute Stillness" (StdDev < 0.05). Triggers `0xFF` broadcasts.
- **BluetoothMeshService**: Coordinator for BLE transport.

### Networking
- **Flood Routing**: Optimized for `0xFF` distress beacons. No complex routing tables.
- **PacketProcessor**: Handles incoming bytes, flags 0xFF, delegates to EventBus.

### UI Layer
- **DashboardActivity**: The visualization layer. Draws the Pulse Animation and Victim Radar programmatically.

## 4. Development Standards

### Code Style
- **Kotlin**: Keep it strict and safe.
- **Minimalism**: No external dependencies unless critical.
- **Log Hygiene**: `Log.d` is stripped in Release. Use `Log.i` for Life-Safety events.

### Testing
- **Physical**: Requires 2+ Android Devices to test BLE Mesh.
- **Simulation**: `LastSignalEngine` has a "Demo Mode" (10s trigger).

## 5. Critical Constraints
1.  **Battery**: Must run in background. `PowerManager` integration is vital.
2.  **Safety**: Code must be crash-resilient. `SupervisorJob` is used for all scopes.

## 6. Common Tasks
- **Build Debug APK**: `./gradlew assembleDebug`
- **Clean Build**: `./gradlew clean`
