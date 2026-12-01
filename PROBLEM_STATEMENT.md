# Pendant MCP: problem statement

Cloud AI wearables stream private audio to remote servers, mostly produce passive transcripts instead of taking action, and need monthly subscriptions plus heavy on-body compute that drains batteries.

Build a local-first AI wearable: a thin pendant (ESP32-S3 with camera, microphone, motion sensor, haptic motor and a physical kill-switch) that captures a moment only when tapped, a companion Android app that relays captures and lets the user approve actions, and a Home Hub that runs all AI models on hardware the user owns. The agent should turn speech and snapshots into real actions through MCP tools (calendar events, tasks, notes, expenses and meals) while keeping voice, photos and keys encrypted and never sending them to an AI cloud.

- Tap-to-capture voice and photo snapshots, with a hardware kill-switch and motion (blur) gate
- On-hub speech-to-text, vision, OCR and LLM reasoning with tool calling
- Ask-first approval for calendar, tasks and notes; auto-run for expenses and meals
- Encrypted storage with 24-hour media deletion and a panic wipe
