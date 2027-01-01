#version 330
#extension GL_ARB_separate_shader_objects : require
#ifdef WHITEOUT_WARDS
#extension GL_ARB_texture_gather : require
#extension GL_ARB_gpu_shader5 : require
#endif

#ifdef BLEND_FIELD
uniform sampler2D Density;
uniform sampler2D Previous;
#else
uniform sampler2D Noise;
uniform sampler2D Roof;
uniform sampler2D Currents;
#ifdef BUILD_FIELD
uniform sampler2D Previous;
#else
uniform sampler2D SceneDepth;
uniform sampler2D Density;
uniform sampler2D WardDepth;
#ifndef INTEGRATE_GRID
uniform sampler2D Grid;
uniform sampler2D GlassCells;
#endif
#endif
#endif

layout(std140) uniform Volume {
    mat4 ViewRotation;
    vec4 Eye;       // wrapped world position, active Iris shader pack
    vec4 Profile;   // ceiling, dense height, wave strength, local exposure
    vec4 Light;     // solar direction XY, rain brightness, disorientation
    vec4 Trace;     // quality, shelter, lantern count and radius
    vec4 RoofEye;   // camera position relative to the local outdoor height field, server visibility
    vec4 Trail;     // first footfall relative to the camera, time in strides (-1 when inactive)
    vec4 Stride;    // displacement per step, fraction of a puff lifetime per stride
    vec4 Wind;      // lattice displacement XZ, wave pattern and emitter count
    vec4 Tint;      // forest, coast, vanilla lightning flash, gauge-visible ward count
    vec4 Inlet;     // nearby opening relative to the camera, plume strength
    vec4 Cycle;     // warning, retreat (-1 inactive), residual moisture, inlet angle
    vec4 Sampling;  // grid-to-scene scale in XY, warning wave vector in ZW
    vec4 Home;      // cold faces, 12.8 s droplet cycle, door draft and fall to the floor
    vec4 Windows[24]; // first pane center and orientation, then rectangle size
    vec4 Lanterns[8]; // position, opaque support direction (-1 below, +1 above, 0 neither)
    vec4 WardGain[2]; // one weight per shadow cube
    vec4 Emitters[72]; // position/radius, color/intensity, outward XZ and signal pulse
    vec4 Field;     // eye relative to atlas centre, 0 when off or 1 + prior weight
    vec4 History;   // shift since previous atlas, elapsed ticks
    vec4 Horizon;   // opaque distance, wave weight, dense ray height, crest transition
    vec4 Transport; // wind at integer tick, displacement per tick
    vec4 CoverBox;  // common roof in local XZ, inset for the sampling footprint
    float CoverTop; // zero outside fully clear rooms
    vec4 GlassEye;  // camera in the window map, enabled
    vec4 Dye[16];
};

layout(location = 0) in vec4 farPoint;
layout(location = 1) in vec4 nearPoint;
layout(location = 2) flat in vec3 lens;
layout(location = 0) out vec4 fog;

#ifdef BLEND_FIELD
void main() {
    // Both origins snap to multiples of the voxel size, so reprojection
    // needs just one fetch. Reject newly uncovered cells instead of
    // borrowing density from an adjacent slice or another height.
    ivec2 at = ivec2(gl_FragCoord.xy);
    vec4 now = texelFetch(Density, at, 0);
    fog = now;
    ivec2 tile = at / 80;
    int slice = tile.y * 8 + tile.x;
    ivec3 cell = ivec3(at.x % 80, slice % 32, at.y % 80);
    cell += ivec3(History.xyz * (slice < 32 ? 2.0 : 0.5));
    if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, ivec3(80, 32, 80)))) return;
    int oldSlice = cell.y + (slice < 32 ? 0 : 32);
    ivec2 source = ivec2(oldSlice % 8, oldSlice / 8) * 80 + cell.xz;
    vec4 old = texelFetch(Previous, source, 0);
    vec4 weight = (Field.w - 1.0) * (1.0 - smoothstep(0.055, 0.16, abs(old - now)));
    fog = mix(now, old, weight);
}
#else
// All positions in the uniform block are relative to the unbobbed camera.
// March from the optical centre in that same frame of reference.
vec3 rayOrigin;

float mist(vec3 p) {
    vec3 cell = floor(p);
    // Derive the weight from the same cell. A separate fract can round
    // to the other side of a lattice boundary on a fused multiply-add.
    vec3 f = p - cell;
    f = f * f * (3.0 - 2.0 * f);
    vec2 uv = (cell.xz + f.xz + cell.y * vec2(19.0, 41.0) + 0.5) / 128.0;
    vec2 pair = textureLod(Noise, uv, 0.0).rg;
    return mix(pair.x, pair.y, f.y);
}

// The server fixes the wind and profile for this wave. All spatial octaves
// tile over 2048 blocks and all wind multipliers are whole lattice periods.
vec2 drift(vec3 point, vec3 bankOffset, vec3 wind) {
    vec3 p = point * vec3(0.0625, 0.125, 0.0625);
    float bank = mist(p + bankOffset);
    vec3 folds = 3.0 * p.zyx + 2.0 * wind.zyx + vec3(6, 11, 37);
    folds.y += (bank - 0.5) * 1.8;
    return vec2(bank, mix(bank, mist(folds), 0.36));
}

// Interpolating height across a cliff invents a steep ramp through open air.
// Each march interval then paints a separate bright line on that ramp.
// Evaluate the vertical profile at each real surface before filtering it.
struct Surface {
    vec4 altitude;
    vec4 weight;
    vec4 pool;
    vec4 water;
};

Surface surfaceAt(vec3 local) {
    vec2 p = clamp(local.xz - 0.5, vec2(0), vec2(textureSize(Roof, 0) - 1));
    ivec2 lo = ivec2(p);
    ivec2 hi = min(lo + 1, textureSize(Roof, 0) - 1);
    vec2 f = fract(p);
    vec4 weight = vec4(1.0 - f.x, f.x, 1.0 - f.x, f.x) * vec4(1.0 - f.yy, f.yy);
#ifdef WHITEOUT_WARDS
    // Sample the four texels around their common corner. The roof sampler
    // clamps the outer neighbours. Restore the column order before filtering.
    vec2 at = (vec2(lo) + 1.0) / vec2(textureSize(Roof, 0));
    mat4 columns = mat4(textureGather(Roof, at, 0).wzxy,
                        textureGather(Roof, at, 1).wzxy,
                        textureGather(Roof, at, 2).wzxy,
                        textureGather(Roof, at, 3).wzxy);
#else
    mat4 columns = transpose(mat4(texelFetch(Roof, lo, 0),
                                  texelFetch(Roof, ivec2(hi.x, lo.y), 0),
                                  texelFetch(Roof, ivec2(lo.x, hi.y), 0),
                                  texelFetch(Roof, hi, 0)));
#endif
    vec4 depth = round(columns[2] * 255.0);
    vec4 covered = step(0.5, depth) * (1.0 - step(254.5, depth));
    // Keep the roof exact for rooms and switch to water only below a real deck.
    vec4 roof = columns[0] * 255.0;
    vec4 beneath = covered * step(local.y + 0.9, roof);
    vec4 floorY = mix(columns[1] * 255.0, roof - depth, beneath);
    return Surface(local.y - floorY, weight, columns[3], step(254.5, depth) + beneath);
}

// Round, rising lobes in calm air. Only a windy wave stretches the wisps
// into long sheets. Keep horizontal frequencies on the 2048-block tile.
vec3 streamAt(vec3 point, float windy) {
    vec3 stream = point * mix(vec3(0.25, 0.48, 0.25), vec3(0.1875, 0.70, 0.25), windy);
    // Shear must be spatially constant. Varying it by shelter amplifies
    // block-scale changes by absolute world height and produces stripes.
    stream.xz += stream.y * vec2(0.36, -0.21) * mix(0.30, 1.65, windy);
    return stream;
}

