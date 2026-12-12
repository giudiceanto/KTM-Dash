# KTM DashOS 🏍️

### Android Motorcycle Dashboard & OBD2 Launcher

**KTM DashOS** is a personal Android project designed to turn a smartphone into a dedicated digital motorcycle dashboard.

Originally developed for a **2020 KTM 690 Enduro R**, the application combines real-time motorcycle telemetry, Bluetooth OBD2 connectivity, trip tracking, navigation shortcuts, and a motorcycle-oriented user interface.

The goal is to create a practical, customizable alternative to conventional motorcycle dashboards using existing Android hardware.

> **Project status:** Active development - personal project.

## Screenshots

### Digital Dashboard (Demo Mode)

![Dashboard](screenshots/demo2.png)

### Trip Statistics

![Statistics](screenshots/stats.png)

### Service Menu

<p align="center">
  <img src="screenshots/maintenance1.png" width="49%">
</p>

## Features

### 🏍️ Digital Dashboard

A fullscreen, landscape-oriented interface optimized for motorcycle use.

- Digital speedometer (km/h)
- Graphical RPM indicator
- Coolant temperature monitoring
- Battery voltage monitoring
- Intake air temperature
- Throttle position (TPS)
- Gear indicator, where supported
- Bluetooth OBD connection status
- KTM-inspired orange and black interface
- Some telemetry parameters depend on the motorcycle ECU and the availability of compatible OBD data.

### 📡 Bluetooth OBD2 Integration

KTM DashOS is designed to communicate with a compatible Bluetooth OBD2 adapter to retrieve motorcycle telemetry.

The application includes:

- Bluetooth OBD connection management
- Real-time dashboard data display
- Connection status monitoring
- Demo mode for interface testing without an active ECU connection

**Compatibility note:** Standard OBD2 does not guarantee access to every motorcycle parameter. Manufacturer-specific information may require additional protocol support.

### 📊 Trip Computer & Statistics

Two independent trip counters:

- **TRIP 1**
- **TRIP 2**

Trip counters can be selected directly from the dashboard and reset with a three-second long press. On Retro 7, brief haptic ticks mark the hold (subject to Android haptic settings), then the active digits show all segments for 650 ms before displaying zero.

The statistics interface provides information for the latest ride and cumulative usage, including:

- Maximum speed
- Average speed
- Distance traveled
- Ride duration

### 🧭 Android Launcher & Navigation

KTM DashOS also functions as a motorcycle-oriented Android launcher.

Features include:

- Automatic fullscreen dashboard launch when configured as the default launcher
- Customizable application shortcuts
- Drag-and-drop shortcut positioning
- Support for navigation applications such as OsmAnd and Google Maps
- Floating dashboard return button for quick access while using other applications
- Open the service menu by holding the OBD button for two seconds

The interface is intended to minimize unnecessary interactions while riding.

### 🔋 Power Management

The project includes integration with a dedicated power-management companion component for supported Android configurations.

Its design goals include:

- Detecting external USB power connection and disconnection
- Entering a low-power standby state after a configurable delay
- Restoring normal operation when external power returns
- Managing Bluetooth and Wi-Fi states during standby
- Reducing unnecessary background activity

**Important:** Advanced power-management functions may require system privileges, special Android permissions, or device-specific configuration. They are not guaranteed to work on standard Android installations.

Automatic boot from a fully powered-off state is a device/firmware capability and is not provided by the DashOS APK itself.

## Hardware

### Original Development Platform

| Component        | Hardware                      |
| ---------------- | ----------------------------- |
| Motorcycle       | KTM 690 Enduro R (2020)       |
| Smartphone       | Samsung Galaxy S9+ (SM-G965F) |
| Display          | Landscape orientation         |
| ECU connection   | Bluetooth OBD2 adapter        |
| Power source     | Motorcycle USB power supply   |
| Operating system | Android-based system          |

The application was designed around this specific hardware combination. Compatibility with other devices has not yet been fully evaluated.

## Galaxy custom vs Global

Both editions use the same dashboard and OBD engine. The Galaxy edition adds integrations for the Galaxy S9+ KTM custom ROM; Global runs as a regular app on Android 13 or later.

