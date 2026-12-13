#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneDepth;
uniform sampler2D Noise;
uniform sampler2D Roof;

layout(std140) uniform Volume {
    mat4 ViewRotation;
    vec4 Eye;       // wrapped world position, wind phase
    vec4 Profile;   // ceiling, dense height, wave strength, local exposure
    vec4 Light;     // solar direction XY, rain brightness, disorientation
    vec4 Trace;     // quality, shelter, lantern count and radius
    vec4 RoofEye;   // camera position relative to the local outdoor height field
    vec4 Lanterns[8];
};

layout(location = 0) in vec4 farPoint;
layout(location = 1) in vec4 nearPoint;
layout(location = 0) out vec4 fog;

float mist(vec3 p) {
    vec3 cell = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    vec2 uv = (cell.xz + f.xz + cell.y * vec2(19.0, 41.0) + 0.5) / 128.0;
    vec2 pair = textureLod(Noise, uv, 0.0).rg;
    return mix(pair.x, pair.y, f.y);
}

float drift(vec3 point) {
    vec3 p = point * vec3(0.0625, 0.125, 0.0625);
    vec3 wind = vec3(256.0, 0.0, 128.0) * Eye.w;
    float n = mist(p + wind);
    if (Trace.x > 0.5) n = mix(n, mist(2.0 * p.zyx + wind.zyx + vec3(6, 11, 37)), 0.32);
    if (Trace.x > 1.5) n = mix(n, mist(4.0 * p + 3.0 * wind), 0.17);
    return n;
}

float lanternDistanceSquared(vec3 point) {
    float nearest = 1e6;
    for (int k = 0; k < int(Trace.z); ++k) {
        vec3 delta = point - Lanterns[k].xyz;
        nearest = min(nearest, dot(delta, delta));
    }
    return nearest / max(1.0, Trace.w * Trace.w);
}

void main() {
    float depth = texelFetch(SceneDepth, ivec2(gl_FragCoord.xy), 0).r;
    vec4 view = mix(farPoint, nearPoint, depth);
    vec3 endpoint = transpose(mat3(ViewRotation)) * view.xyz / max(view.w, 1e-6);
    float distanceToScene = length(endpoint);
    vec3 ray = endpoint / max(distanceToScene, 1e-5);

    // Clip the ray against both the scene and the maximum height of the fog.
    // Even a player on a clear plateau can look *down* through the entire bank.
    float ceiling = Profile.x;
    float span = max(1.0, ceiling - Profile.y);
    float entry = 3.0;
    float exitDistance = distanceToScene;
    if (Eye.y >= ceiling) {
        if (ray.y >= 0.0) discard;
        entry = max(entry, (ceiling - Eye.y) / ray.y);
    } else if (ray.y > 0.0) {
        exitDistance = min(exitDistance, (ceiling - Eye.y) / ray.y);
    }
    if (exitDistance <= entry) discard;

    // Below the cloud deck the first metres matter most. Saturate long rays
    // gradually so mountains near the upper boundary still emerge naturally.
    float nearDensity = smoothstep(0.15, 0.88, (ceiling - Eye.y) / span);
    float reach = min(exitDistance - entry, mix(144.0, 78.0, nearDensity));
    int budget = Trace.x < 0.5 ? 7 : (Trace.x < 1.5 ? 14 : 26);
    int steps = min(budget, int(ceil(reach * 0.60)) + 3);
    float invSteps = 1.0 / float(steps);
    float jitter = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(0.06711, 0.00584))));
    float day = smoothstep(-0.2, 0.35, Light.y);
    float glow = pow(max(0.0, dot(ray.xy, Light.xy)), 5.0) * Light.z;
    float twilight = (1.0 - smoothstep(0.025, 0.30, abs(Light.y))) * Light.z;
    vec3 sun = vec3(Light.x, max(0.18, Light.y), 0.0);
    vec3 sky = mix(vec3(0.22, 0.29, 0.39), vec3(0.83, 0.89, 0.94), day);
    sky *= 0.83 + 0.17 * Light.z;
    sky += vec3(0.15, 0.11, 0.065) * glow * day;
    vec3 sunlight = vec3(0.43, 0.145, 0.045) * twilight * (0.25 + 0.75 * glow);

    float transmission = 1.0;
    vec3 scattering = vec3(0.0);
    float previous = entry;
    bool indoors = Trace.y > 0.5;
    for (int i = 0; i < steps; ++i) {
        float u = float(i + 1) * invSteps;
        float next = entry + reach * u * (0.32 + 0.68 * u);
        float distanceAlongRay = mix(previous, next, 0.4 + jitter * 0.2);
        vec3 relative = ray * distanceAlongRay;
        if (indoors) {
            // Until the ray reaches outdoor air it can run the entire length
            // of a tunnel or hall without picking up any scattering.
            vec3 local = RoofEye.xyz + relative;
            ivec2 column = ivec2(floor(local.xz));
            if (any(lessThan(column, ivec2(0))) || any(greaterThanEqual(column, textureSize(Roof, 0)))) break;
            if (local.y < texelFetch(Roof, column, 0).r * 255.0) {
                previous = next;
                continue;
            }
            indoors = false;
        }
        vec3 world = Eye.xyz + relative;
        float n = drift(world);
        float below = (ceiling - world.y) / span;
        float level = smoothstep(0.0, 1.0, below + (n - 0.54) * 0.80);
        level *= smoothstep(0.0, 0.11, below);
        float density = level * (0.43 + 1.14 * n);
        float lightDistance = lanternDistanceSquared(relative);
        density *= smoothstep(0.67, 1.45, lightDistance);
        float warmth = 1.0 - smoothstep(0.9, 2.5, lightDistance);
        float nearAir = smoothstep(entry, entry + 4.0, distanceAlongRay);
        float extinction = (0.087 + 0.018 * Light.w * Profile.w) * Profile.z;
        float opacity = 1.0 - exp(-extinction * density * nearAir * (next - previous));

        // A short second probe towards the sun estimates self-shadowing on
        // the crests. Skip it at the lowest quality and deep inside the bank.
        float crest = 1.0 - smoothstep(0.15, 1.05, below);
        float relief = 0.0;
        if (Trace.x > 0.5 && crest > 0.0) {
            relief = clamp(n - drift(world + 3.5 * sun), -0.5, 0.5);
        }
        vec3 shade = sky * (0.72 + 0.20 * n + (0.18 + 0.61 * relief) * crest);
        shade += sunlight * (0.22 + crest * (0.78 + relief));
        shade += vec3(0.22, 0.105, 0.018) * warmth;
        scattering += transmission * opacity * shade;
        transmission *= 1.0 - opacity;
        previous = next;
        if (transmission < 0.004) break;
    }
    fog = vec4(scattering, 1.0 - transmission);
}
