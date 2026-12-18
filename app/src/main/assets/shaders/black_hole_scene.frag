#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

// Viewport & layout uniforms
uniform vec2 uResolution;
uniform vec2 uHoleCenterPx;
uniform float uHoleScale;
uniform float uEdgeFeather;

// Time & Animation State
uniform int uVisualState;      // 0=SPLASH, 1=IDLE, 2=ACTIVATION, 3=PROCESSING, 4=COMPLETION, 5=ERROR
uniform float uSplashProgress; // 0..1

// Adaptive Quality Detail (0.35=LITE, 0.70=BALANCED, 1.0=HIGH)
uniform float uDetailLevel;

// EventHorizonRenderer Uniforms
uniform float uHorizonRadius;
uniform float uPhotonRingIntensity;
uniform float uRimLightAngle;

// AccretionDiskRenderer Uniforms
uniform float uMainDiskPhase;
uniform float uSecondaryOrbitPhase;
uniform float uTurbulencePhase;
uniform float uDiskTiltRad;
uniform float uDiskRollRad;
uniform float uDopplerStrength;
uniform float uDiskIntensity;

// GravitationalLensingRenderer Uniforms
uniform float uLensingStrength;
uniform float uHaloIntensity;
uniform float uWavePhase;
uniform float uWaveStrength;

// LightingController Uniforms
uniform vec3 uPrimaryOrange;     // #FF6A00
uniform vec3 uSecondaryOrange;   // #FF8C32
uniform vec3 uHighlightOrange;   // #FFB36B
uniform vec3 uBackgroundColor;   // #090909
uniform float uEnergyIntensity;
uniform float uRingPulse;
uniform float uExtractionSpeed;

const float PI = 3.14159265359;

mat2 rot2D(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, -s, s, c);
}

// Analytical 3D equatorial accretion disk evaluation (zero ray-marching loops, zero texture fetches)
vec4 evalAnalyticalDisk(vec3 hitPos, float rs, float diskReveal) {
    float r = length(hitPos.xz);
    float rInner = rs * 1.18;
    float rOuter = rs * 3.85;

    if (r <= rInner * 0.94 || r >= rOuter) {
        return vec4(0.0);
    }

    float normR = clamp((r - rInner) / (rOuter - rInner), 0.0, 1.0);
    float innerFade = smoothstep(rInner * 0.94, rInner * 1.24, r);
    float invR = 1.0 - normR;
    float outerFade = invR * invR * (1.0 - 0.15 * normR);

    float angle = atan(hitPos.z, hitPos.x);
    float shear = angle - uMainDiskPhase * (1.15 / max(r / rs, 1.05));

    // Smooth silky orbital waves (2 harmonics — clean, organic, zero noisy speckles)
    float swirlA = 0.5 + 0.5 * sin(shear * 2.0 + log(max(r / rs, 1.0)) * 3.8 - uTurbulencePhase * 0.65);
    float swirlB = (uDetailLevel > 0.50)
        ? (0.5 + 0.5 * cos(shear * 3.0 - r * (6.5 / rs) + uTurbulencePhase * 0.42))
        : 0.5;
    float filament = mix(0.68, 1.18 + 0.10 * uExtractionSpeed, swirlA * 0.62 + swirlB * 0.38);

    // Subtle relativistic Doppler brightness shift toward approaching limb
    vec2 tangent = normalize(vec2(-hitPos.z, hitPos.x) + vec2(1e-5));
    float dopplerTerm = clamp(dot(tangent, vec2(-0.86, -0.42)), -1.0, 1.0);
    float doppler = 1.0 + uDopplerStrength * dopplerTerm * (1.0 - normR * 0.5);

    // Radial energy ripple surging outward across the accretion ring with active extraction speed
    float ringRipple = 1.0 + (0.28 * uExtractionSpeed) * sin(normR * 7.5 - uTurbulencePhase * 1.65);

    float coreProfile = exp(-normR * 3.6) * 0.95 + exp(-normR * 1.65) * 0.36;
    float energy = innerFade * outerFade * filament * doppler * ringRipple * coreProfile * uDiskIntensity * diskReveal;

    vec3 deepAmber = vec3(0.28, 0.07, 0.01);
    vec3 diskCol = mix(deepAmber, uPrimaryOrange, smoothstep(0.03, 0.32, energy));
    diskCol = mix(diskCol, uSecondaryOrange, smoothstep(0.28, 0.72, energy));
    diskCol = mix(diskCol, uHighlightOrange, smoothstep(0.68, 1.35, energy) * 0.72);

    float alpha = clamp(innerFade * outerFade * mix(0.45, 0.95, filament) * (0.62 + coreProfile * 0.35) * diskReveal, 0.0, 0.88);
    return vec4(diskCol * energy, alpha);
}