| Feature | Galaxy S9+ custom | Global |
|---|:---:|:---:|
| Bluetooth OBD dashboard, warning lights and adjustable read intervals | ✅ | ✅ |
| Demo mode without an adapter | ✅ | ✅ |
| Trip 1/2, ride statistics and last-ride chart | ✅ | ✅ |
| OBD diagnostics | ✅ | ✅ |
| Classic, Rilievo 3D and Retro 7 themes | ✅ | ✅ |
| Personal themes, Day/Night palettes and optional light sensor | ✅ | ✅ |
| Per-theme font sizes and customizable tachometer tip | ✅ | ✅ |
| Import/export one theme (both palettes and font sizes) | ✅ | ✅ |
| Full backup | ✅ | ✅ |
| Shortcuts to Maps, OsmAnd and other apps | ✅ | ✅ |
| Keep screen on in the foreground during OBD or Demo, even on battery | ✅ | ✅ |
| In-app APK updates and update notice in Maintenance | ✅ Galaxy | ✅ Global |
| Install on standard Android 13+ without a custom ROM | ❌ | ✅ |
| DashOS as Home launcher and start after boot | ✅ | ❌ |
| Bixby app switching and floating return button | ✅ | ❌ |
| OBD in the background while externally powered | ✅ | ❌ |
| KTM Deep Standby and wake on external power | ✅ | ❌ |
| System-wide dimming prevention while charging | ✅ | ❌ |
| Power-on when USB is connected; ROM updates over Wi-Fi/hotspot | ✅ ROM only | ❌ |

The last row refers to the custom ROM, not the APK. Each app edition only offers its own APK updates. The revised 0.4.39 keeps the public version name; if you already have 0.4.39, download the matching APK below and install it over the previous build.

## Installation

> **Custom-ROM APK and Google Play Protect.** The full release APK targets the Galaxy S9+ custom ROM and includes Deep Standby, the Bixby accessibility service and in-app updates. On Android devices with Google services, Play Protect can block installation of this APK. If it blocks the install, the full APK requires a setup where that block does not apply. The author's custom ROM has no Google services, so Play Protect is absent there. The standard Android build is named `0.4.39-global`. When connecting an OBD adapter it uses the ordinary Android Bluetooth permission. In Maintenance → Check for updates it only checks for the Global APK. Android controls whether DashOS can open its installer; installation always requires confirmation. It does not replace your Home app or require root, device admin, accessibility, a modified ROM, or overlay permissions.

The project is primarily intended for personal and experimental use.

For the official build on a compatible configuration:

1. Download the APK from [GitHub Releases](https://github.com/giudiceanto/KTM-Dash/releases).
2. Install it on an Android device.
3. Grant the required Android permissions.
4. Pair a compatible Bluetooth OBD2 adapter.
5. Configure the OBD connection.
6. Optionally select KTM DashOS as the default Android launcher.

Advanced system integration may require additional setup.

## Compatibility

KTM DashOS is developed specifically for the KTM 690 Enduro R MY2020.

Other motorcycles and Android devices may be supported in the future, but compatibility is not guaranteed.

The following features may require motorcycle-specific integration:

- Gear position
- Traction Control status
- ABS status
- Manufacturer-specific ECU telemetry

The dashboard should not be assumed to provide these values unless the corresponding data sources have been verified.

## Build from source

See [BUILDING.md](BUILDING.md) for SDK requirements, build and test commands, and instructions for forks. The public source tracks app version 0.4.39. The default build creates a separate **KTM DashOS Dev** APK without needing the original ROM or release signing key.

## Project Scope

This repository is dedicated to the **KTM DashOS Android application**.

It does not include:

- A complete Android Custom ROM
- Android firmware images
- Bootloader modifications
- Device-specific kernel patches
- Proprietary Samsung firmware components

Any operating-system modifications used on the original development device are separate from the application.



## Safety Disclaimer

**KTM DashOS is an independent experimental project and is not an officially certified motorcycle instrument cluster.**

The application is provided for informational, educational, and personal use.

- Telemetry values may be inaccurate, delayed, or unavailable.
- Bluetooth connectivity may be interrupted.
- The application must not be relied upon as the sole source of critical riding information.
- Always retain and use the motorcycle's original safety-critical instrumentation and warning systems.
- Do not interact with the touchscreen while riding.
- Installation, configuration, and use are entirely at the user's own risk.

KTM DashOS is not intended to modify ECU calibration, disable safety systems, or control ABS or traction control.

## Trademark Notice

KTM and associated trademarks are the property of their respective owners.

This is an independent enthusiast project and is **not affiliated with, endorsed by, or sponsored by KTM AG**.

Android and other referenced product names are trademarks of their respective owners.

## License

The app source code is released under the [MIT License](LICENSE). The bundled DSEG7 font by keshikan is licensed separately under SIL Open Font License 1.1.

---

**KTM DashOS - Built for the ride.** 🏍️

## Dashboard themes

Choose **Manutenzione → Tema cruscotto**. **Classico** stays available; **Rilievo 3D** has a hooked tachometer, and **Retro 7** has a circular tachometer, seven-segment digits and icon-only app shortcuts. **Personalizza colori** lets you preview, reset, and save a named palette, including an independent speed-digit color. You can still import data-only themes without updating the APK. See [the theme guide](THEMES.md).
