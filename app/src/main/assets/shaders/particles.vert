#version 300 es
precision highp float;

// Static VBO particle attributes (explicit locations eliminate per-frame attrib setup)
layout(location = 0) in float aOrbitRadius;
layout(location = 1) in float aInitialAngle;
layout(location = 2) in float aOrbitSpeed;
layout(location = 3) in float aPlaneMix;
layout(location = 4) in float aParticleSeed;
layout(location = 5) in float aVerticalOffset;
layout(location = 6) in float aNormalizedRank;

uniform vec2 uResolution;
uniform vec2 uHoleCenterPx;
uniform float uHoleScale;
uniform float uParticleTime;
uniform float uSpawnClock;
uniform float uActiveRankLimit;
uniform float uDiskTiltRad;
uniform float uDiskRollRad;
uniform float uHorizonRadius;
uniform float uParticleReveal;
uniform float uEnergyIntensity;
uniform float uSizeScale;
uniform float uDetailLevel;

out float vAlpha;
out float vSeed;

mat2 rot2D(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, -s, s, c);
}

void main() {
    float slotActive = 1.0 - smoothstep(uActiveRankLimit - 0.05, uActiveRankLimit + 0.05, aNormalizedRank);
    if (slotActive <= 0.01) {
        vAlpha = 0.0;
        vSeed = aParticleSeed;
        gl_PointSize = 0.0;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    // Smooth lifecycle spawning: particles emerge gently outward, drift inward, and fade softly
    float cycle = fract(aParticleSeed + uSpawnClock * (0.48 + 0.28 * fract(aParticleSeed * 3.7)));
    float spawnFade = smoothstep(0.0, 0.22, cycle) * (1.0 - smoothstep(0.74, 1.0, cycle));

    float angle = aInitialAngle + uParticleTime * aOrbitSpeed;
    float r = aOrbitRadius * (1.10 - 0.24 * cycle);

    vec3 pLocal = vec3(cos(angle) * r, aVerticalOffset, sin(angle) * r);
    if (aPlaneMix > 0.5) {
        mat2 tiltMat = mat2(0.955336, -0.295520, 0.295520, 0.955336); // rot2D(0.30)
        pLocal.yz = tiltMat * pLocal.yz;
    }

    mat2 pitchMat = rot2D(uDiskTiltRad);
    vec3 pView = pLocal;
    pView.yz = pitchMat * pView.yz;

    float camZ = 5.4 - pView.z;
    float invZ = 2.05 / max(camZ, 0.5);
    vec2 rolledPos = pView.xy * invZ;

    mat2 unrollMat = rot2D(-uDiskRollRad);
    vec2 uv = unrollMat * rolledPos;

    float minRes = max(min(uResolution.x, uResolution.y), 1.0);
    vec2 px = uHoleCenterPx + uv * (minRes * 0.5 * max(uHoleScale, 0.25));
    vec2 ndc = (px / uResolution) * 2.0 - 1.0;

    float screenRadius = length(uv);
    float horizonScreenR = 0.365 * max(uHorizonRadius, 0.001);
    float behindHorizon = step(pView.z, 0.0) * (1.0 - smoothstep(horizonScreenR * 0.92, horizonScreenR * 1.12, screenRadius));
    float overCore = 1.0 - smoothstep(horizonScreenR * 0.45, horizonScreenR * 0.96, screenRadius);

    float pulse = 0.58 + 0.42 * sin(uParticleTime * 1.35 + aParticleSeed * 21.0);
    float alpha = uParticleReveal * uEnergyIntensity * pulse * slotActive * spawnFade *
        (1.0 - behindHorizon) * (1.0 - overCore * 0.45) * 0.66;

    vec2 borderFade = 1.0 - smoothstep(0.84, 0.98, abs(ndc));
    alpha *= borderFade.x * borderFade.y;

    if (alpha <= 0.015) {
        vAlpha = 0.0;
        vSeed = aParticleSeed;
        gl_PointSize = 0.0;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    vAlpha = clamp(alpha, 0.0, 0.74);
    vSeed = aParticleSeed;

    float baseSize = mix(3.4, 7.2, fract(aParticleSeed * 7.13)) * uSizeScale *
        clamp(uHoleScale, 0.55, 1.25) * (0.75 + 0.25 * uDetailLevel) * (0.75 + 0.25 * spawnFade);
    gl_PointSize = clamp(baseSize, 2.0, 13.0);
    gl_Position = vec4(ndc, 0.0, 1.0);
}