vec2 lobes(vec3 world, vec3 relative, vec3 wind, float bank, float windy, float warmth,
           Surface field, out vec2 upstream) {
    vec4 altitude = field.altitude;
    vec4 drag = clamp(3.0 * field.pool - 1.0, 0.0, 1.0) * (1.0 - smoothstep(0.25, 2.25, abs(altitude)));
    float slow = max(0.90 * warmth, 0.80 * dot(field.weight, drag));
    vec3 stream = world;
    float squeeze = 0.0;
    vec2 deflection = vec2(0);
    // The local texture stores how much terrain obstructs the four
    // wind-relative directions. Bend approaching banks around walls,
    // slow them in a lee eddy and speed them up in a narrow channel.
    vec4 flow = textureLod(Currents, (RoofEye.xz + relative.xz) / vec2(textureSize(Currents, 0)), 0.0);
    if (any(greaterThan(flow, vec4(0)))) {
        vec2 axis = normalize(Sampling.zw);
        vec2 side = vec2(-axis.y, axis.x);
        // Apply the detail filter to the result only. Scaling the
        // displacement itself steers the wind as the viewer moves.
        float influence = dot(field.weight, 1.0 - smoothstep(2.0, 6.0, abs(altitude)));
        float lee = flow.r * influence;
        squeeze = min(flow.b, flow.a) * influence;
        float bend = (flow.b - flow.a) * (0.65 + flow.g) + flow.g * (bank - 0.5) * 2.0;
        deflection = side * influence * bend - axis * influence * flow.g * 0.65;
        stream.xz += influence * (side * bend + axis * (flow.g - 0.6 * flow.r));
        stream.xz += lee * (bank - 0.5) * 2.5 * side;
        slow = max(slow, lee) * (1.0 - squeeze);
    }
    // The curl octave advances by three lattice units per wind unit.
    // Convert that motion to blocks, with slower flow behind obstacles.
    vec2 stepWind = Transport.zw * vec2(mix(12.0, 16.0, windy), 12.0);
    upstream = (stepWind + deflection * length(stepWind)) * (1.0 - 0.78 * slow + 0.5 * squeeze);
    stream = streamAt(stream, windy);
    vec3 seam = vec3(stream.x + stream.z, stream.y, stream.z - stream.x);
    float spiral = mist(seam + vec3(20, 10, 4) + 2.0 * wind);
    vec3 curl = stream + 3.0 * wind + vec3(0.78, 0.95, -0.72) * (spiral - 0.5);
    curl.y += 1.2 * (bank - 0.5);
    float lobe = mist(curl);
    // Blend repeats instead of scaling the clock by height. Fractional wind
    // multipliers would jump when the lattice clock wraps.
    if (slow > 0.0) lobe = mix(lobe, mist(curl - 2.0 * wind), slow);
    if (squeeze > 0.0) lobe = mix(lobe, mist(curl + 2.0 * wind), 0.75 * squeeze);
    return vec2(lobe, spiral);
}

vec3 billows(vec3 world, vec3 wind, float windy, vec2 shape, float fine) {
    float lobe = shape.x;
    float spiral = shape.y;
    // Once a filament is narrower than a sample interval, use the lattice
    // mean. The larger curl keeps the same phase on both sides of the blend.
    float lace = 0.5;
    if (fine > 0.0) {
        vec3 stream = streamAt(world, windy);
        vec3 seam = vec3(stream.x + stream.z, stream.y, stream.z - stream.x);
        vec3 fringe = seam * 2.0 + vec3(7, 17, 27) + 5.0 * wind;
        lace = mix(0.5, mist(fringe + vec3(-0.75, 2.6, 1.78) * (lobe - 0.5)), fine);
    }
    float field = 0.65 * lobe + 0.23 * lace + 0.12 * spiral;
    return vec3(smoothstep(0.32, 0.73, field),
                smoothstep(0.41, 0.71, field + 0.25 * (lace - 0.5)), spiral);
}


// Two 80 x 32 x 80 volumes stored as XZ slices. Filter XZ in hardware,
// then Y explicitly. Clamping inside each slice keeps adjacent rows apart.
vec4 volumeAt(sampler2D atlas, vec3 delta, bool farLevel) {
    vec3 pos = delta * (farLevel ? 0.5 : 2.0) + vec3(39.5, 15.5, 39.5);
    float y = clamp(pos.y, 0.0, 31.0);
    float layer = floor(y) + (farLevel ? 32.0 : 0.0);
    vec2 uv = clamp(pos.xz, vec2(0), vec2(79)) + 0.5;
    vec2 a = vec2(mod(layer, 8.0), floor(layer / 8.0));
    vec2 b = vec2(mod(layer + 1.0, 8.0), floor((layer + 1.0) / 8.0));
    return mix(textureLod(atlas, (uv + a * 80.0) / 640.0, 0.0),
               textureLod(atlas, (uv + b * 80.0) / 640.0, 0.0), fract(y));
}

#ifdef BUILD_FIELD
// Backtrace a parcel through the previous field. Only carry the small
// billows. Large banks, terrain, openings and light have no history.
vec2 advect(vec2 fresh, vec3 delta, vec3 relative, vec2 upstream, Surface ground) {
    if (History.w <= 0.0) return fresh;
    vec3 travel = vec3(upstream.x, 0.0, upstream.y) * History.w;
    vec3 source = delta + History.xyz + travel;
    vec3 extent = max(abs(delta), abs(source));
    float interior = (1.0 - smoothstep(13.0, 19.0, max(extent.x, extent.z)))
            * (1.0 - smoothstep(5.5, 7.5, extent.y));
    if (interior <= 0.0) return fresh;
    // A solid bank or deck must not feed a plume on the other side.
    Surface donor = surfaceAt(RoofEye.xyz + relative + travel);
    float openAir = min(dot(ground.weight, step(vec4(0), ground.altitude)),
                        dot(donor.weight, step(vec4(0), donor.altitude)));
    if (openAir <= 0.0) return fresh;
    vec2 parcel = volumeAt(Previous, source, false).zw;
    // Replenishment from the analytic field controls diffusion and keeps
    // an isolated parcel from persisting through a sudden change in flow.
    float carry = interior * openAir * pow(0.52, History.w);
    return fresh + carry * clamp(parcel - fresh, vec2(-0.085), vec2(0.085));
}

void main() {
    ivec2 tile = ivec2(gl_FragCoord.xy) / 80;
    int index = tile.x + tile.y * 8;
    bool farLevel = index >= 32;
    vec2 xz = gl_FragCoord.xy - vec2(tile) * 80.0 - 40.0;
    vec3 delta = vec3(xz.x, float(index % 32) - 15.5, xz.y) * (farLevel ? 2.0 : 0.5);
    vec3 relative = delta - Field.xyz;
    vec3 world = Eye.xyz + relative;
    vec3 wind = vec3(Transport.x, 0.0, Transport.y);
    float windy = Wind.z == 2.0 ? 1.0 : 0.0;
    vec3 offset = windy > 0.0 ? wind : vec3(Sampling.z, 0.0, Sampling.w) * 4096.0;
    vec2 layers = drift(world, offset, wind);
    vec2 shape = vec2(0.5);
    if (!farLevel) {
        Surface ground = surfaceAt(RoofEye.xyz + relative);
        vec2 upstream;
        shape = lobes(world, relative, wind, layers.y, windy, 0.0, ground, upstream);
        shape = advect(shape, delta, relative, upstream, ground);
    }
    fog = vec4(layers, shape);
}
#else
// The volumes contain just the density components. Depth, light, shelter,
// and the last part of each ray always come from the current view.
vec4 airAt(vec3 world, vec3 p, vec3 bankOffset, vec3 wind, out float local) {
    float weight = smoothstep(0.35, 0.65, (Profile.x - world.y) / max(1.0, Profile.x - Profile.y));
    local = 0.0;
    if (Field.w == 0.0) return vec4(drift(world, bankOffset, wind), 0.5, 0.5);
#if defined(WHITEOUT_WARDS) && WHITEOUT_WARDS == 0
    // Without ward bending, a compiler can fold (Eye + relative) - Eye to relative.
    // Preserve the general path's world-space rounding. Beyond 72 blocks
    // both cascades have zero weight and drift still uses unclamped world.
    p.xz = clamp(world.xz, Eye.xz - 80.0, Eye.xz + 80.0) - Eye.xz;
#endif
    vec3 q = Field.xyz + p;
    float extent = max(abs(p.x), abs(p.z));
    local = (1.0 - smoothstep(14.0, 17.0, extent)) * (1.0 - smoothstep(4.5, 6.0, abs(p.y)));
    if (local >= 1.0) return volumeAt(Density, q, false);
    float coarse = weight * (1.0 - smoothstep(48.0, 72.0, extent)) * (1.0 - smoothstep(20.0, 28.0, abs(p.y)));
    if (coarse <= 0.0 && local == 0.0) return vec4(drift(world, bankOffset, wind), 0.5, 0.5);
    vec4 air = coarse > 0.0 ? volumeAt(Density, q, true) : vec4(0.5);
    if (coarse < 1.0) air.xy = mix(drift(world, bankOffset, wind), air.xy, coarse);
    if (local > 0.0) {
        vec4 closeAir = volumeAt(Density, q, false);
        air.xy = mix(air.xy, closeAir.xy, local);
        air.zw = closeAir.zw;
    }
    return air;
}

// Banks travel in the same direction as the lattice (toward negative wind).
// Tie the leading edge to world space, never to the viewer. River bottoms
// fill first, followed by open roads and finally the higher air.
float arrival(vec3 world, float bank, float below, float water, float ground) {
    float advance = clamp(Profile.z / 0.65, 0.0, 1.0);
    float phase = dot(world.xz, Sampling.zw) + advance * 0.65 + 0.26 * (bank - 0.5);
    float ridge = sin(6.2831853 * phase);
    float high = 1.0 - smoothstep(0.0, 1.12, below);
    float delay = 0.42 + 0.27 * high + 0.18 * ridge + 0.22 * (0.5 - bank);
    delay -= min(0.23, 0.14 * water + 0.11 * ground);
    float front = smoothstep(delay - 0.17, delay + 0.13, advance);
    // Keep some thin haze ahead of the front. Fade the crest before whiteout.
    return mix(0.19, 1.0, front) + 1.55 * front * (1.0 - front);
}

