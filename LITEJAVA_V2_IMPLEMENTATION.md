# LiteJava Launcher V2 — implementation foundation

This branch evolves the existing launcher without replacing the known-good runtime paths prematurely.

## Implemented foundations

- `InstanceManager` creates independent profile roots under `LiteJavaLauncher/instances/<id>/`.
- Each profile owns its mutable Minecraft data: mods, resource packs, shaders, configs, saves, logs, screenshots, and crash reports.
- Profile metadata is stored in `instance.json`; IDs and canonical paths are validated. Profile roots, `.minecraft`, content directories, and metadata files reject symbolic-link redirection, and profile listing skips linked/invalid roots. The launcher data root and `instances` root are checked on access, and restored metadata is validated/normalized against the supported Java, RAM, graphics, scale, FPS, loader, and Minecraft-version ranges. An explicitly empty Minecraft version remains empty instead of falling back to a different profile's legacy preference; new profiles inherit the currently selected profile's RAM and version only at creation. Editing the active profile refreshes the selected version and runtime controls immediately, and the top-level and nested Minecraft-version metadata fields remain synchronized.
- Profiles can be deep-cloned, including worlds, mods, and configuration; cloning rejects symbolic links and stays inside the source profile root.
- The profile manager supports metadata editing (display name, Minecraft version, loader, and RAM target), ZIP export/import, cloning, and confirmed deletion; the final remaining profile is protected.
- A V2 quick-navigation row opens Home, Profiles, Content Hub, Cosmetic Library, and Settings destinations.
- Launcher activity logs are routed to the profile they belong to in `.minecraft/logs/launcher.log`; JVM launch diagnostics are mirrored into that same profile log. Launcher and JVM log files rotate with two retained backups, and Clear Logs removes the active profile's backups. Log export and crash reports also include the selected profile's Minecraft `latest.log` and newest crash report where available. Export pins the selected profile at the start and sanitizes shared, process, JVM, and profile logs for tokens, auth codes, passwords, and email addresses.
- A dedicated Cosmetic Library tab stores manually imported PNG skins and capes outside individual profiles, with dimension/size validation, previews, and removal; it remains available alongside Offline player names. The library is a local collection and does not claim to apply cosmetics to vanilla offline game sessions.
- Offline accounts support multiple saved player names, selection, add/delete with validation and confirmation, migration from the former single-name preference, and stable per-player offline UUIDs. Microsoft OAuth is not exposed as a working option until a secure sign-in flow exists.
- The Content Hub lists, imports, and removes profile-scoped mods, resource packs, shader packs, and Minecraft worlds. Local content imports pin the profile and loader captured when the file picker opens, including world import and completion logs. Mod installation is currently enabled only for supported Fabric and Quilt profiles; local mod imports are checked against the matching loader descriptor. It searches Modrinth for version/loader-compatible mods, resource packs, and shaders, resolves required mod dependencies, verifies SHA-512/SHA-1 hashes, validates archive paths and loader descriptors, and installs transactionally into the profile captured during the compatibility search.
- ZIP imports validate archive paths and duplicates, limit expanded size, stage world extraction, and avoid following symbolic links during recursive cleanup. Profile archive export rejects symbolic links, and profile archive/Modrinth staging cleanup deletes link entries without traversing their targets. JVM startup independently revalidates the launcher, shared game, instances, profile, metadata, game directory, and profile log path before passing the profile `game_directory` to Minecraft.
- Official Fabric and Quilt loader flows are available from Home. Quilt uses the Quilt Meta v3 loader list and client profile JSON endpoint; installed Quilt profiles are discovered locally and their parent Minecraft version/libraries are repaired before launch.
- `ProfileArchiveManager` streams a profile to/from ZIP without loading the archive into memory.
- Archive import uses a staging directory, validates metadata and path containment, rejects traversal and duplicate paths, and enforces entry and expanded-size limits.
- Archives contain only the selected profile; shared libraries, assets, and Java runtimes are deliberately excluded.

## Current integration boundary

The current launcher still uses the shared `LiteJavaLauncher/game` directory for downloaded Minecraft versions, libraries, and assets. Per-profile game directories are passed to Minecraft as `game_directory`, while shared assets remain common. Existing LWJGL2/GL4ES and SDL3/LWJGL3 paths must remain intact.

The profile archive engine is implemented as a core utility; the profile manager now provides ZIP export/import actions, profile naming on restore, and user-facing error messages. Safe deletion protects the last remaining profile and rejects symbolic links. Profile metadata editing is implemented for profile name, Minecraft version, loader, and RAM target. These values are stored in instance.json and travel with profile ZIP archives. Java runtime selection, Minecraft version, resolution scale, FPS limit, VSync, and graphics preference are now stored under each profile's settings object and are read from the selected profile at launch. RAM remains a top-level profile metadata field. New profiles receive independent defaults (automatic Java, 60% resolution scale, 45 FPS, VSync off, and automatic graphics selection). SharedPreferences are retained only as migration/fallback values.

## Remaining V2 phases

1. Complete a second visual and interaction pass across the Home, Profiles, Content Hub, Cosmetic Library, and Settings screens.
2. Continue auditing profile settings across every profile-switch, import, clone, and restore path; empty profile versions no longer inherit stale shared preferences, restored profile settings are validated and normalized, and launch snapshots the selected profile's Java, RAM, resolution, version, and Offline identity before asynchronous setup.
3. Add more trusted content sources, broaden compatibility checks, and finish end-to-end download/recovery testing; Modrinth browsing and verified installs plus official Fabric/Quilt install flows are implemented in source. Forge and NeoForge runtime installation remain unsupported and are explicitly blocked from the mod-install/launch flow.
4. Implement secure Microsoft OAuth only as a separate optional feature; current Offline account management is implemented and remains the default.
5. Continue the profile-scoped diagnostics review; launcher/JVM logs are mirrored to the active launch profile with bounded rotation, and all exported log sources are now sanitized and profile-pinned. Device-level crash capture and final export behavior still need end-to-end validation.
6. Continue auditing installer and runtime profile scoping; Fabric/Quilt installations and content imports are pinned to the profile that started them, and profile/content path resolution rejects symbolic-link escapes. Complete a full source review before the single final APK build and device test.

## Validation policy

Do not trigger an APK build during feature development. Perform one complete build after all V2 phases are implemented. Runtime behavior, including profile isolation and both renderer paths, must then be tested on device.
