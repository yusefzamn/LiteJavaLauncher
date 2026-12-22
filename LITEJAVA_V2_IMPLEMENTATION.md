# LiteJava Launcher V2 — implementation foundation

This branch starts the V2 work without replacing the currently working launcher screen or changing either graphics/runtime route.

## Included in this phase

- `InstanceManager` creates independent profile roots under `LiteJavaLauncherData/instances/<id>/`.
- Every profile gets its own `.minecraft` directory and mutable data folders: `mods`, `resourcepacks`, `shaderpacks`, `config`, `saves`, `logs`, `screenshots`, and `crash-reports`.
- Profile metadata is stored in `instance.json` (Minecraft version, loader, RAM, profile name).
- IDs are validated and canonical-path containment is checked to prevent traversal outside the instances root.
- Profiles can be deep-cloned, including worlds, mods and configuration; clone metadata receives a new ID and source marker.
- Shared immutable/download data (Java runtimes, libraries, assets) remains outside profile folders to avoid duplicating large files.

## Important integration boundary

This is the storage foundation, **not yet a complete V2 launcher**. The current installer and launch pipeline still use the legacy shared `LiteJavaLauncher/game` directory. Do not claim that existing installs are isolated until the installer, mod manager, logs/crash routing, and `GameActivity/JvmBridge` launch arguments are migrated to a selected profile. That migration is the next phase and must preserve LWJGL2/GL4ES and SDL3/LWJGL3 behavior.

## Planned phases

1. Migrate version installation and launch to the selected profile's game directory.
2. Add profile selection, creation and clone UI.
3. Route mods/resource packs/shaders/worlds and logs through the selected profile.
4. Add compatibility checks and a content hub.
5. Add profile export/import and account/runtime polish.

## Validation

Build and run both a vanilla profile and a Fabric profile after each launch-path migration. Confirm that adding a mod or world to one profile does not change the other profile.
