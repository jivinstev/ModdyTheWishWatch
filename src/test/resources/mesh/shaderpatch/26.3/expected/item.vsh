#version 330
// a stand-in written for MeshShaderPackTest: the anchors J3's patch needs, none of Mojang's code
#include <minecraft:globals.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 0) out vec4 vertexColor;

uniform sampler2D Sampler0;
layout(location = 8) flat out int isMesh;

// J3 (inserted by Moddy's MeshShaderPack)
const ivec3 M0 = ivec3(77, 69, 83);
const ivec3 M1 = ivec3(83, 72, 49);
const ivec3 M2 = ivec3(83, 72, 50);
const ivec3 M3 = ivec3(83, 72, 51);

ivec3 px(ivec2 p) {
    return ivec3(round(texelFetch(Sampler0, p, 0).rgb * 255.0));
}

float dec(int hi, int lo) {
    return float(hi * 256 + lo) / 4096.0 - 8.0;
}

vec3 corner(ivec2 base, ivec2 a, ivec2 b) {
    ivec3 pa = px(base + a);
    ivec3 pb = px(base + b);
    return vec3(dec(pa.r, pa.g), dec(pa.b, pb.r), dec(pb.g, pb.b));
}

vec3 turn(vec3 v, vec3 p, vec3 k, float t) {
    vec3 d = v - p;
    float c = cos(t), s = sin(t);
    return p + d * c + cross(k, d) * s + k * dot(k, d) * (1.0 - c);
}

mat3 rotY(float a) { return mat3(cos(a), 0.0, -sin(a), 0.0, 1.0, 0.0, sin(a), 0.0, cos(a)); }
mat3 rotX(float a) { return mat3(1.0, 0.0, 0.0, 0.0, cos(a), sin(a), 0.0, -sin(a), cos(a)); }
mat3 rotZ(float a) { return mat3(cos(a), sin(a), 0.0, -sin(a), cos(a), 0.0, 0.0, 0.0, 1.0); }

float angle8(float c) {                               // a tint channel: 128 = 0, 1..255 = -180..+180 degrees
    return radians((floor(c * 255.0 + 0.5) - 128.0) / 127.0 * 180.0);
}


void vanillaMain() {
    int i = gl_VertexIndex;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color;
}

void main() {
    vanillaMain();
    isMesh = 0;
    vec3 pos = Position;
    vec4 col = Color;
    ivec2 size = textureSize(Sampler0, 0);
    ivec2 t = ivec2(floor(UV0 * vec2(size) + 0.5));
    // cells are padded apart (j3pack.py), so the marker just inside a corner names it without ambiguity
    int which = -1;
    ivec2 base = ivec2(0);
    if (px(t) == M0) { which = 0; base = t; }
    else if (px(t + ivec2(0, -1)) == M1) { which = 1; base = t + ivec2(0, -3); }
    else if (px(t + ivec2(-1, -1)) == M2) { which = 2; base = t + ivec2(-6, -3); }
    else if (px(t + ivec2(-1, 0)) == M3) { which = 3; base = t + ivec2(-6, 0); }
    if (which >= 0) {
        vec3 v0 = corner(base, ivec2(2, 0), ivec2(3, 0));
        vec3 v1 = corner(base, ivec2(4, 0), ivec2(0, 1));
        vec3 v2 = corner(base, ivec2(1, 1), ivec2(2, 1));
        vec3 w = vec3(px(base + ivec2(3, 1))) / 255.0;
        vec3 piv = corner(base, ivec2(4, 1), ivec2(5, 1));
        vec3 ax = normalize((vec3(px(base + ivec2(1, 2))) - 128.0) / 127.0);
        // the pose, from the tint (the face normal arrives snapped to 45-degree steps, so it cannot carry it):
        // R the heading in 256 steps, G this part's swing (128 = 0, +-180), B roll (high 4 bits, 8 = 0) and hurt (low 4)
        // the pose, as the CLIENT draws this frame: the display's yaw and its rotation Rx(swing), glided every frame,
        // reach this vertex as the face normal n = Ry(-yaw) Rx(a/2) (0,0,-1) (an item display turns its item half a turn):
        // heading = atan(n.x, n.z), swing a = 2 asin(n.y).
        vec3 n = normalize(Normal);
        float hd = atan(n.x, n.z);
        // the display carries HALF the swing (always under 90 degrees), so the heading never flips and needs nothing
        // else to resolve it
        float th = 2.0 * asin(clamp(n.y, -1.0, 1.0));
        int b8 = int(floor(Color.b * 255.0 + 0.5));
        float hurt = float(b8 & 15) / 15.0;
        // the axis this part's limb turns about, when the server names one (bits 5-6: the body's X, Y or Z, in the
        // mesh's frame, which is the rig's turned half a turn about Y): any limb the rig moves, any way it moves
        int sel = (b8 >> 5) & 3;
        if (sel == 1) { ax = vec3(-1.0, 0.0, 0.0); }
        else if (sel == 2) { ax = vec3(0.0, 1.0, 0.0); }
        else if (sel == 3) { ax = vec3(0.0, 0.0, -1.0); }
        // the death flop, per frame: vanilla's curve, sqrt((deathTime + partial - 1) / 20 * 1.6) of 90 degrees, from
        // the tick it began (G) and the frame's game time
        float roll = 0.0;
        if ((b8 & 16) != 0) {
            float start = floor(Color.g * 255.0 + 0.5);
            float t = mod(GameTime * 24000.0 - start, 256.0);
            roll = -radians(min(1.0, sqrt(max(0.0, t / 20.0 * 1.6))) * 90.0);
        }
        mat3 B = rotY(hd) * rotZ(roll);
        v0 = B * turn(v0, piv, ax, w.x * th);
        v1 = B * turn(v1, piv, ax, w.y * th);
        v2 = B * turn(v2, piv, ax, w.z * th);
        // the GPU draws a quad as (k0,k1,k2)+(k0,k2,k3) in SUBMISSION order and this render type culls back faces: so
        // the corner a vertex outputs goes by its place in the quad (gl_VertexIndex % 4), not by which texture corner it
        // carries (an item face's corners are not submitted in the order the markers were laid out: the first J3 films
        // drew the inside of each creature's far side, warped by the viewing angle). Each triangle is turned to face the
        // camera (double-sided; the depth test does the rest); the second triangle (k0,k2,k3) collapses.
        int k = gl_VertexIndex % 4;
        vec3 fn = normalize(cross(v1 - v0, v2 - v0));
        bool away = dot(fn, -(Position + (v0 + v1 + v2) / 3.0)) < 0.0;
        if (away) {
            fn = -fn;
        }
        vec3 here = k == 0 ? v0 : (k == 1 ? (away ? v2 : v1) : (away ? v1 : v2));
        pos = Position + here;                       // the display is scaled to ~0: Position is its spot
        vec3 rgb = vec3(px(base + ivec2(1, 0))) / 255.0;
        rgb = mix(rgb, vec3(1.0, 0.25, 0.25), 0.45 * hurt);
        col = minecraft_mix_light(Light0_Direction, Light1_Direction, fn, vec4(rgb, 1.0));
        isMesh = 1;
        gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
#ifndef OIT_ALPHA_ONLY
        sphericalVertexDistance = fog_spherical_distance(pos);
        cylindricalVertexDistance = fog_cylindrical_distance(pos);
        overlayColor = vec4(0.0, 0.0, 0.0, 1.0);
#endif
        vertexColor = col;
    }
}
