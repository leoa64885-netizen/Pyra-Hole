# Pyra Hole — Minimalist Lightweight OpenGL ES 3.0 Rendering Architecture

## 1. Pipeline Overview

Pyra Hole renders a minimalist, cinematic black hole—a pure `#000000` central event-horizon sphere, soft animated orange halo (`#FF6A00` / `#FF8C32` / `#FFB36B`), clean analytical 3D tilted accretion disk, and minimal orbital embers—in real time using **OpenGL ES 3.0** and **GLSL ES 3.00** inside a persistent, Choreographer-paced `BlackHoleGLSurfaceView` (`RENDERMODE_WHEN_DIRTY`), with automatic fallback to `BlackHoleSphereCanvas` if OpenGL ES 3.0 is unavailable.

```
MainActivity (Compose UI Window)
 └─ BlackHoleViewport (AndroidView -> BlackHoleGLSurfaceView + Choreographer Frame Pacer)
     └─ BlackHoleRenderer (GLSurfaceView.Renderer, zero per-frame allocations/lookups)
         ├─ BlackHoleAnimationController (lock-free @Volatile delta-time physics)
         ├─ EventHorizonRenderer (clean circular silhouette, subtle grazing rim shading)
         ├─ AccretionDiskRenderer (analytical 3D tilted disk, gentle Keplerian motion)
         ├─ GravitationalLensingRenderer (soft upper lensing curve, diffuse halo, subtle wave)
         ├─ LightingController (cached static palette + energy scaling)
         ├─ EnergyParticleSystem (static VBO, 0-22 minimal embers)
         └─ PostProcessingController (Direct FBO 0 at 100% scale; 1 scaled FBO + blit.frag when <100%)
```

---

## 2. Key GPU, CPU & Bandwidth Optimizations

1. **Zero-Loop Analytical Scene Shader (`black_hole_scene.frag`)**: Eliminates multi-step ray marching, procedural fBm noise loops, and external noise LUT textures in favor of exact 3D plane intersection (`tPlane = -camPos.y / rayDir.y`), sub-pixel anti-aliased sphere masking, and smooth two-harmonic radial gradients modulated by live `uRingPulse` and `uExtractionSpeed` uniforms for speed-driven ring pulsation and radial ripples, with early corner skip (`dot(uv, uv) > 4.2`) returning `#090909` immediately.
2. **Zero Offscreen Passes at Native Resolution (`PostProcessingController.kt`)**: Removes all multi-pass bloom extract, Gaussian blur ping-pong, and composite shaders/FBOs. At `100%` render scale (`BALANCED` & `HIGH`), the renderer draws directly into screen framebuffer `FBO 0`. Only when scaled down (`LITE` at `65%` or `AUTO` gradual step-down) does it use a single `sceneFbo` + lightweight hardware-bilinear `blit.frag` pass with TBDR `glInvalidateFramebuffer`.
3. **Speed-Modulated Minimal Particle System (`EnergyParticleSystem.kt`, `particles.vert`, `particles.frag`)**: Capped at `24` static VBO embers (`0` in LITE, `10` in BALANCED, `22` in HIGH) with vertex-stage occlusion culling and continuous lifecycle spawning (`uSpawnClock` + `uActiveRankLimit` + integrated `uParticleTime`), smoothly scaling particle spawn rate, orbital velocity, and energy ring pulsation with live extraction throughput (`transferSpeedBytesPerSec`) with zero per-frame CPU buffer uploads.
4. **Choreographer Frame Pacing & Lock-Free Physics (`BlackHoleGLSurfaceView.kt`, `AnimationController.kt`)**: Uses `RENDERMODE_WHEN_DIRTY` paced via `Choreographer` and API 30+ `Surface.setFrameRate`. `@Volatile` primitives eliminate per-frame Compose `SnapshotState` lock contention from the GL thread.

---

## 3. Four-Mode Adaptive Quality System

`AdaptiveGraphicsManager` pairs with `AdaptivePerformanceManager` (GL render duration, `Choreographer`, `FrameMetrics`, process CPU %, heap memory, `PowerManager` thermal status, Battery Saver, and `DisplayListener` refresh rate) with `5s` downgrade / `12s` upgrade hysteresis and gradual render-scale step-downs (`100% -> 78% -> tier step`) in `AUTO` mode:

| Mode | Render Scale | Detail Level | Active GPU Particles | Pass Mode | Target FPS |
|---|---|---|---|---|---|
| **Auto** | Dynamic (65%–100%) | Dynamic | Dynamic (0–22) | Direct / Bilinear | 30–60 |
| **Lite** | 65% | 0.35 | 0 | 1 Scaled FBO + Bilinear | 30 |
| **Balanced (Default)** | 100% | 0.70 | 10 | Direct FBO 0 Pass | 60 |
| **High** | 100% | 1.00 | 22 | Direct FBO 0 Pass | 60 |

Rendering and `Choreographer` callbacks pause immediately (`onPause()`) when the app is backgrounded or when viewing non-black-hole screens (`VideoLibraryScreen`, `SettingsScreen`, `SupportScreen`), and resume seamlessly.

---

## 4. Verification Scope

- **Verified in JVM / Gradle Build Environment**: Full Kotlin/Compose compilation, APK packaging (`assembleDebug`), GLSL ES 3.00 shader asset syntax/uniform contracts (`black_hole_scene.frag`, `blit.frag`, `particles.vert`, `particles.frag`), 4-mode `AdaptiveGraphicsManager` profile scaling, `AdaptivePerformanceManager` gradual scale + tier hysteresis transitions, and `BlackHoleAnimationController` physics via `ExampleUnitTest`.
- **Requires Real-Device Verification**: Live GPU driver shader compilation, wall-clock 60 FPS frame-time consistency on physical 60Hz/6GB+ devices, Adreno/Mali GPU counter profiling (e.g., AGI / Perfetto), sustained thermal throttling behavior, and Robolectric tests requiring network access to fetch uncached Android runtime jars.
