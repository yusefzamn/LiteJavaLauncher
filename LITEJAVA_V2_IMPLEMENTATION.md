# LiteJava Launcher V2 — implementation foundation

This branch evolves the existing launcher without replacing the known-good runtime paths prematurely.

## Implemented foundations

- `InstanceManager` creates independent profile roots under `LiteJavaLauncher/instances/<id>/`.
- Each profile owns its mutable Minecraft data: mods, resource packs, shaders, configs, saves, logs, screenshots, and crash reports.
- Profile metadata is stored in `instance.json`; IDs and canonical paths are validated.
- Profiles can be deep-cloned, including worlds, mods, and configuration.
- The profile manager supports metadata editing (display name, Minecraft version, loader, and RAM target), ZIP export/import, cloning, and confirmed deletion; the final remaining profile is protected.
- A V2 quick-navigation row opens Home, Profiles, Content Hub, and Settings destinations.
- Launcher activity logs are mirrored into the active profile's `.minecraft/logs/launcher.log`; log export and crash reports now include that profile's Minecraft `latest.log` and newest crash report where available.
- The Content Hub lists, imports, and removes profile-scoped Fabric mods, resource packs, shader packs, and Minecraft worlds.
- ZIP imports validate archive paths and duplicates, limit expanded size, stage world extraction, and avoid following symbolic links during recursive cleanup.
- `ProfileArchiveManager` streams a profile to/from ZIP without loading the archive into memory.
- Archive import uses a staging directory, validates metadata and path containment, rejects traversal and duplicate paths, and enforces entry and expanded-size limits.
- Archives contain only the selected profile; shared libraries, assets, and Java runtimes are deliberately excluded.

## Current integration boundary

The current launcher still uses the shared `LiteJavaLauncher/game` directory for downloaded Minecraft versions, libraries, and assets. Per-profile game directories are passed to Minecraft as `game_directory`, while shared assets remain common. Existing LWJGL2/GL4ES and SDL3/LWJGL3 paths must remain intact.

The profile archive engine is implemented as a core utility; the profile manager now provides ZIP export/import actions, profile naming on restore, and user-facing error messages. Safe deletion protects the last remaining profile and rejects symbolic links. Profile metadata editing is implemented for profile name, Minecraft version, loader, and RAM target. These values are stored in instance.json and travel with profile ZIP archives. Java runtime selection, Minecraft version, resolution scale, FPS limit, VSync, and graphics preference are now stored under each profile's settings object and are read from the selected profile at launch. RAM remains a top-level profile metadata field. New profiles receive independent defaults (automatic Java, 60% resolution scale, 45 FPS, VSync off, and automatic graphics selection). SharedPreferences are retained only as migration/fallback values.

## Remaining V2 phases

1. Finish the redesigned home and replace the current quick-navigation/legacy long page with dedicated V2 screens.
2. Refresh and audit profile settings across every profile-switch, import, clone, and restore path; profile name/version/loader/RAM and Java/resolution/FPS/VSync/graphics preferences are now profile-scoped.
3. Extend the Content Hub with source browsing/downloads and Minecraft/Fabric/Quilt/Forge compatibility checks; current import is local-file based.
4. Add account management beyond the current offline-name mode.
5. Finish compatibility diagnostics and review profile-scoped log retention/rotation; launcher logs, selected-profile Minecraft logs, and the newest profile crash report are now included in exports.
6. Audit every installer, manager, and runtime path for profile scoping, then perform a full source review and only then build/test the APK.

## Validation policy

Do not trigger an APK build during feature development. Perform one complete build after all V2 phases are implemented. Runtime behavior, including profile isolation and both renderer paths, must then be tested on device.