// Only the empty whiteout variant can remove the whole loop.
// Otherwise keep the live count, including overlapping protection zones.
#if defined(WHITEOUT_WARDS) && WHITEOUT_WARDS == 0
#define WARD_COUNT 0
#else
#define WARD_COUNT int(Trace.z)
#endif

// Each tile is one of the six radial faces written by WardShadows.
// Compare the four neighbouring depths before filtering. Blending raw depths
// across a doorway would make the wall partly transparent to light.
float wardVisibility(int index, vec3 d, float distanceToLamp) {
    vec3 a = abs(d);
    vec2 uv;
    int face;
    if (a.x >= max(a.y, a.z)) {
        uv = d.yz / max(a.x, 0.0001);
        face = d.x < 0.0 ? 1 : 0;
    } else if (a.y >= a.z) {
        uv = d.xz / a.y;
        face = d.y < 0.0 ? 3 : 2;
    } else {
        uv = d.xy / a.z;
        face = d.z < 0.0 ? 5 : 4;
    }
    int tile = index * 6 + face;
    ivec2 origin = ivec2(tile % 4, tile / 4) * 16;
    // The first and last texels are shared rays on the cube edges.
    vec2 pixel = clamp((uv + 1.0) * 7.5, 0.0, 15.0);
    vec4 depths = texelFetch(WardDepth, origin + ivec2(pixel), 0) * (1.25 * Trace.w);
    vec4 visible = smoothstep(distanceToLamp - 0.36, distanceToLamp + 0.06, depths);
    vec2 f = fract(pixel);
    vec2 rows = mix(visible.xz, visible.yw, f.x);
    return mix(rows.x, rows.y, f.y);
}

// Widen the transition by the radial extent of a marching interval. From
// above the bank one sample can cross the entire rim of a nearby ward.
vec2 wardField(vec3 point, vec3 ray, float interval, out vec2 radial) {
    float cover = 0.0;
    float rim = 0.0;
    radial = vec2(0);
    float radius = Trace.w;
    for (int k = 0; k < WARD_COUNT; ++k) {
        vec3 delta = point - Lanterns[k].xyz;
        float d2 = dot(delta, delta);
        float limit = 1.25 * radius;
        if (d2 >= limit * limit) continue;
        float d = sqrt(d2);
        // Long march intervals can still overlap the feathered rim at the
        // end of the depth map. Fade that tail before leaving the atlas.
        float visible = wardVisibility(k, delta, d) * (1.0 - smoothstep(1.15 * radius, limit, d));
        // A point source half a block off a square support cuts a sharp pyramid
        // into the mist. Feather only its lit side, widening away from contact.
        // Never open a blocked ray or change the gauge and footstep tests.
        visible *= WardGain[k / 4][k % 4];
        float height = delta.y * Lanterns[k].w;
        if (interval > 0.0 && height > 0.5) {
            float width = clamp(0.68 * (height - 0.5), 0.001, 1.7);
            vec2 penumbra = 1.0 - smoothstep(vec2(height), vec2(height + width), abs(delta.xz));
            visible *= 1.0 - penumbra.x * penumbra.y;
        }
        float spread = interval * abs(dot(delta, ray)) / max(d, 0.01);
        float width = min(0.55 * radius, 0.09 * radius + 0.56 * spread);
        float edge = d - radius;
        float inside = 1.0 - smoothstep(-width, width, edge);
        cover = max(cover, visible * inside);
        float feather = 0.11 * radius + 0.40 * spread;
        float glow = visible * exp(-0.5 * edge * edge / (feather * feather));
        glow *= 0.12 * radius / feather;
        if (glow > rim) {
            rim = glow;
            radial = delta.xz / radius;
        }
    }
    return vec2(cover, rim);
}

// Integrate a compact light lobe around the closest approach to each flame.
// The client traces source-to-eye occlusion. Scene depth clips the remaining
// fringe against posts and doorways, even when the flame itself is visible.
vec3 litMist(vec3 ray, float entry, float limit, vec3 wind, float extinction) {
    vec3 result = vec3(0);
    for (int i = 0; i < int(Wind.w); ++i) {
        vec4 lamp = Emitters[i * 3];
        lamp.xyz -= rayOrigin;
        float t = dot(lamp.xyz, ray);
        float d2;
        if (lamp.w == 2.6) {
            // Closest point on an outward half-ellipsoid. Clip at the
            // actual glass face even if transparent glass wrote no depth.
            vec3 axis = Emitters[i * 3 + 2].xzy;
            float aim = dot(axis, ray);
            float plane = dot(axis, lamp.xyz);
            vec3 center = lamp.xyz + 1.12 * axis;
            vec3 scale = vec3(0.82, 0.68, 0.82) - 0.39 * abs(axis);
            vec3 r = ray * scale;
            float stop = aim < -0.0001 ? min(limit, plane / aim) : limit;
            if (stop <= entry) continue;
            t = clamp(dot(center * scale, r) / dot(r, r), entry, stop);
            vec3 delta = (t * ray - center) * scale;
            d2 = dot(delta, delta);
        } else {
            if (t <= entry || t > limit + 0.65) continue;
            vec3 delta = t * ray - lamp.xyz;
            if (lamp.w < 0.0) delta.y *= 1.85;
            d2 = dot(delta, delta) / (lamp.w * lamp.w);
        }
        if (d2 >= 1.0) continue;
        vec4 color = Emitters[i * 3 + 1];
        vec3 point = Eye.xyz + (rayOrigin + ray * t);
        float smoke = mist(point * vec3(0.3125, 0.71, 0.3125) + 4.0 * wind);
        float falloff = (1.0 - d2) * (1.0 - d2) / (1.0 + 7.0 * d2);
        float depthFade = smoothstep(-0.65, 0.05, limit - t) * smoothstep(0.0, 1.0, t - entry);
        // Negative intensity marks a carried light. Keep a pinpoint of flame
        // inside its halo, so the signal survives a few metres past the body.
        bool carried = color.a < 0.0;
        if (carried) {
            float core = exp(-62.0 * d2);
            float halo = falloff;
            falloff = 0.62 * halo + 1.15 * core;
            vec3 signal = Emitters[i * 3 + 2].xyz;
            if (signal.z > 0.0) {
                // The raised lamp throws a little more light ahead of its holder.
                // Keep both pulses inside its usual, depth-clipped halo.
                vec2 radial = (t * ray.xz - lamp.xz) / lamp.w;
                float forward = smoothstep(-0.2, 0.22, dot(radial - 0.18 * ray.xz, signal.xy));
                // Up close the model is already bright. Widen the glow without
                // washing out the brass frame, saving the hot core for distance.
                float farSignal = smoothstep(5.0, 15.0, t);
                float spread = (0.25 + 0.78 * forward) * halo;
                falloff += signal.z * (mix(0.58, 1.0, farSignal) * spread + 0.7 * farSignal * core * core * core);
            }
        }
        float attenuation = (carried ? 0.46 : 0.67) * extinction;
        float energy = abs(color.a) * falloff * depthFade * exp(-attenuation * (t - entry));
        energy *= 0.57 + 0.74 * smoke;
        // The pack has already composited its own bloom. Soften the broad
        // halo of placed lights, retaining the distant player signal.
        if (!carried) energy *= 1.0 - 0.42 * Eye.w;
        result += color.rgb * energy;
    }
    return result;
}

