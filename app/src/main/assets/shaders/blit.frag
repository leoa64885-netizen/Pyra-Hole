#version 300 es
precision mediump float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uSceneTexture;
uniform vec3 uBackgroundColor;

void main() {
    vec3 col = texture(uSceneTexture, vUv).rgb;
    vec2 edge = abs(vUv * 2.0 - 1.0);
    float vignetteFade = 1.0 - smoothstep(0.92, 1.0, max(edge.x, edge.y));
    fragColor = vec4(mix(uBackgroundColor, col, vignetteFade), 1.0);
}
