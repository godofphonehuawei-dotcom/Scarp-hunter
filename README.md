# SCRAP HUNTER
Android prototype for Roblox Mech vs Kaiju Ragdoll.

## Build APK
Open **Actions → Build SCRAP HUNTER APK → Run workflow** on the main branch. When the run succeeds, download the **SCRAP-HUNTER-APK** artifact.

## Version 0.1.0
- Native Android app shell with START / STOP.
- User-approved Android MediaProjection screen-capture session.
- Foreground notification while capture is active.

## Not implemented yet
- Reliable Kaiju detection and classification.
- Auto-target and calibrated chase movement.
- Auto-attack and skill timing.

Those require live-game testing and calibration against the actual device layout. This prototype does not request Roblox credentials or access private game data. Screen capture requires explicit device-owner permission.
