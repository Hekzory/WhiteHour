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
    vec4 RoofEye;   // camera position relative to the local outdoor height field, server visibility
    vec4 Trail;     // first footfall relative to the camera, time in strides (-1 when inactive)
    vec4 Stride;    // displacement per step, fraction of a puff lifetime per stride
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

// Two wind speeds keep the rolling banks and thin strands moving relative
// to one another. Each layer returns to its starting cell when Eye.w wraps.
vec2 drift(vec3 point) {
    vec3 p = point * vec3(0.0625, 0.125, 0.0625);
    vec3 wind = vec3(256.0, 0.0, 128.0) * Eye.w;
    float bank = mist(p + wind);
    vec3 folds = 3.0 * p.zyx + 2.0 * wind.zyx + vec3(6, 11, 37);
    folds.y += (bank - 0.5) * 1.8;
    return vec2(bank, mix(bank, mist(folds), 0.36));
}

// Smaller, faster curls inside the bank. Advect them in world space so they
// pass between the trees instead of following the camera. All frequencies
// tile over the same 2048-block wrap as drift().
vec2 billows(vec3 point, vec3 wind, float bank) {
    vec3 stream = point * vec3(0.3125, 0.5625, 0.3125) + 4.0 * wind;
    vec3 seam = vec3(stream.x + stream.z, stream.y, stream.z - stream.x);
    float spiral = mist(seam + vec3(20, 10, 4) + wind);
    vec3 curl = stream + vec3(0.68, 1.25, -0.83) * (spiral - 0.5);
    curl.y += 1.8 * (bank - 0.5);
    float lobe = mist(curl);
    vec3 fringe = seam * 2.0 + vec3(7, 17, 27) + wind;
    float lace = mist(fringe + vec3(-0.75, 2.6, 1.78) * (lobe - 0.5));
    float field = 0.70 * lobe + 0.2 * lace + 0.10 * spiral;
    return vec2(smoothstep(0.32, 0.76, field),
                smoothstep(0.45, 0.74, field + 0.15 * (lace - 0.5)));
}

float lanternDistanceSquared(vec3 point) {
    float nearest = 1e6;
    for (int k = 0; k < int(Trace.z); ++k) {
        vec3 delta = point - Lanterns[k].xyz;
        nearest = min(nearest, dot(delta, delta));
    }
    return nearest / max(1.0, Trace.w * Trace.w);
}

