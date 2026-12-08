# JARVIS wake word, standby and battery limits

## What this branch changes

- The Android microphone foreground service remains alive after it detects “Jarvis”. It no longer destroys itself immediately after launching the assistant screen.
- After JARVIS finishes speaking, the Activity sends a resume action to the existing foreground service so the next wake-word cycle can begin without relying on a fresh background microphone-service launch.
- The spoken wake greeting is: “Ich bin hier. Was kann ich für dich tun?”
- The service no longer holds an unbounded partial CPU wake lock. It renews a 90-second partial wake lock for each active on-device recognition cycle and releases it while the user is interacting with JARVIS.

## Important limits

This is an experimental app-level implementation using Android's on-device `SpeechRecognizer`, not a hardware DSP hotword engine. It is not equivalent to the built-in Google Assistant/Samsung system assistant and cannot promise a wake word in every device state.

Android restricts microphone foreground services. The user must open JARVIS, grant microphone permission and explicitly enable the wake-word service while the app is visible. Android shows an ongoing microphone-service notification with a stop action. Do not hide that notification or try to bypass Android's microphone privacy indicators.

A bounded wake lock reduces one avoidable source of battery drain, but does not make continuous listening free. When the display is off, the recognizer may be delayed or stopped by Android, Samsung One UI, thermal management, or battery policies. A 90-second timeout also means a stalled recognition cycle may lose its CPU wake lock; real-device tests must measure reliability and battery use before changing this timeout.

For best-effort operation on a Galaxy phone:

1. Enable the wake-word service from the visible JARVIS app.
2. Allow microphone permission and notifications.
3. In Android Settings → Apps → JARVIS → Battery, select unrestricted/background use if available.
4. Remove JARVIS from Sleeping apps / Deep sleeping apps in Samsung Device Care.
5. Keep the system's German offline speech-recognition model installed and verify on-device recognition is available.
6. Test with the screen on, screen off, locked screen, battery saver on/off, and after several hours. Record missed wake words and battery percentage.

If the device does not report `SpeechRecognizer.isOnDeviceRecognitionAvailable`, JARVIS deliberately refuses to fall back to a cloud microphone service.

## Voice quality

The current Android build still uses the installed Android Text-to-Speech engine with adjusted rate and pitch. It is not yet a dedicated high-quality local German neural JARVIS voice. A separate local TTS model (for example through sherpa-onnx) requires a suitable German voice model, packaging/download strategy, storage budget and device performance test. Do not describe that voice as implemented until it has been integrated and tested.

## Release gate

Do not call this feature “always listening like Siri” or “battery optimized” as a proven result until it passes a real Galaxy S22 Ultra test matrix. The current implementation is a foreground-service prototype with explicit Android-visible microphone access.
