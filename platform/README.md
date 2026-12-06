# Shared Android platform layer

Scope: surface/lifecycle, controller input, audio, diagnostics and optional driver selection used as source by the four separate apps. No shared game process or cross-package native object ABI. Step 1 implements only the data-free probe and loader adaptation; runtime Android initialization, JNI/session ownership and renderer surface integration remain blocked work. See `docs/BUILD_LOG_ANDROID.md`.
