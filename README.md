# iOSVolume — 0.9.22 Public Beta

Experimental Samsung SystemUI LSPosed module by [s23_hype](https://t.me/s23_hype).

## Features
- Adaptive volume capsule and thin edge rail with spring, wave and particle motion.
- Optional landscape stacked-glass mixer with adjustable position.
- Custom fill, icon, glass tint and glow colors; cyan applies to all volume icons. Optional safer glass rendering mode.
- Optional Ice or Aurora edge glow with adjustable intensity, synchronized with the capsule-to-rail spring.
- Liquid Glass, Live Blur and Frosted materials, adjustable refraction (0–200%), blur radius (0–40 dp), and optional blur behind Liquid Glass.
- System volume and supported Samsung per-app volume controls.
- Modern categorized settings, animated liquid-glass sliders, animated navigation, HSV/HEX color editor, and first-launch public beta confirmation, privacy information and optional Telegram invitation.

## Installation and compatibility
Requires Android 15+ and a compatible LSPosed/libxposed environment. Enable only System UI scope and restart once. Device and firmware support varies; use the stock panel fallback where necessary. Disable the module and restart if unstable. This is a public beta, not a guarantee of compatibility or 120 FPS on every device.

Live screen samples are used in memory for glass effects; the module does not save or transmit frames. Report issues with device model, One UI version and relevant logs or a screen recording without private content.

Based on GlassLayer 1.4.0 by drdisagree (revision bd2e7ceeace2ecf05703bf847901eecbf8b96ff5), GPLv3. AndroidLiquidGlass by Kyant, Apache 2.0. Original licenses retained.

Advanced optical controls: reflection, rim brightness, shadow depth and tint strength (0–200%). Applies to volume lenses; compatibility mode bypasses refraction.

Lock-screen capsule (enabled by default, configurable): uses Samsung's existing volume window and does not sample the lock screen or expose the expanded mixer while locked. Protected or unsupported OEM panels retain the stock fallback.

Lock-screen layout follows the native Samsung window position and policy, with a bounded initialization wait and diagnostic fallback logs.

Expanded capsule stream support: ringtone, alarm, notification and system volumes, alongside media and calls. System ringer and DND policy remain authoritative.

Stability pass: audio readback, capture failure handling, stale callback checks, app-volume gesture validation and configuration fallback. CI checks the settings provider schema and version consistency before compilation.

Optional native expanded-window hook: Samsung's separate VolumePanelExpandWindow is handed to the custom mixer on supported firmware. Unsupported expanded variants and locked/dual-audio panels retain stock behavior. No global interception of dialogs or hardware keys.

Native expansion/dismissal lifecycle guard: stop custom window stabilization during OEM exit; cancel stale callbacks, avoid recursive dismissal in onStop. CI verifies the packaged APK signature and LSPosed metadata.

Settings and onboarding translations: English, Russian, Arabic and Brazilian Portuguese. Android 15 (API 35) minimum; Samsung SystemUI hook compatibility remains firmware-dependent. Keyguard state is authoritative for layout; screen sampling remains blocked while locked or when Samsung reports lock-screen state.

Remote playback capsules: supported Samsung dynamic media rows (including Spotify Connect when exposed as a dynamic stream) use the OEM store for volume adjustments. Fixed-volume routes, unsupported firmware and native expanded remote panels retain Samsung behavior.

0.9.15: validate the committed window position, bound recovery from OEM window displacement, avoid stretching a capsule-sized capture across the mixer, and retry delayed remote volume state/store initialization. Device validation remains required.

0.9.16: optional always-full capsule, percentage in the full capsule, local touch-volume step haptics (respects Android feedback settings), 3/5-second HUD duration options with longer mixer idle time, battery-friendly 33 ms glass capture pacing, and Crystal/Aurora/Minimal appearance presets. Existing settings remain compatible; new options default off. Actual display refresh and power savings depend on device and firmware.

0.9.17: lock-screen native draw is no longer blocked during layout readiness. Delay hiding stock content until native window geometry is usable, repair clipped volume-window offsets while retaining OEM gravity and security policy, and restore the native panel rather than dismissing on an incomplete lock-screen handoff. No lock-screen pixel capture. Firmware testing required.

0.9.18: optional Classic horizontal landscape capsule with rotated portrait spring geometry, upright icons and optical sampling; existing landscape styles retained. Fix preview preference overwrite, always-full demo, mixer backdrop crop reuse, volume readback retry, remote store re-resolution, and incomplete handoff fallback. Device testing remains required.

0.9.19: unified full/compact HUD optics and tint, continuous body refraction and subtle dark rim; smaller portrait and classic-horizontal capsules, translucent optical fill, hold-to-expand with Volume label, hardware press depth response, smoother spring motion, matching material previews. Optional themes and preferences remain intact. Screen sampling remains disabled while locked; shader and firmware validation required.

0.9.20: seven independently optional iOS refinements (compact dimensions, full-body refraction, fluid springs, hold-to-expand, expansion title, hardware press depth, dark rim) under Layout & motion, all off by default. Enable/disable all changes only those flags. The shared thin/full material path remains a bug fix, including when refinements are disabled. Classic horizontal and stacked styles remain selectable. Title placement uses the available space above or below the HUD. Real-device rendering and interaction testing required.

0.9.21: stabilize long-press timeout recovery and strict optional hold behavior, quantized local/remote slider readback, route-change timeout restoration, app mixer transition input gating and gain readback, body refraction capture margin and thin-rail brightness compensation. Existing 47 preferences retained. Requires Samsung device validation.

0.9.22: real-time touch and confirmed audio readback now use a continuous vsync spring rather than jumping the displayed level. More visible directional elastic motion, bounded spring return, fallback second-press detection on confirmed local volume changes, preserved raw landscape preference before installation, and preview consistency. Always Full continues to override shrinking. No settings migration. Device validation required.
