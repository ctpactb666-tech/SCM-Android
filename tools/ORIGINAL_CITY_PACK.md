# Original SCM city videos

The approved originals are 111210 (dawn), 111211 (day), 111215 (sunset), 111216 (night).
The source packet is SCM_Original_City_Videos.zip at the repository root.
It contains silent copies of the original H.264 video streams; the image streams are unchanged.
The build script verifies individual SHA-256 digests before extraction. No substitute is generated.
Code-only debug builds without this archive can use the existing device import UI.
The main release pipeline requires all four exact video files inside the signed APK and decodes each one.
An imported video pack stays in app-private storage on app upgrades. A user can select the approved pack at Settings > Appearance > SCM video backgrounds.