// A footprint is smaller than a march interval. Sample each eddy at the
// closest point on the visible ray so a moving camera never skips a step.
float footfalls(vec3 ray, float limit) {
    float haze = 0.0;
    for (int i = 0; i < 4; ++i) {
        float age = (Trail.w - float(i)) * Stride.w;
        if (age <= 0.0 || age >= 1.0) continue;
        vec3 foot = Trail.xyz + Stride.xyz * float(i);
        vec3 center = foot - rayOrigin + vec3(0, 0.09 + 0.59 * age, 0);
        float d = dot(center, ray);
        if (d < 1.0 || d > limit + 0.45) continue;
        float width = 0.23 + 0.56 * age;
        vec3 p = (ray * d - center) / vec3(width, 0.14 + 0.78 * age, width);
        float r2 = dot(p, p);
        vec2 radial;
        if (r2 > 1.6 || (Trace.z > 0.0 && wardField(foot, ray, 0.0, radial).x >= 0.5)) continue;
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

// Test the centre of a standing player over the visible floor, just as
// the server tests a player's bounding box. Draw the outside of a union
// of fields, so no seam appears where two lanterns overlap.
vec4 gaugeContour(vec3 endpoint) {
    vec3 dx = dFdx(endpoint);
    vec3 dy = dFdy(endpoint);
    vec3 normal = cross(dx, dy);
    if (endpoint.y >= rayOrigin.y || normal.y * normal.y < 0.85 * dot(normal, normal)) return vec4(0);
    float edge = 1e4;
    float coverage = 0.0;
    float pixel = 0.0;
    for (int k = 0; k < WARD_COUNT; ++k) {
        if (k >= int(Tint.w)) break;
        vec3 delta = endpoint + vec3(0, 0.9, 0) - Lanterns[k].xyz;
        float d = length(delta);
        float offset = d - Trace.w;
        if (offset > 1.5 || offset >= edge) continue;
        float visible = wardVisibility(k, delta, d);
        if (visible < 0.35) continue;
        edge = offset;
        coverage = smoothstep(0.35, 0.75, visible);
        pixel = (abs(dot(delta, dx)) + abs(dot(delta, dy))) / max(0.001, d);
    }
    // Keep the far arc continuous when one pixel spans more than the mark.
    // Avoid widening the line at depth discontinuities between blocks.
    float aa = clamp(0.55 * pixel, 0.012, 0.8);
    float halfWidth = clamp(0.42 * pixel, 0.055, 0.65);
    float line = 1.0 - smoothstep(halfWidth - aa, halfWidth + aa, abs(edge));
    coverage *= 1.0 - smoothstep(1.7, 3.2, pixel);
    float glow = 1.0 - smoothstep(0.0, 0.24, abs(edge));
    float alpha = coverage * (0.76 * line + 0.22 * glow);
    return vec4(mix(vec3(0.41, 0.86, 0.76), vec3(0.85, 1.0, 0.90), line) * alpha, alpha);
}

// The server supplies the actual threshold found by its room search.
// Wind shears a falling tongue of vapour along the floor into the room.
float incoming(vec3 p, vec3 wind, float fill) {
    vec3 d = p - Inlet.xyz;
    vec2 axis = vec2(cos(Cycle.w), sin(Cycle.w));
    float along = dot(d.xz, axis);
    float reach = 0.35 + Inlet.w * 3.0 + 1.25 * fill;
    float side = dot(d.xz, vec2(axis.y, -axis.x));
    float fall = min(0.55 * max(0.0, along), Home.w);
    // Both noise samples are in [0,1]. Reject points outside even the widest
    // possible sheet before reading either texture.
    float widest = 0.5 + 0.22 * max(along, 0.0) + 0.30 + 0.425;
    if (along < -0.75 || along > reach || abs(side) > widest + 0.24 + 0.85
            || d.y + fall < -1.60 || d.y + fall > 1.86) return 0.0;
    float flow = mist(d * vec3(0.75, 1.25, 0.75) + wind * 3.0);
    float fringe = mist(d * 2.0 + wind * 5.0 + flow);
    side += 0.85 * (flow - 0.5);
    if (Home.z > 0.0) {
        float curl = 4.0 * Home.z * (1.0 - Home.z) * (1.0 - smoothstep(0.1, 0.48, d.y));
        side += 0.24 * curl * sin(3.2 * along + 6.28 * Home.z);
        fall += 0.08 * curl;
    }
    float width = 0.5 + 0.22 * max(along, 0.0) + 0.30 * fringe;
    float edge = 1.0 - smoothstep(0.18, 1.0, abs(side) / width);
    float height = d.y + fall + 0.18 - 0.5 * (flow - 0.5);
    float sheet = 1.0 - smoothstep(0.02, 0.35 + 0.5 * fringe, abs(height));
    float lengthFade = smoothstep(-0.75, 0.05, along) * (1.0 - smoothstep(0.36 * reach, reach, along));
    // Give the floor sheet time to spread and curl up in a sustained draft.
    // Keep the taller veil local to the threshold, including when the far
    // side of the room is beyond the server's outdoor air search.
    float spread = smoothstep(0.35, 1.0, Inlet.w) * (0.68 + 0.32 * fill);
    float fan = 1.0 - smoothstep(0.18, width + 0.85 * spread, abs(side));
    float lift = 1.0 - smoothstep(0.04, 0.85 + 0.42 * fringe, abs(height - 0.44));
    return Inlet.w * lengthFade * (0.25 + 0.75 * flow)
            * (edge * sheet + 0.48 * spread * fan * lift);
}

// A short, separate near-field pass. Once the bank lifts, only disconnected
// pools remain where the surface holds moisture. Never dim the horizon.
vec4 dew(vec3 ray, float limit, vec3 sun, float day) {
    float moisture = max(Cycle.z, smoothstep(0.35, 1.0, Cycle.y));
    if (moisture <= 0.0) return vec4(0);
    // A separate clock keeps the last wisps moving through the moment
    // the server retires this wave's wind seed.
    vec3 wind = vec3(2.4, 0.0, 1.2) * (Cycle.y >= 0.0 ? Cycle.y - 1.0 : 1.0 - Cycle.z);
    float amount = 0.0;
    float glint = 0.0;
    float upper = min(limit, 24.0);
    for (int j = 0; j < 7; ++j) {
        float t = (float(j) + 0.5) * (upper / 7.0);
        vec3 p = rayOrigin + ray * t;
        vec3 local = RoofEye.xyz + p;
        if (any(lessThan(local.xz, vec2(0.5))) || any(greaterThan(local.xz, vec2(63.5)))) break;
        if (Eye.y + p.y >= Profile.x) continue;
        Surface field = surfaceAt(local);
        vec4 y = field.altitude;
        vec4 wet = field.weight * max(field.water, smoothstep(0.51, 0.85, field.pool));
        if (!any(greaterThan(wet, vec4(0)))) continue;
        vec3 q = (Eye.xyz + p) * vec3(0.25, 1.0, 0.25);
        float eddy = mist(q + wind);
        vec4 film = wet * smoothstep(-0.15, 0.05, y) * (1.0 - smoothstep(0.15, 0.45 + eddy * 1.28, y));
        float coverage = dot(film, vec4(1.0));
        if (coverage <= 0.0) continue;
        float veil = coverage * smoothstep(0.22, 0.77, eddy) * smoothstep(0.5, 3.0, t);
        amount += veil;
        float shaft = mist(q - sun * (dot(y, film) / coverage) * 0.8 - wind);
        glint += veil * smoothstep(0.5, 0.78, shaft);
    }
    float opacity = 1.0 - exp(-amount * moisture * upper * 0.024);
    vec3 pearl = mix(vec3(0.33, 0.45, 0.55), vec3(0.76, 0.86, 0.90), day);
    vec3 rgb = pearl * opacity + vec3(0.08, 0.067, 0.04) * day * glint * moisture * Light.z;
    // The thin highlight only lands on geometry at the lantern, never in front of it.
    if (limit < 18.0 && ray.y < 0.8) {
        for (int k = 0; k < int(Wind.w); ++k) {
            vec4 source = Emitters[k * 3];
            if (source.w != 3.4) continue;
            vec3 relative = rayOrigin + ray * limit - source.xyz;
            if (dot(relative, relative) > 0.15) continue;
            float beads = mist(relative * 16.0 + wind);
            rgb += moisture * vec3(0.32, 0.39, 0.41) * smoothstep(0.7, 0.96, beads);
        }
    }
    return vec4(rgb, opacity);
}

// The distant march resumes on the same curve as the near field ends.
// The first fractional interval can shrink continuously to zero at the crest.
float bankDepth(float s, float horizon) {
    if (s <= 13.0) return 0.45 * min(s, 1.0) + s * (0.8 + 0.024 * s);
    float t = s - 13.0;
    return 14.906 + 1.424 * t + (horizon - 23.45) * (t * t * t / 216.0);
}

// Integral of a grid's linear weight, measured from the
// beginning of the overlap. Differences give the length assigned to a
// cell even when a wall clips it in the middle of the transition.
const float GRID_OVERLAP = 3.0;
float rampLength(float t) {
    float x = clamp(t, 0.0, GRID_OVERLAP);
    return x * x * (0.5 / GRID_OVERLAP) + max(t - GRID_OVERLAP, 0.0);
}

#ifndef INTEGRATE_GRID
float coveredDistance = 0.0;

// Only skip the initial segment. The actual lens can move with view bobbing.
float coveredPrefix(vec3 ray) {
    vec3 start = RoofEye.xyz + rayOrigin;
    vec2 lo = start.xz - CoverBox.xy;
    vec2 hi = CoverBox.zw - start.xz;
    if (any(lessThan(min(lo, hi), vec2(0))) || start.y >= CoverTop) return 0.0;
    vec2 walls = mix(lo, hi, step(vec2(0), ray.xz)) / max(abs(ray.xz), vec2(1e-6));
    float top = (CoverTop - start.y) / max(ray.y, 1e-6);
    return min(top, min(walls.x, walls.y));
}

// Average open air, never heights. Interpolating a tall eave with a low
// road would invent a ramp. Use the same column order as surfaceAt.
float openSky(vec3 local) {
    ivec2 size = textureSize(Roof, 0);
    // Unknown columns cannot establish an exit from a long covered hall.
    if (any(lessThan(local.xz, vec2(0))) || any(greaterThanEqual(local.xz, vec2(size)))) return 0.0;
    vec2 p = clamp(local.xz - 0.5, vec2(0), vec2(size - 1));
    ivec2 lo = ivec2(p);
#ifdef WHITEOUT_WARDS
    vec4 heights = textureGather(Roof, (vec2(lo) + 1.0) / vec2(size), 0).wzxy;
#else
    ivec2 hi = min(lo + 1, size - 1);
    vec4 heights = vec4(texelFetch(Roof, lo, 0).r, texelFetch(Roof, ivec2(hi.x, lo.y), 0).r,
                        texelFetch(Roof, ivec2(lo.x, hi.y), 0).r, texelFetch(Roof, hi, 0).r);
#endif
    vec4 air = smoothstep(-0.15, 0.35, local.y - heights * 255.0);
    vec2 f = fract(p);
    vec2 rows = mix(air.xz, air.yw, f.x);
    return mix(rows.x, rows.y, f.y);
}
#endif

// RGB is premultiplied in-scattering, A is opacity. Keep the same intervals,
// jitter and termination for shared rays and for native-resolution repairs.
vec4 integrate(vec3 ray, float entry, float exitDistance, float nearDensity, vec2 pixel,
               float day, vec3 sun, vec3 wind, vec3 sky, float early, vec3 sunlight, float extinction,
               vec3 coreLight, vec3 curlLight, out float firstOutdoor) {
    float sheets = early * smoothstep(0.18, 0.38, Cycle.x);
    float banks = early * smoothstep(0.38, 0.55, Cycle.x);
    float low = Wind.z == 1.0 ? 1.0 : 0.0;
    float windy = Wind.z == 2.0 ? 1.0 : 0.0;
    float deep = Wind.z == 4.0 ? 1.0 : 0.0;
    // Pin the broad shape to this wave's direction. Smaller folds keep
    // moving through it. Strong wind carries the whole bank across the road.
    vec3 bankOffset = windy > 0.0 ? wind : vec3(Sampling.z, 0.0, Sampling.w) * 4096.0;
    vec3 shadow = vec3(0.08, 0.035, -0.035) * (0.4 + 0.6 * day);
    float ceiling = Profile.x;
    float span = max(1.0, ceiling - Profile.y);
    // Below the cloud deck the first metres matter most. Saturate long rays
    // gradually so mountains near the upper boundary still emerge naturally.
    float horizon = mix(144.0, max(78.0, RoofEye.w * 1.5), nearDensity);
    float reach = min(exitDistance - entry, horizon);
    float jitter = fract(52.982 * fract(dot(pixel, vec2(0.06711, 0.00584))));
    // Very shallow rays can enter the layer hundreds of blocks away. Fade
    // subpixel detail before distant crests turn into a flickering horizon.
    float detail = 1.0 - smoothstep(82.0, 265.0, entry);
    float transmission = 1.0;
    vec3 scattering = vec3(0.0);

    // A conservative interval around all ward spheres. Even if a ray
    // passes behind several lamps, areas before and beyond them are free.
    float wardStart = entry + reach + 1.0;
    float wardEnd = -1.0;
    float radius = 1.25 * Trace.w + 0.01;
    for (int k = 0; k < WARD_COUNT; ++k) {
        vec3 lamp = Lanterns[k].xyz - rayOrigin;
        float t = dot(lamp, ray);
        vec3 perpendicular = lamp - ray * t;
        float h2 = radius * radius - dot(perpendicular, perpendicular);
        if (h2 < 0.0) continue;
        float h = sqrt(h2);
        wardStart = min(wardStart, t - h);
        wardEnd = max(wardEnd, t + h);
    }
    float previous = entry;
#ifndef INTEGRATE_GRID
    float shelter = Trace.y;
#endif
    firstOutdoor = entry;
    // Keep near surfaces from moving any earlier samples. Higher up, fit
    // the broad intervals to the visible column once it exceeds 24 blocks.
    // Never round a depth to an interval count as the camera moves.
    float stride = mix(19.0 / 14.0, 1.0, nearDensity);
    float columnLength = max(24.0, reach);
    float closeWeight = smoothstep(0.0, 0.8, nearDensity);
    float offset = 0.5 + (jitter - 0.5) * mix(0.2, 0.04, nearDensity);
    float stretch = sqrt(1.0 + mix(3.0, 8.0, windy) * ray.y * ray.y);

    // Anchor the dense outdoor air. Shorten this section only near the
    // crest or inside shelter. Changing its length with camera pitch
    // cuts the last cells into concentric rings on snow and in the sky.
    float anchor = smoothstep(0.8, 1.0, nearDensity);
    anchor *= 1.0 - smoothstep(0.0, 0.4, max(Trace.y, Inlet.w));
    float locked = 14.25 * anchor;
    float bankEnd = entry + bankDepth(locked, horizon);
    float index = floor(locked / stride);
    float nearEnd = min(bankEnd, entry + reach);
    float blendStart = bankEnd;
    // Cursors follow cardinal, diagonal and horizontal planes in that
    // order. A cursor at nearEnd has finished its part of the ray.
    float verticalStart = bankEnd;
    vec3 cursor = vec3(entry, nearEnd, nearEnd);
    vec3 cuts = vec3(0.0);
    vec3 cell = vec3(0.0);
    if (locked > 0.0) {
        // Slide each overlap completely off the ray before its grid
        // changes axis. The speed floor only affects inactive grids.
        vec3 gridEye = Eye.xyz + rayOrigin;
        vec2 axis = abs(ray.xz);
        vec2 start = gridEye.xz * sign(ray.xz);
        vec3 base = vec3(axis.x > axis.y ? start.x : start.y, 0.75 * (start.x + start.y),
                         gridEye.y * sign(ray.y));
        vec3 speed = max(vec3(max(axis.x, axis.y), 0.75 * (axis.x + axis.y), abs(ray.y)), vec3(0.35));
        float diagonal = smoothstep(0.16, 0.69, min(axis.x, axis.y) / speed.x);
        float vertical = smoothstep(0.35, 0.84, abs(ray.y));
        verticalStart = mix(bankEnd, entry - GRID_OVERLAP, vertical);
        blendStart = mix(verticalStart, entry - GRID_OVERLAP, diagonal);
        cell = 1.0 / speed;
        vec3 origins = vec3(entry, max(entry, blendStart), max(entry, verticalStart));
        cuts = origins + (1.0 - fract(base + speed * origins)) * cell;
        if (diagonal == 1.0 || vertical == 1.0) cursor.x = nearEnd;
        if (diagonal > 0.0 && vertical < 1.0 && blendStart < nearEnd) cursor.y = max(entry, cuts.y - cell.y);
        if (verticalStart < nearEnd) cursor.z = max(entry, cuts.z - cell.z);
    }

    // Merge front to back. For two equal-width ramps D and V, D starts
    // first. The three weights (1-D, D-V, V) sum to one even when a wall
    // clips the overlap. Pitch changes their integrals, not the sample grid.
    for (int i = 0; i < 36 && previous < entry + reach; ++i) {
        float next;
        float width;
        float lengthInAir;
        float resumeAt;
        if (previous < bankEnd) {
            bool straight = previous == cursor.x;
            bool vertical = !straight && cursor.y != previous;
            float cut = straight ? cuts.x : vertical ? cuts.z : cuts.y;
            width = straight ? cell.x : vertical ? cell.z : cell.y;
            next = min(nearEnd, cut);
            float segment = next - previous;
            float share = rampLength(next - blendStart) - rampLength(previous - blendStart);
            float up = !straight && verticalStart < next
                    ? rampLength(next - verticalStart) - rampLength(previous - verticalStart) : 0.0;
            lengthInAir = clamp(straight ? segment - share : vertical ? up : share - up, 0.0, segment);
            if (straight) {
                cursor.x = next >= blendStart + GRID_OVERLAP ? nearEnd : next;
                cuts.x += cell.x;
            } else if (vertical) {
                cursor.z = next;
                cuts.z += cell.z;
            } else {
                cursor.y = next >= verticalStart + GRID_OVERLAP ? nearEnd : next;
                cuts.y += cell.y;
            }
            resumeAt = min(min(cursor.x, cursor.y), cursor.z);
        } else {
            index += 1.0;
            float s = min(19.0, index * stride);
            float u = s / 19.0;
            float regular = columnLength * u * (0.32 + 0.68 * u);
            float nominal = entry + mix(regular, bankDepth(s, horizon), closeWeight);
            width = nominal - previous;
            next = min(entry + reach, nominal);
            resumeAt = next;
            lengthInAir = next - previous;
        }
#ifndef INTEGRATE_GRID
        if (next <= coveredDistance) {
            firstOutdoor += lengthInAir;
            previous = resumeAt;
            continue;
        }
#endif
        float interval = width * stretch;
        float bias = previous >= bankEnd && index == 1.0 ? 0.03 * nearDensity : 0.0;
        float distanceAlongRay = mix(previous, next, offset + bias);
        vec3 relative = rayOrigin + ray * distanceAlongRay;
        // A completely filled room still has a moving plume at its opening.
        if (Inlet.w > 0.0) {
            float plume = incoming(relative, wind, 1.0 - Trace.y);
            if (plume > 0.0) {
                float wet = 1.0 - exp(-1.04 * Profile.z * plume * lengthInAir);
                scattering += transmission * wet * (sky * 0.7 + vec3(0.22, 0.26, 0.29));
                transmission *= 1.0 - wet;
            }
        }
#ifndef INTEGRATE_GRID
        float sheltered = 0.0;
        if (shelter > 0.0) {
            // A binary test at the jittered midpoint moves a whole interval
            // from indoors to outdoors at once. Instead integrate the covered
            // fraction at two fixed substeps. Once through the eaves, passing
            // under the next roof must not put this ray back in the house.
            vec3 center = RoofEye.xyz + rayOrigin + ray * (0.5 * (previous + next));
            vec3 offsetRay = ray * (0.25 * (next - previous));
            float a = min(shelter, Trace.y * (1.0 - openSky(center - offsetRay)));
            shelter = min(a, Trace.y * (1.0 - openSky(center + offsetRay)));
            sheltered = 0.5 * (a + shelter);
            firstOutdoor += sheltered * lengthInAir;
            if (sheltered >= 1.0) {
                previous = resumeAt;
                continue;
            }
        }
#endif
        vec3 world = Eye.xyz + relative;
        float ward = 1.0;
        float warmth = 0.0;
        float middle = 0.5 * (previous + next);
        if (middle >= wardStart && middle <= wardEnd) {
            vec2 radial;
            // Jitter the drifting mist, but keep the obstruction test at the
            // interval midpoint so adjacent pixels agree on the lamp's shadow.
            vec3 midpoint = rayOrigin + ray * middle;
            vec2 field = wardField(midpoint, ray, next - previous, radial);
            ward = 1.0 - 0.965 * field.x;
            warmth = field.y;
            // Bend the strands along the boundary, leaving its radius fixed.
            world.xz += vec2(-radial.y, radial.x) * (2.1 * warmth);
        }
        float cached;
        vec4 air = airAt(world, world - Eye.xyz, bankOffset, wind, cached);
        vec2 layers = air.xy;
        float n = mix(0.5, smoothstep(0.18, 0.82, layers.y), detail);
        float below = (ceiling - world.y) / span;
        float crest = 1.0 - smoothstep(0.13, 1.02, below);
        // The server ceiling is the highest point of the mist. Cut shallow
        // hollows under it, with broad folds that survive after distant
        // fine detail fades. Integer wave numbers repeat on the world tile.
        float top = below;
        if (below < 0.45) {
            vec2 uv = (world.xz + 16.0 * bankOffset.xz) * (6.2831853 / 2048.0);
            vec2 swells = sin(mat2(5.0, -6.0, 7.0, 3.0) * uv
                    + sin(mat2(8.0, 5.0, 1.0, -9.0) * uv));
            float relief = dot(swells, vec2(0.29, 0.21));
            float hollow = smoothstep(-0.41, 0.41, relief + 0.24 * (0.5 - n));
            float depth = mix(0.5, hollow, 1.0 - smoothstep(600.0, 1550.0, entry));
            top -= min(4.5 / span, 0.19) * depth * (1.0 - smoothstep(0.16, 0.45, below));
#ifdef WHITEOUT_WARDS
            // Either smoothstep below is zero. The inlet and room transition
            // have already been applied, so advance the same grid cursors.
            if (top <= 0.0 || top + (n - 0.54) * 0.76 <= 0.0) {
                previous = resumeAt;
                if (transmission < 0.004) break;
                continue;
            }
#endif
        }
        float level = smoothstep(0.0, 0.78, top + (n - 0.54) * 0.76);
        level *= smoothstep(0.0, 0.12, top);
        float band = smoothstep(0.44, 0.74, layers.x);
        float lowerBank = smoothstep(0.15, 0.88, below);
        float thickening = 1.0 + lowerBank * (0.44 * band + 0.28 * deep);
        thickening *= 1.0 + windy * (band - 0.52) * 0.47;
        float density = level * (0.47 + 1.06 * n) * thickening;
        // Keep the existing clear space around the viewer separate from
        // the cloud shape, including when a steep ray loses fine detail.
        float veil = smoothstep(1.15, 3.0, distanceAlongRay);
        float nearAir = mix(smoothstep(max(entry, 3.0), max(entry, 3.0) + 4.0, distanceAlongRay), veil, nearDensity);
        // Filter by how much air a sample represents. Use the nominal
        // spacing before clipping against geometry to keep a thin final
        // segment from adding high frequencies back at distant silhouettes.
        // First lose the thin filaments, then the curls. Let a smoother
        // ground layer and the shoreline outlive both, fading them before
        // the edge of the guaranteed 24-block terrain neighbourhood.
        float terrain = lowerBank * (1.0 - smoothstep(18.0, 23.0, distanceAlongRay))
                * (1.0 - smoothstep(3.0, 5.5, interval));
        float curls = (1.0 - smoothstep(14.0, 22.0, distanceAlongRay))
                * (1.0 - smoothstep(2.0, 4.4, interval));
        float localCurl = terrain * curls;
        float highlight = 0.0;
        float ground = 0.0;
        float water = 0.0;
        if (terrain > 0.0) {
            Surface field = surfaceAt(RoofEye.xyz + relative);
            vec4 altitude = field.altitude;
            // Anchored cells retain more filament detail without dragging
            // the pattern along with the camera.
            float footprint = previous < bankEnd ? 0.85 * interval : interval;
            float fine = (1.0 - smoothstep(9.0, 17.0, distanceAlongRay))
                    * (1.0 - smoothstep(0.65, 2.0, footprint));
            vec2 shape = air.zw;
            cached *= 1.0 - smoothstep(0.0, 0.6, warmth);
            if (cached < 1.0 && curls > 0.0) {
                vec2 unused;
                shape = mix(lobes(world, relative, wind, layers.y, windy, warmth, field, unused), shape, cached);
            }
            vec3 plume = curls > 0.0 ? billows(world, wind, windy, shape, fine) : vec3(0);
            nearAir *= mix(1.0, 0.16 + 1.93 * plume.x, localCurl);
            highlight = plume.y;
#ifdef WHITEOUT_WARDS
            // During whiteout, water affects only the ground term here.
            // Each layer ends by 0.98 + 0.48 * low + 0.30 (water) + 0.38 (shape).
            // Leave 0.01 headroom and reject only when all four profiles are zero.
            if (any(lessThan(altitude, vec4(1.67 + 0.48 * low))) && any(greaterThan(altitude, vec4(-0.36))))
#endif
            {
                water = terrain * dot(field.weight, field.water);
                float surfaceShape = mix(layers.x, plume.z, curls);
                float surfaceLight = mix(0.35, plume.y, curls);
                vec4 height = 0.98 + 0.48 * low + 0.30 * field.water + 0.76 * (surfaceShape - 0.5);
                vec4 layer = smoothstep(-0.36, 0.08, altitude) * (1.0 - smoothstep(vec4(0.15), height, altitude));
                ground = terrain * dot(field.weight, layer * (2.0 * field.pool)
                        * (0.46 + 1.45 * surfaceLight + 0.68 * field.water + 0.88 * low));
            }
        }
        float airWeight = 1.0 - 0.56 * early;
        float lowWeight = 1.0 + 1.8 * sheets + (0.95 + 0.9 * water) * banks;
        float opticalDepth = (density * nearAir * airWeight + level * ground * veil * lowWeight) * ward;
        if (early > 0.0) {
            float front = arrival(world, layers.x, below, water, ground);
            opticalDepth *= mix(1.0, front, early);
        }
#ifndef INTEGRATE_GRID
        opticalDepth *= 1.0 - sheltered;
#endif
        float opacity = 1.0 - exp(-extinction * opticalDepth * lengthInAir);

        // Quality affects scattered light only, never transmission.
        // Fine strands follow that light without repeating the detail octaves.
        float relief = 0.0;
        if (Trace.x > 0.5 && (crest > 0.0 || localCurl > 0.0)) {
            float towardSun = mist((world + sun * 5.0) * vec3(0.0625, 0.125, 0.0625) + bankOffset);
            relief = detail * clamp(layers.x - towardSun, -0.42, 0.42);
        }
        vec3 shade;
#ifdef WHITEOUT_WARDS
        // At full weight the local light replaces the sky entirely.
        if (localCurl == 1.0) {
            shade = coreLight + curlLight * highlight;
        } else
#endif
        {
            float rim = crest * (0.56 + 0.44 * n + 1.3 * relief);
            shade = sky * (0.63 + 0.27 * n + 0.34 * rim);
            if (Trace.x > 1.5 && localCurl < 1.0) {
                float strands = mist(world * vec3(0.4375, 0.875, 0.4375) + 5.0 * wind);
                shade += sky * (0.09 * detail * (strands - 0.5));
            }
            shade -= shadow * (1.0 - rim);
            shade += sunlight * (0.17 + 1.12 * rim);
            shade = mix(shade, coreLight + curlLight * highlight, localCurl);
        }
        shade *= 1.0 + 0.50 * localCurl * relief;
        shade += min(ground, 1.0) * (0.14 * sky + water * vec3(0.035, 0.055, 0.08));
        // A sunlit bank can clip to cyan on snow or against the sky just
        // as easily as it can on water. Roll off the brightest channel
        // and scale all three together, before adding any artificial light.
        float peak = max(shade.r, max(shade.g, shade.b));
        float knee = 0.80 + 0.10 * crest;
        float excess = max(0.0, peak - knee);
        shade *= 1.0 - excess * excess / ((knee + excess) * (1.0 - knee + excess));
        shade += vec3(0.094, 0.079, 0.046) * warmth * (0.54 + 0.74 * n) / (0.36 + ward);
        scattering += transmission * opacity * shade;
        transmission *= 1.0 - opacity;
        previous = resumeAt;
        if (transmission < 0.004) break;
    }
#ifndef INTEGRATE_GRID
    // A long enclosed corridor can extend past the last density sample.
    if (shelter > 0.0) firstOutdoor += shelter * max(0.0, exitDistance - entry - reach);
#endif
    return vec4(scattering, 1.0 - transmission);
}

#ifndef INTEGRATE_GRID
// World-anchored condensation on the room side only. Depth clips the film
// against the sill, furniture and entities. The middle stays nearly clear.
vec4 condensation(vec3 ray, float limit) {
    for (int i = 0; i < int(Home.x); i++) {
        vec4 pane = Windows[2 * i];
        vec3 center = pane.xyz - rayOrigin;
        vec3 face = pane.w > 0.5 ? center : center.zyx;
        vec3 view = pane.w > 0.5 ? ray : ray.zyx;
        if (abs(view.z) < 0.12) continue;
        float t = face.z / view.z;
        if (t <= 0.1 || t > limit + 0.008 || t >= 7.0) continue;
        // One intersection per rectangle. Recover the individual pane for
        // the edge falloff and the same droplet seed as an isolated block.
        vec2 local = view.xy * t - face.xy;
        vec2 tile = floor(local + 0.5);
        if (any(lessThan(tile, vec2(0))) || any(greaterThanEqual(tile, Windows[2 * i + 1].xy))) continue;
        vec2 uv = local - tile;
        float edge = max(abs(uv.x), abs(uv.y));
        vec3 offset = pane.w > 0.5 ? vec3(tile, 0) : vec3(0, tile.yx);
        vec3 origin = floor(Eye.xyz + pane.xyz + offset + 0.01);
        float seed = mist(origin * 1.5);
        float haze = mist(vec3(uv * 5.0, seed * 31.0));
        float misting = smoothstep(0.30, 0.5, edge + 0.08 * (haze - 0.5));
        float alpha = (0.008 + 0.060 * misting) * (0.42 + haze);
        // A single, slow bead with a faint wake near one jamb.
        float age = fract(Home.y + 7.0 * seed);
        float x = sign(seed - 0.5) * (0.27 + 0.15 * fract(11.0 * seed));
        vec2 d = uv - vec2(x, 0.48 - age * 0.96);
        float tail = smoothstep(0.0, 0.02, d.y) * (1.0 - smoothstep(0.02, 0.18, d.y));
        float bead = 1.0 - smoothstep(0.005, 0.021, length(d * vec2(1.0, 0.58)));
        alpha += (bead * 0.16 + 0.035 * tail * (1.0 - smoothstep(0.0, 0.016, abs(d.x))))
                * smoothstep(0.0, 0.09, age) * (1.0 - smoothstep(0.85, 1.0, age));
        alpha *= Profile.z * (1.0 - smoothstep(4.5, 7.0, t)) * (1.0 - smoothstep(0.48, 0.50, edge));
        return vec4(vec3(0.68, 0.81, 0.89) * alpha, alpha);
    }
    return vec4(0);
}

// A transparency pass can preserve the colour behind stained glass but replace
// its depth. Recover an opaque limit only when that depth hits a window face.
// Four layers share one texel. Solid blocks and fluids both stop the walk.
int glassCell(ivec3 cell) {
    vec4 values = texelFetch(GlassCells, ivec2(cell.x, cell.z + 64 * (cell.y >> 2)), 0);
    return int(round(values[cell.y & 3] * 255.0));
}

bool mapped(ivec3 cell) {
    return all(greaterThanEqual(cell, ivec3(0))) && all(lessThan(cell, ivec3(64, 32, 64)));
}

float behindGlass(vec3 endpoint, vec3 ray, float limit, out vec3 tint) {
    tint = vec3(1);
    if (GlassEye.w == 0.0 || limit >= 24.0) return limit;
    vec3 surface = GlassEye.xyz + endpoint;
    ivec3 cell = ivec3(floor(surface + ray * 0.002));
    if (!mapped(cell)) return limit;
    int material = glassCell(cell);
    if (material < 2) return limit;

    vec3 local = surface - vec3(cell);
    vec3 edge = min(abs(local), abs(1.0 - local));
    float face = min(min(edge.x, edge.y), edge.z);
    if (material >= 18) {
        vec2 pane = abs(abs(local.xz - 0.5) - 0.0625);
        face = min(face, min(pane.x, pane.y));
    }
    if (face > 0.0015) return limit;

    // March from the actual glass surface, without touching foreground depth.
    vec3 stepSize = 1.0 / max(abs(ray), vec3(1e-7));
    ivec3 direction = ivec3(sign(ray));
    vec3 next = (step(vec3(0), ray) - local) * vec3(direction) * stepSize;
    next = mix(next, vec3(1e8), equal(direction, ivec3(0)));
    float distance = limit;
    for (int i = 0; i < 80; i++) {
        float boundary = min(next.x, min(next.y, next.z));
        bvec3 crossed = lessThanEqual(next, vec3(boundary));
        cell += ivec3(crossed) * direction;
        next += vec3(crossed) * stepSize;
        if (!mapped(cell)) {
            distance = max(80.0, Horizon.x);
            break;
        }
        distance = limit + boundary;
        if (glassCell(cell) == 1) break;
    }
    float strength = (1.0 - smoothstep(18.0, 24.0, limit))
            * (1.0 - smoothstep(5.0, 8.0, abs(endpoint.y)));
    // Tint only the part behind the glass. Never weaken extinction to let
    // colour through, even on a fully opaque ray at the visibility horizon.
    float behind = clamp((distance - limit) / max(distance, 0.001), 0.0, 1.0);
    tint = mix(tint, Dye[(material - 2) & 15].rgb, 0.32 * strength * behind);
    return mix(limit, max(limit, distance), strength);
}

// Anchors are exact even-numbered scene pixels. At a silhouette the
// foreground and background can both reuse rays on their own side.
// Opacity alone controls the filter so lighting quality never changes visibility.
bool reconstruct(ivec2 pixel, float depth, bool opaque, out vec4 volume) {
    ivec2 lo = pixel / 2;
    ivec2 hi = lo + (pixel & 1);
    if (any(greaterThanEqual(hi, textureSize(Grid, 0)))) return false;
    vec4 z = vec4(texelFetch(SceneDepth, lo * 2, 0).r,
                  texelFetch(SceneDepth, hi * 2, 0).r,
                  texelFetch(SceneDepth, ivec2(lo.x, hi.y) * 2, 0).r,
                  texelFetch(SceneDepth, ivec2(hi.x, lo.y) * 2, 0).r);
    vec4 a = texelFetch(Grid, lo, 0);
    vec4 b = texelFetch(Grid, hi, 0);
    vec4 c = texelFetch(Grid, ivec2(lo.x, hi.y), 0);
    vec4 d = texelFetch(Grid, ivec2(hi.x, lo.y), 0);
    vec4 alpha = vec4(a.a, b.a, c.a, d.a);
    // Keep only taps on the visible surface. Beyond the opaque horizon
    // the background depth is arbitrary, but every accepted ray must be closed.
    vec4 weights = opaque ? step(vec4(1.0), alpha) : step(abs(z - depth), vec4(0.025 * depth));
    float count = dot(weights, vec4(1.0));
    if (count == 0.0) return false;
    // Exclude rejected taps from both ends of the opacity range.
    vec4 upper = alpha * weights;
    vec4 lower = alpha + (1.0 - weights);
    float spread = max(max(upper.x, upper.y), max(upper.z, upper.w))
            - min(min(lower.x, lower.y), min(lower.z, lower.w));
    // With a full stencil, accept a steeper gradient if the two diagonal
    // averages agree to within the original 0.025. Keep the tighter bound
    // when part of the stencil is on the other side of a silhouette.
    float tolerance = 0.025;
    if (count == 4.0 && abs((a.a + b.a) - (c.a + d.a)) <= 0.05) tolerance = 0.075;
    if (spread > tolerance) return false;
    volume = (a * weights.x + b * weights.y + c * weights.z + d * weights.w) / count;
    return true;
}
#endif

float horizonWeight(float eyeHeight, float slope, float end) {
    float high = eyeHeight + max(slope, 0.0) * end;
    return Horizon.y * (1.0 - smoothstep(Horizon.z, Horizon.z + Horizon.w, high));
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 farEnd = farPoint, nearEnd = nearPoint;
#ifdef INTEGRATE_GRID
    pixel *= 2;
    // Shift both homogeneous endpoints to the chosen native pixel centre.
    // The last row/column must also align for odd framebuffer sizes.
    vec2 shift = (vec2(pixel) + 0.5) * Sampling.xy - gl_FragCoord.xy;
    farEnd += dFdx(farPoint) * shift.x + dFdy(farPoint) * shift.y;
    nearEnd += dFdx(nearPoint) * shift.x + dFdy(nearPoint) * shift.y;
#endif
    float depth = texelFetch(SceneDepth, pixel, 0).r;
    // Iris inserts the hands into reversed Z around 0.5. Every grid texel
    // must be overwritten, even where we skip the scene this frame.
    fog = vec4(0);
    if (Eye.w > 0.5 && depth > 0.4) return;
    vec4 view = mix(farEnd, nearEnd, depth);
    mat3 toWorld = transpose(mat3(ViewRotation));
    rayOrigin = toWorld * lens;
    vec3 endpoint = toWorld * view.xyz / max(view.w, 1e-6);
    vec3 path = endpoint - rayOrigin;
    float distanceToScene = length(path);
    vec3 ray = path / max(distanceToScene, 1e-5);
    float day = smoothstep(-0.2, 0.35, Light.y);
    vec3 sun = vec3(Light.x, max(0.24, Light.y), 0.0);
    vec3 wind = vec3(Wind.x, 0.0, Wind.y);
#ifndef INTEGRATE_GRID
    vec4 contour = Tint.w > 0.5 ? gaugeContour(endpoint) : vec4(0);
#ifdef WHITEOUT_WARDS
    vec4 residue = vec4(0);
#else
    vec4 residue = dew(ray, distanceToScene, sun, day);
#endif
    fog = residue + (1.0 - residue.a) * contour;
    if (Home.x > 0.0) {
        vec4 film = condensation(ray, distanceToScene);
        fog = film + (1.0 - film.a) * fog;
    }
    if (Profile.z == 0.0) return;
    vec3 windowTint;
    float originalDepth = distanceToScene;
    distanceToScene = behindGlass(endpoint, ray, originalDepth, windowTint);
#endif

    // Clip the ray against both the scene and the maximum height of the fog.
    // Even a player on a clear plateau can look *down* through the entire bank.
    float ceiling = Profile.x;
    float span = max(1.0, ceiling - Profile.y);
    float eyeHeight = Eye.y + rayOrigin.y;
    float nearDensity = smoothstep(0.15, 0.88, (ceiling - eyeHeight) / span);
    float entry = mix(3.0, 1.15, nearDensity);
    float exitDistance = distanceToScene;
    if (eyeHeight >= ceiling) {
        if (ray.y >= 0.0) {
            fog = vec4(0);
            return;
        }
        entry = max(entry, (ceiling - eyeHeight) / ray.y);
    } else if (ray.y > 0.0) {
        exitDistance = min(exitDistance, (ceiling - eyeHeight) / ray.y);
    }
    if (exitDistance <= entry) return;
#ifndef INTEGRATE_GRID
    // Keep condensation and the survey contour. Glass, the ceiling and the
    // camera offset have all been accounted for at this point.
    if (CoverTop > 0.0) {
        coveredDistance = coveredPrefix(ray);
        if (exitDistance <= coveredDistance && Trail.w < 0.0) return;
    }
#endif

    float glow = pow(max(0.0, dot(ray.xy, Light.xy)), 5.0) * Light.z;
    float twilight = (1.0 - smoothstep(0.025, 0.30, abs(Light.y))) * Light.z;
    vec3 sky = mix(vec3(0.17, 0.235, 0.32), vec3(0.81, 0.90, 0.95), day);
    sky *= vec3(1.0) + Tint.x * vec3(-0.15, -0.02, -0.11) + Tint.y * vec3(0.08, 0.05, 0.07);
    sky = mix(dot(sky, vec3(0.24, 0.64, 0.12)) * vec3(0.69, 0.77, 0.83), sky, Light.z);
    sky += vec3(0.32, 0.36, 0.45) * Tint.z;
    sky += vec3(0.15, 0.11, 0.065) * glow * day;
    // Scale warning beats to the configured duration. At the default this
    // cools the valley first, gathers at 90/60 s and closes the distance at 30 s.
#ifdef WHITEOUT_WARDS
    // FogRenderer writes -1 outside the warning phase.
    float warning = -1.0;
#else
    float warning = Cycle.x;
#endif
    float early = warning < 0.0 ? 0.0 : 1.0 - smoothstep(0.78, 1.0, warning);
    sky *= vec3(1.0) + vec3(-0.18, 0.02, 0.15) * early;
    vec3 sunlight = vec3(0.53, 0.235, 0.11) * twilight * (0.40 + 0.60 * glow);
    // At unit density 2% of the scene remains at the server's reference
    // distance. Discount the clear region and half the fade-in on each ray.
    float clearRange = mix(5.0, 2.075, nearDensity);
    float extinction = (0.087 + 0.018 * Light.w * Profile.w) * Profile.z * (45.0 / (RoofEye.w - clearRange));
    vec3 coreLight = sky * vec3(0.27, 0.42, 0.55) + vec3(0.04, 0.04, 0.03);
    vec3 curlLight = vec3(0.30, 0.29, 0.25) * (0.52 + 0.48 * day) + 0.5 * sky + 1.05 * sunlight;

    // Complete extinction before dropping geometry. Test the height at
    // the end of the dense path, independent of what lies behind it.
    float close = 0.0;
    float horizonEnd = 0.0;
    if (Horizon.y > 0.0 && exitDistance > 0.65 * Horizon.x) {
        float end = Horizon.x;
        for (int k = 0; k < WARD_COUNT; ++k) {
            vec3 lamp = Lanterns[k].xyz - rayOrigin;
            float t = dot(lamp, ray);
            float radius = 1.25 * Trace.w;
            float rim = 1.0 - smoothstep(Trace.w, radius, length(lamp - ray * t));
            end = max(end, mix(Horizon.x, t + radius + 8.0, rim * WardGain[k / 4][k % 4]));
        }
        horizonEnd = end;
        if (Trace.y == 0.0) {
            float weight = horizonWeight(eyeHeight, ray.y, end);
            close = weight * smoothstep(end - 0.35 * Horizon.x, end, exitDistance);
            // Keep the last samples fixed when the background changes to sky.
            exitDistance = min(exitDistance, end + (1.0 - weight) * 144.0);
        }
    }

    float firstOutdoor = entry;
    vec4 volume;
#ifndef INTEGRATE_GRID
    // Direct integration also covers sealed rooms and active doorways.
    if (Sampling.x == 0.0 || distanceToScene > originalDepth || !reconstruct(pixel, depth, close == 1.0, volume))
#endif
    {
        volume = integrate(ray, entry, exitDistance, nearDensity, vec2(pixel) + 0.5,
                day, sun, wind, sky, early, sunlight, extinction, coreLight, curlLight, firstOutdoor);
#ifndef INTEGRATE_GRID
        // Count only air that can carry mist. A window still has an outdoor
        // horizon, but a long sealed tunnel must remain clear to the end.
        if (horizonEnd > 0.0 && Trace.y > 0.0) {
            float end = horizonEnd + (firstOutdoor - entry);
            float weight = horizonWeight(eyeHeight, ray.y, end);
            close = weight * smoothstep(end - 0.35 * Horizon.x, end, exitDistance);
        }
#endif
        // Fill only the residual transmission with the distant bank's
        // diffuse light. Match both passes even on a thin silhouette.
        float tail = close * (1.0 - volume.a);
        volume.rgb += tail * (0.76 * sky + 0.17 * sunlight);
        volume.a += tail;
    }
#ifdef INTEGRATE_GRID
    fog = volume;
#else
    // Small lights, footsteps, dew and the survey contour always use the
    // exact ray and scene depth, even when the air came from the grid.
    vec3 scattering = volume.rgb;
    float transmission = 1.0 - volume.a;
    if (Wind.w > 0.0 && firstOutdoor < exitDistance) {
        vec3 glowLight = litMist(ray, firstOutdoor, exitDistance, wind, extinction);
        scattering += glowLight * Profile.z * (0.54 - 0.23 * day) * (1.0 - 0.6 * scattering);
    }
    if (Trail.w >= 0.0) {
        float haze = footfalls(ray, exitDistance) * Profile.z;
        scattering = mix(scattering, coreLight + curlLight, haze);
        transmission *= 1.0 - haze;
    }
    fog = vec4(scattering * windowTint, 1.0 - transmission) + transmission * fog;
#endif
}
#endif
#endif
