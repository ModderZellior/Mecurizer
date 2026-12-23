#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const float STEEPNESS = 1.4;
const float SHARPNESS = 1.4;
const float SHARPEN_LIMIT = 0.18;

void main() {
    vec2 size = vec2(textureSize(InSampler, 0));
    vec2 texel = 1.0 / size;
    vec2 pos = texCoord * size - 0.5;
    vec2 base = floor(pos);
    vec2 f = clamp((pos - base - 0.5) * STEEPNESS + 0.5, 0.0, 1.0);

    vec3 color = textureLod(InSampler, (base + 0.5 + f) * texel, 0.0).rgb;
    vec3 average = textureLod(InSampler, (base + 1.0) * texel, 0.0).rgb;

    float room = smoothstep(0.2, 0.6, 1.0 - dot(color, vec3(0.299, 0.587, 0.114)));
    float limit = SHARPEN_LIMIT * room;
    color += clamp((color - average) * SHARPNESS, -limit, limit);
    fragColor = vec4(color, 1.0);
}