// A footprint is smaller than a march interval. Sample each eddy at the
// closest point on the visible ray so a moving camera never skips a step.
float footfalls(vec3 ray, float limit) {
    float haze = 0.0;
    for (int i = 0; i < 4; ++i) {
        float age = (Trail.w - float(i)) * Stride.w;
        if (age <= 0.0 || age >= 1.0) continue;
        vec3 foot = Trail.xyz + Stride.xyz * float(i);
        vec3 center = foot + vec3(0, 0.09 + 0.59 * age, 0);
        float d = dot(center, ray);
        if (d < 1.0 || d > limit + 0.45) continue;
        float width = 0.23 + 0.56 * age;
        vec3 p = (ray * d - center) / vec3(width, 0.14 + 0.78 * age, width);
        float r2 = dot(p, p);
        if (r2 > 1.6 || (Trace.z > 0.0 && lanternDistanceSquared(foot) <= 1.0)) continue;
        vec3 flow = p + vec3(13.0 * float(i), -2.0 * age, age);
        float curl = mist(flow * 1.6);
        float fringe = mist(flow * 3.2 + vec3(-2, 1, 2) * curl);
        float body = 1.0 - smoothstep(0.10, 1.3, r2 + 0.85 * (curl - 0.5));
        float fade = smoothstep(0.0, 0.10, age) * (1.0 - smoothstep(0.22, 1.0, age));
        fade *= smoothstep(-0.4, 0.25, limit - d) * (1.0 - smoothstep(10.0, 17.0, d));
        haze += body * fade * (0.25 + 0.54 * fringe);
    }
    return min(haze, 0.75);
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
    float nearDensity = smoothstep(0.15, 0.88, (ceiling - Eye.y) / span);
    float entry = mix(3.0, 1.15, nearDensity);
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
    float reach = min(exitDistance - entry, mix(144.0, max(78.0, RoofEye.w * 1.5), nearDensity));
    // All clients integrate the same density at the same sample positions.
    int steps = min(14, int(ceil(reach * 0.60)) + 3);
    float invSteps = 1.0 / float(steps);
    float jitter = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(0.06711, 0.00584))));
    float day = smoothstep(-0.2, 0.35, Light.y);
    float glow = pow(max(0.0, dot(ray.xy, Light.xy)), 5.0) * Light.z;
    float twilight = (1.0 - smoothstep(0.025, 0.30, abs(Light.y))) * Light.z;
    vec3 sun = vec3(Light.x, max(0.24, Light.y), 0.0);
    vec3 wind = vec3(256.0, 0.0, 128.0) * Eye.w;
    vec3 sky = mix(vec3(0.18, 0.27, 0.38), vec3(0.81, 0.90, 0.95), day);
    sky *= 0.83 + 0.17 * Light.z;
    sky += vec3(0.15, 0.11, 0.065) * glow * day;
    vec3 sunlight = vec3(0.51, 0.21, 0.065) * twilight * (0.27 + 0.73 * glow);
    vec3 shadow = vec3(0.08, 0.035, -0.035) * (0.4 + 0.6 * day);
    // At unit density 2% of the scene remains at the server's reference
    // distance. Discount the clear region and half the fade-in on each ray.
    float clearRange = mix(5.0, 2.075, nearDensity);
    float extinction = (0.087 + 0.018 * Light.w * Profile.w) * Profile.z * (45.0 / (RoofEye.w - clearRange));
    vec3 coreLight = sky * vec3(0.27, 0.42, 0.55) + vec3(0.04, 0.04, 0.03);
    vec3 curlLight = vec3(0.44, 0.40, 0.32) + 0.38 * sky + 0.91 * sunlight;

    // Very shallow rays can enter the layer hundreds of blocks away. Fade
    // subpixel detail before distant crests turn into a flickering horizon.
    float detail = 1.0 - smoothstep(82.0, 265.0, entry);
    float transmission = 1.0;
    vec3 scattering = vec3(0.0);
    float previous = entry;
    bool indoors = Trace.y > 0.5;
    // Below the crest, use eight fixed intervals for the first 12.6 blocks.
    // A wall behind a nearby curl must not change its sample positions.
    int count = nearDensity > 0.0 ? 16 : steps;
    float offset = 0.5 + (jitter - 0.5) * mix(0.2, 0.04, nearDensity);
    for (int i = 0; i < count && previous < entry + reach; ++i) {
        float s = float(i + 1);
        float u = min(1.0, s * invSteps);
        float regular = reach * u * (0.32 + 0.68 * u);
        float inner = s + 1.0;
        float outer = s - 8.0;
        float closeStep = s < 8.0 ? inner * (0.52 + 0.074 * inner)
                : 12.6 + outer * (2.1 + 1.85 * outer);
        float next = entry + mix(regular, min(reach, closeStep), nearDensity);
        float distanceAlongRay = mix(previous, next, offset + (i == 0 ? 0.03 * nearDensity : 0.0));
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
        float ward = 1.0;
        float warmth = 0.0;
        if (Trace.z > 0.0) {
            float lightDistance = lanternDistanceSquared(relative);
            ward = smoothstep(0.67, 1.45, lightDistance);
            // Protected air contributes no scattering, including near curls.
            if (ward == 0.0) {
                previous = next;
                continue;
            }
            warmth = 1.0 - smoothstep(0.9, 2.5, lightDistance);
        }
        vec3 world = Eye.xyz + relative;
        vec2 layers = drift(world);
        float n = mix(0.5, smoothstep(0.18, 0.82, layers.y), detail);
        float below = (ceiling - world.y) / span;
        float crest = 1.0 - smoothstep(0.13, 1.02, below);
        // Keep the safe altitude crisp while letting gaps open between summits.
        float level = smoothstep(0.0, 0.78, below + (n - 0.54) * 0.76);
        level *= smoothstep(0.0, 0.09, below);
        float density = level * (0.32 + 1.36 * n) * ward;
        float nearAir = smoothstep(max(entry, 3.0), max(entry, 3.0) + 4.0, distanceAlongRay);
        float localCurl = nearDensity * (1.0 - smoothstep(8.0, 15.0, distanceAlongRay));
        float highlight = 0.0;
        if (localCurl > 0.0) {
            vec2 plume = billows(world, wind, layers.y);
            float veil = smoothstep(1.15, 3.0, distanceAlongRay);
            nearAir = mix(nearAir, veil * (0.12 + 2.0 * plume.x), localCurl);
            highlight = plume.y;
        }
        float opacity = 1.0 - exp(-extinction * density * nearAir * (next - previous));

        // Quality affects scattered light only, never transmission.
        // Fine strands follow that light without repeating the detail octaves.
        float relief = 0.0;
        if (Trace.x > 0.5 && crest > 0.0 && localCurl < 1.0) {
            float towardSun = mist((world + sun * 5.0) * vec3(0.0625, 0.125, 0.0625) + wind);
            relief = detail * clamp(layers.x - towardSun, -0.42, 0.42);
        }
        float rim = crest * (0.56 + 0.44 * n + 1.3 * relief);
        vec3 shade = sky * (0.63 + 0.27 * n + 0.34 * rim);
        if (Trace.x > 1.5 && localCurl < 1.0) {
            float strands = mist(world * vec3(0.4375, 0.875, 0.4375) + 5.0 * wind);
            shade += sky * (0.09 * detail * (strands - 0.5));
        }
        shade -= shadow * (1.0 - rim);
        shade += sunlight * (0.17 + 1.12 * rim);
        shade = mix(shade, coreLight + curlLight * highlight, localCurl);
        shade += vec3(0.26, 0.13, 0.025) * warmth;
        scattering += transmission * opacity * shade;
        transmission *= 1.0 - opacity;
        previous = next;
        if (transmission < 0.004) break;
    }
    if (Trail.w >= 0.0) {
        float haze = footfalls(ray, exitDistance) * Profile.z;
        scattering = mix(scattering, coreLight + curlLight, haze);
        transmission *= 1.0 - haze;
    }
    fog = vec4(scattering, 1.0 - transmission);
}
