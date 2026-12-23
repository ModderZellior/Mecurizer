#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
uniform sampler2D InDepthSampler;
uniform sampler2D HistorySampler;

layout(std140) uniform SmoothInfo {
    mat4 Reproject;
    vec4 Jitter;
    vec4 Params;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 fetchHistory(vec2 uv, vec2 size, float motion) {
    if (motion < 0.02) return textureLod(HistorySampler, uv, 0.0).rgb;
    vec2 position = uv * size;
    vec2 center = floor(position - 0.5) + 0.5;
    vec2 f = position - center;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    vec2 w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w12 = w1 + w2;
    vec2 p0 = (center - 1.0) / size;
    vec2 p12 = (center + w2 / w12) / size;
    vec2 p3 = (center + 2.0) / size;
    vec4 sum = vec4(textureLod(HistorySampler, p12, 0.0).rgb, 1.0) * (w12.x * w12.y);
    sum += vec4(textureLod(HistorySampler, vec2(p12.x, p0.y), 0.0).rgb, 1.0) * (w12.x * w0.y);
    sum += vec4(textureLod(HistorySampler, vec2(p0.x, p12.y), 0.0).rgb, 1.0) * (w0.x * w12.y);
    sum += vec4(textureLod(HistorySampler, vec2(p3.x, p12.y), 0.0).rgb, 1.0) * (w3.x * w12.y);
    sum += vec4(textureLod(HistorySampler, vec2(p12.x, p3.y), 0.0).rgb, 1.0) * (w12.x * w3.y);
    return sum.rgb / sum.a;
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    ivec2 last = textureSize(InSampler, 0) - 1;
    vec2 size = vec2(last + 1);
    vec3 color = texelFetch(InSampler, pixel, 0).rgb;
    fragColor = vec4(color, 1.0);
    if (Params.y < 0.5) return;

    vec2 here = texCoord - Jitter.xy;
    float depth = texelFetch(InDepthSampler, pixel, 0).r;
    vec4 previous = Reproject * vec4(here * 2.0 - 1.0, depth * Params.z + Params.w, 1.0);
    if (previous.w <= 0.0) return;
    vec2 moved = previous.xy / previous.w * 0.5 + 0.5 - here;
    vec2 previousUv = texCoord + moved;
    if (any(lessThan(previousUv, vec2(0.0))) || any(greaterThan(previousUv, vec2(1.0)))) return;

    vec3 lo = color;
    vec3 hi = color;
    for (int i = 0; i < 4; i++) {
        ivec2 side = i < 2 ? ivec2(i * 2 - 1, 0) : ivec2(0, i * 2 - 5);
        vec3 near = texelFetch(InSampler, clamp(pixel + side, ivec2(0), last), 0).rgb;
        lo = min(lo, near);
        hi = max(hi, near);
    }
    float motion = length(moved * size);
    vec3 history = clamp(fetchHistory(previousUv, size, motion), lo, hi);
    vec2 offset = Jitter.xy * size;
    float trust = Params.x * 2.5 * (1.0 + 1.5 * min(motion, 1.0)) * exp(-6.0 * dot(offset, offset));
    vec3 blended = mix(history, color, trust);
    fragColor = vec4((floor(blended * 255.0 + 0.5) + 0.25) / 255.0, 1.0);
}
