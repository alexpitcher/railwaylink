#version 150

// Rolling Stock Studio's own picture effects. Stage 0 keeps only what should glow; stage 1 composes the picture:
// ambient shadow from the depth buffer, a model-railway depth of field, glow and a warm grade.

uniform sampler2D Scene;
uniform sampler2D Depth;
uniform sampler2D Glow;
uniform vec2 Texel;
uniform int Stage;
uniform float Night;
uniform float Perspective;
uniform float DepthPerBlock;
uniform float PixelsPerBlock;
uniform vec4 Axis;

in vec2 uv;
out vec4 colour;

const float GOLDEN = 2.39996323;

bool solid(vec2 at) {
    return texture(Depth, at).r < 0.999999;
}

// Distance from the camera in blocks. The diorama is drawn orthographically, the inside view in perspective.
float distanceAt(vec2 at) {
    float d = texture(Depth, at).r;
    if (Perspective < 0.5) return d / DepthPerBlock;
    return 0.05 * 600.0 / (600.0 - d * (600.0 - 0.05));
}

float ambient() {
    float here = distanceAt(uv);
    float radius = Perspective < 0.5 ? PixelsPerBlock * 0.55 : min(60.0, 0.21 / (here * Texel.y));
    float shade = 0.0;
    for (int i = 0; i < 12; i++) {
        float angle = float(i) * GOLDEN;
        vec2 offset = vec2(cos(angle), sin(angle)) * radius * (0.25 + 0.75 * float(i + 1) / 12.0) * Texel;
        float a = solid(uv + offset) ? here - distanceAt(uv + offset) : -1.0;
        float b = solid(uv - offset) ? here - distanceAt(uv - offset) : -1.0;
        // Both sides together, so a flat surface seen at a slant cancels out and only corners and contact darken.
        float hollow = 0.5 * (a + b);
        shade += smoothstep(0.03, 0.35, hollow) * (1.0 - smoothstep(1.2, 2.6, hollow));
    }
    return shade / 12.0;
}

// Sharp on the train, softening away from the line it stands on.
float blurAt() {
    if (Perspective > 0.5) return 0.0;
    vec2 point = uv / Texel, from = Axis.xy, along = normalize(Axis.zw - Axis.xy);
    vec2 away = point - from;
    float past = max(max(-dot(away, along), dot(away, along) - distance(Axis.xy, Axis.zw)), 0.0);
    float beside = abs(away.x * along.y - away.y * along.x);
    return smoothstep(2.6, 6.5, max(beside, past * 0.8) / PixelsPerBlock);
}

vec3 focused(float blur) {
    vec3 sharp = texture(Scene, uv).rgb;
    if (blur <= 0.0) return sharp;
    vec3 sum = sharp;
    float radius = blur * 9.0 / 1080.0 / Texel.y;
    for (int i = 0; i < 24; i++) {
        float angle = float(i) * GOLDEN;
        sum += texture(Scene, uv + vec2(cos(angle), sin(angle)) * sqrt((float(i) + 0.5) / 24.0) * radius * Texel).rgb;
    }
    return sum / 25.0;
}

// What should shine: only the brightest parts of what the stage drew, never the sky. Inside a lit car nearly
// everything is bright, so only the lamps themselves count there.
vec3 bright(vec2 at) {
    vec3 c = texture(Scene, at).rgb;
    float peak = max(c.r, max(c.g, c.b));
    float dark = Perspective > 0.5 ? 0.0 : Night;
    return solid(at) ? c * smoothstep(mix(0.82, 0.40, dark), mix(1.0, 0.80, dark), peak) : vec3(0.0);
}

vec3 glowAt(float spread) {
    vec3 sum = vec3(0.0);
    float total = 0.0;
    for (int i = 0; i < 48; i++) {
        float angle = float(i) * GOLDEN;
        float reach = sqrt((float(i) + 0.5) / 48.0);
        float weight = exp(-3.0 * reach * reach);
        sum += bright(uv + vec2(cos(angle), sin(angle)) * reach * vec2(Texel.x / Texel.y, 1.0) * spread) * weight;
        total += weight;
    }
    return sum / total;
}

void main() {
    if (Stage == 0) {
        // Blurred here, at a quarter of the size, so the full-size pass only has to read it. A tight halo round each lit
        // window, and a wide soft one over the scene.
        colour = vec4(glowAt(0.008) * 0.8 + glowAt(0.035), 1.0);
        return;
    }
    float blur = blurAt();
    vec3 c = focused(blur);
    if (solid(uv)) c *= 1.0 - mix(0.80, 0.45, Night) * ambient() * (1.0 - 0.7 * blur);
    vec3 halo = texture(Glow, uv).rgb * (Perspective > 0.5 ? 0.18 : mix(0.25, 1.8, Night));
    c = 1.0 - (1.0 - c) * (1.0 - min(halo, vec3(1.0)));

    // Warm light, cool shade, a little more bite.
    float luma = dot(c, vec3(0.299, 0.587, 0.114));
    c *= mix(vec3(0.95, 0.98, 1.07), vec3(1.05, 1.01, 0.94), smoothstep(0.15, 0.85, luma));
    c = mix(vec3(dot(c, vec3(0.299, 0.587, 0.114))), c, 1.10);
    c = mix(c, c * c * (3.0 - 2.0 * c), 0.18);
    vec2 edge = uv - 0.5;
    c *= 1.0 - (Perspective > 0.5 ? 0.22 : 0.30) * smoothstep(0.30, 0.78, length(edge * vec2(1.0, 0.85)));
    // Half a step of noise keeps the sky gradient from banding.
    c += (fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;
    colour = vec4(c, 1.0);
}