void main() {
    vec2 pixelPos = vUv * uResolution;
    float minRes = max(min(uResolution.x, uResolution.y), 1.0);
    float pxSize = 2.0 / (minRes * max(uHoleScale, 0.25));

    vec2 uv = (pixelPos - uHoleCenterPx) / (minRes * 0.5 * max(uHoleScale, 0.25));
    float rSq = dot(uv, uv);

    // Early corner skip: outer viewport stays pure #090909 with zero shading work
    if (rSq > 4.2 && uWaveStrength <= 0.001 && uVisualState != 0) {
        fragColor = vec4(uBackgroundColor, 1.0);
        return;
    }

    vec2 screenNorm = abs(vUv * 2.0 - 1.0);
    float edgeMask = 1.0 - smoothstep(1.0 - uEdgeFeather, 1.0, max(screenNorm.x, screenNorm.y));

    float splashCoreDot = 0.0;
    float horizonReveal = 1.0;
    float haloReveal = 1.0;
    float diskReveal = 1.0;

    if (uVisualState == 0) {
        float sp = clamp(uSplashProgress, 0.0, 1.0);
        if (sp < 0.06) {
            fragColor = vec4(uBackgroundColor, 1.0);
            return;
        }
        splashCoreDot = smoothstep(0.06, 0.18, sp) * (1.0 - smoothstep(0.25, 0.42, sp));
        horizonReveal = smoothstep(0.22, 0.44, sp);
        haloReveal = smoothstep(0.32, 0.68, sp);
        diskReveal = smoothstep(0.42, 0.78, sp);
    }

    vec2 rolledUv = rot2D(uDiskRollRad) * uv;
    float dCenter = length(rolledUv);

    // Horizon silhouette radius in UV space (clean circular black sphere)
    float sphereR = 0.365 * max(uHorizonRadius, 0.001) * max(horizonReveal, 0.02);
    float aaWidth = max(pxSize * 1.4, 0.0035);

    // Smooth sub-pixel anti-aliased sphere mask (1.0 inside black sphere, 0.0 outside)
    float sphereMask = (horizonReveal > 0.01)
        ? (1.0 - smoothstep(sphereR - aaWidth, sphereR + aaWidth, dCenter))
        : 0.0;

    vec3 color = uBackgroundColor;

    // Splash ignition ember
    if (splashCoreDot > 0.001) {
        float dotSize = mix(0.016, 0.072, smoothstep(0.06, 0.28, uSplashProgress));
        float r1 = dCenter / dotSize;
        float r2 = dCenter / (dotSize * 2.6);
        float glow = exp(-(r1 * r1));
        float soft = exp(-(r2 * r2)) * 0.45;
        color += mix(uPrimaryOrange, uHighlightOrange, glow) * (glow * 1.45 + soft) * splashCoreDot;
    }

    if (horizonReveal > 0.01) {
        // ---------------------------------------------------------------------
        // B. SOFT ANIMATED ORANGE HALO (diffuse, speed-pulsing breathing atmosphere)
        // ---------------------------------------------------------------------
        float pulseDelta = uRingPulse - 1.0;
        float haloSpread = sphereR * (2.18 + 0.20 * pulseDelta);
        float radialNorm = max(dCenter - sphereR * 0.92, 0.0) / max(haloSpread, 0.1);
        float haloBase = exp(-radialNorm * radialNorm * 2.35);
        float haloWide = exp(-radialNorm * 1.45) * 0.28;

        float theta = atan(rolledUv.y, rolledUv.x);
        float animWaveA = (0.88 - 0.05 * uExtractionSpeed) +
            (0.12 + 0.12 * uExtractionSpeed) * sin(theta * 2.0 - uSecondaryOrbitPhase * 0.75 + dCenter * 3.2);
        float animWaveB = (uDetailLevel > 0.50)
            ? (0.92 + (0.08 + 0.05 * uExtractionSpeed) * cos(theta * 3.0 + uTurbulencePhase * 0.55 - dCenter * 2.4))
            : 1.0;

        float haloEnergy = (haloBase * 0.48 + haloWide) * animWaveA * animWaveB *
            uHaloIntensity * uEnergyIntensity * haloReveal;

        // Soft upper gravitational lensing arc curving gently around the top of the sphere
        float lensR = sphereR * (1.13 + 0.036 * pulseDelta);
        float lensRingDist = abs(dCenter - lensR) / max(sphereR * (0.19 + 0.03 * uExtractionSpeed), 0.02);
        float upperArcWeight = smoothstep(-0.08, 0.55, rolledUv.y / max(sphereR, 0.05));
        float lensHalo = exp(-(lensRingDist * lensRingDist)) * upperArcWeight *
            uLensingStrength * (0.26 + 0.08 * uExtractionSpeed) * uHaloIntensity * haloReveal * (0.65 + 0.35 * uDetailLevel);

        vec3 haloCol = mix(uPrimaryOrange, uSecondaryOrange, clamp(haloBase * 0.85, 0.0, 1.0));
        vec3 bgAtmosphere = color + haloCol * haloEnergy + mix(uPrimaryOrange, uHighlightOrange, 0.35) * lensHalo;

        // ---------------------------------------------------------------------
        // C. SUBTLE ORANGE ACCRETION DISK (analytical 3D tilted orbital plane)
        // ---------------------------------------------------------------------
        float camDist = 5.4;
        float pitch = uDiskTiltRad;
        vec3 camPos = vec3(0.0, sin(pitch) * camDist, cos(pitch) * camDist);
        vec3 forward = normalize(-camPos);
        vec3 right = normalize(cross(forward, vec3(0.0, 1.0, 0.0)));
        vec3 up = normalize(cross(right, forward));
        vec3 rayDir = normalize(forward * 2.05 + right * rolledUv.x + up * rolledUv.y);

        vec4 diskCol = vec4(0.0);
        bool diskInFront = false;

        if (diskReveal > 0.01 && abs(rayDir.y) > 1e-4) {
            float tPlane = -camPos.y / rayDir.y;
            if (tPlane > 0.0) {
                vec3 hitPos = camPos + rayDir * tPlane;
                float worldRs = sphereR * (camDist / 2.05);
                diskCol = evalAnalyticalDisk(hitPos, worldRs, diskReveal);
                diskInFront = (hitPos.z > 0.0);
            }
        }

        // Back half of the disk is occluded behind the black sphere; front half sweeps smoothly across it
        if (!diskInFront && diskCol.a > 0.001) {
            bgAtmosphere += diskCol.rgb * 0.82;
        }

        // ---------------------------------------------------------------------
        // A. CENTRAL BLACK SPHERE (pure #000000 core + subtle 3D dimensional rim)
        // ---------------------------------------------------------------------
        float rimDist = abs(dCenter - sphereR) / max(sphereR * 0.09, aaWidth * 2.2);
        float grazingFactor = smoothstep(sphereR * 0.72, sphereR, dCenter) * sphereMask;
        float cosRim = cos(theta - uRimLightAngle);
        float directionalRim = 0.42 + 0.58 * max(0.0, cosRim);

        // Soft inner obsidian edge shading (kept dim so core remains pure black #000000)
        float innerShadowGlow = grazingFactor * grazingFactor * directionalRim *
            0.14 * uPhotonRingIntensity * (0.65 + 0.35 * uDetailLevel);
        // Very subtle photon horizon edge softening (never a harsh neon outline)
        float softHorizonEdge = exp(-(rimDist * rimDist)) * (0.28 + 0.42 * directionalRim) *
            0.24 * uPhotonRingIntensity;

        vec3 sphereRgb = mix(uPrimaryOrange, uHighlightOrange, 0.30) * innerShadowGlow;
        vec3 composed = mix(bgAtmosphere, sphereRgb, sphereMask);
        composed += mix(uPrimaryOrange, uSecondaryOrange, 0.45) * softHorizonEdge * (1.0 - sphereMask * 0.65);

        // Foreground disk pass cleanly overlaps the lower front of the black sphere
        if (diskInFront && diskCol.a > 0.001) {
            float frontOpacity = diskCol.a * mix(0.88, 0.78, sphereMask);
            composed = mix(composed, composed * 0.35 + diskCol.rgb, clamp(frontOpacity, 0.0, 0.90));
        }

        // Subtle activation/processing gravitational ripple (C1-smooth squared-sine fade + decelerating expansion)
        if (uWaveStrength > 0.001) {
            float clampedWave = clamp(uWavePhase, 0.0, 1.0);
            float easedWave = 1.0 - pow(1.0 - clampedWave, 1.75);
            float waveSin = sin(clampedWave * PI);
            float waveEnv = waveSin * waveSin;
            float waveR = mix(sphereR * 1.02, sphereR * 2.85, easedWave);
            float waveWidth = mix(0.11, 0.21, easedWave);
            float dWave = (dCenter - waveR) / max(sphereR * waveWidth, 0.02);
            float waveGlow = exp(-(dWave * dWave)) * waveEnv * uWaveStrength * (1.0 - sphereMask * 0.90);
            composed += uSecondaryOrange * waveGlow * 0.65;
        }

        color = composed;
    }

    // Gentle shoulder highlight compression + clean outer blend to #090909
    color = color / (vec3(1.0) + color * 0.22);
    color = mix(uBackgroundColor, color, edgeMask);
    fragColor = vec4(clamp(color, vec3(0.0), vec3(1.0)), 1.0);
}
