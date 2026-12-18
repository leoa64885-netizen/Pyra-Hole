#version 300 es
precision mediump float;

in float vAlpha;
in float vSeed;

uniform vec3 uPrimaryOrange;
uniform vec3 uSecondaryOrange;
uniform vec3 uHighlightOrange;

out vec4 fragColor;

void main() {
    if (vAlpha <= 0.02) discard;

    vec2 p = gl_PointCoord * 2.0 - 1.0;
    float d2 = dot(p, p);
    if (d2 >= 1.0) discard;

    float glow = exp(-d2 * 4.2) * (1.0 - d2);
    if (glow < 0.02) discard;

    vec3 baseHue = mix(uPrimaryOrange, uSecondaryOrange, fract(vSeed * 3.7));
    vec3 col = mix(baseHue, uHighlightOrange, glow * 0.55);

    float finalAlpha = clamp(glow * vAlpha, 0.0, 0.72);
    fragColor = vec4(col * finalAlpha, finalAlpha);
}
